import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const read = (rel) => fs.readFileSync(new URL(rel, import.meta.url), 'utf8');

function loadChart(options = {}) {
  const created = [];
  let chart;
  function makeSeries() {
    const series = {
      setDataCalls: [],
      updateCalls: [],
      applyOptionsCalls: [],
      removedPriceLines: 0,
      priceLinesCreated: 0,
      setData(data) { this.setDataCalls.push(data); },
      update(point) { this.updateCalls.push(point); },
      applyOptions(options) { this.applyOptionsCalls.push(options); },
      priceToCoordinate() { return 100; },
      attachPrimitive(primitive) {
        if (primitive.attached) primitive.attached({ chart, series, requestUpdate: () => {} });
      },
      createPriceLine(options) {
        this.priceLinesCreated++;
        return { options: [options], applyOptions(next) { this.options.push(next); } };
      },
      removePriceLine() { this.removedPriceLines++; },
    };
    created.push(series);
    return series;
  }
  function makePane() {
    return {
      stretchFactors: [],
      getHeight: () => 200,
      getWidth: () => 800,
      addSeries: () => makeSeries(),
      setStretchFactor(factor) { this.stretchFactors.push(factor); },
    };
  }
  const panes = [makePane(), makePane(), makePane()];
  const priceScaleCalls = [];
  let paneIndex = 0;
  chart = {
    addSeries: () => makeSeries(),
    addPane: () => panes[++paneIndex],
    panes: () => panes,
    priceScale: (id, pane) => {
      const call = { id, pane, options: null };
      priceScaleCalls.push(call);
      return { applyOptions: (options) => { call.options = options; } };
    },
    timeScale: () => ({
      subscribeVisibleLogicalRangeChange: () => {},
      setVisibleLogicalRange: () => {},
      timeToCoordinate: () => 42,
      logicalToCoordinate: (x) => x * 10,
      coordinateToLogical: () => 0,
    }),
    subscribeCrosshairMove: () => {},
    applyOptions: () => {},
    resize: () => {},
  };
  const handlers = {};
  const fullscreenCalls = [];
  const element = {
    style: {},
    clientHeight: 900,
    addEventListener: (type, fn) => { handlers[type] = fn; },
    getBoundingClientRect: () => ({ left: 0, top: 0, width: 800, height: 900 }),
  };
  const sandbox = { console, setTimeout, clearTimeout };
  sandbox.window = sandbox;
  sandbox.innerWidth = 800;
  sandbox.innerHeight = 900;
  sandbox.addEventListener = () => {};
  sandbox.document = {
    readyState: 'complete',
    getElementById: () => element,
    body: { style: {} },
    addEventListener: () => {},
  };
  sandbox.AppBridge = {
    ready: () => {},
    error: (message) => { throw new Error(message); },
    ok: () => {},
    crosshair: () => {},
    viewport: () => {},
    fullscreen: (pane) => { fullscreenCalls.push(pane); },
    chartClick: () => {},
    chartClickMarker: () => {},
  };
  sandbox.LightweightCharts = {
    createChart: () => chart,
    CandlestickSeries: {},
    LineSeries: {},
    HistogramSeries: {},
    AreaSeries: {},
    LineStyle: { Dotted: 2, Dashed: 3 },
  };
  vm.createContext(sandbox);
  if (options.withPane !== false) {
    vm.runInContext(read('../app/src/main/assets/lwc/pane.js'), sandbox);
  }
  vm.runInContext(read('../app/src/main/assets/lwc/app.js'), sandbox);
  return { App: sandbox.App, created, handlers, fullscreenCalls, panes, priceScaleCalls };
}

function payload({ full, times, candles, lineValues, volumes, volumeAvg, lastClose, visible }) {
  const lines = {};
  for (const name of Object.keys(lineValues)) lines[name] = lineValues[name];
  return {
    full,
    dark: false,
    focus: '',
    adxThreshold: 20,
    times,
    candles,
    volumes,
    volumeAvg,
    volumeFlags: volumes.map(() => 0),
    lines,
    visible: visible ?? { bb: true, dmi: true, mfib: true, rsi: true, volume: true },
    events: [],
    lastClose,
  };
}

test('App.update full then tail updates only the last candle in place', () => {
  const { App, created, priceScaleCalls } = loadChart();
  const times = [1_718_000_000, 1_718_000_900, 1_718_001_800];
  const fullLines = {
    bbUpper: [110, 111, 112],
    bbMiddle: [102, 103, 104],
    bbLower: [94, 95, 96],
    bbPercentB: [0.6, 0.7, 0.8],
    adx: [10, 20, 30],
    plusDi: [20, 20, 20],
    minusDi: [10, 10, 10],
    mfi: [0.1, 0.2, 0.3],
    pricePercentB: [0.4, 0.5, 0.6],
    mfiBProduct: [0.2, 0.3, 0.4],
    rsi: [40, 50, 60],
  };
  App.update(payload({
    full: true,
    times,
    candles: [[100, 105, 99, 104, 0], [104, 106, 103, 105, 0], [105, 107, 104, 106, 0]],
    lineValues: fullLines,
    volumes: [10, 20, 30],
    volumeAvg: [9, 19, 29],
    lastClose: 106,
  }));

  const candleSeries = created[0];
  const bbUpper = created[1];
  const volumeSeries = created[6];
  const rsiSeries = created[8];
  assert.equal(candleSeries.setDataCalls.length, 1);
  assert.deepEqual(candleSeries.setDataCalls[0].map((c) => c.time), times);
  assert.equal(bbUpper.setDataCalls[0].length, 3);
  assert.equal(priceScaleCalls.find((c) => c.id === 'rsi').options.position, 'left');
  assert.equal(rsiSeries.setDataCalls[0].length, 3);
  assert.equal(rsiSeries.setDataCalls[0][2].value, 60);
  assert.equal(candleSeries.priceLinesCreated, 1);
  assert.equal(volumeSeries.priceLinesCreated, 1);

  for (const series of created) {
    series.setDataCalls.length = 0;
    series.updateCalls.length = 0;
  }
  const tailLines = {};
  for (const [name, values] of Object.entries(fullLines)) tailLines[name] = [values[values.length - 1]];
  App.update(payload({
    full: false,
    times,
    candles: [[105, 107, 104, 106.5, 0]],
    lineValues: tailLines,
    volumes: [35],
    volumeAvg: [29],
    lastClose: 106.5,
  }));

  assert.equal(candleSeries.setDataCalls.length, 0);
  assert.equal(candleSeries.updateCalls.length, 1);
  assert.equal(candleSeries.updateCalls[0].time, times[2]);
  assert.equal(candleSeries.updateCalls[0].close, 106.5);
  assert.equal(bbUpper.updateCalls.length, 1);
  assert.equal(bbUpper.updateCalls[0].time, times[2]);
  assert.equal(bbUpper.updateCalls[0].value, 112);
  assert.equal(volumeSeries.updateCalls.length, 1);
  assert.equal(volumeSeries.updateCalls[0].time, times[2]);
  assert.equal(volumeSeries.updateCalls[0].value, 35);
  assert.equal(rsiSeries.updateCalls.length, 1);
  assert.equal(rsiSeries.updateCalls[0].time, times[2]);
  assert.equal(rsiSeries.updateCalls[0].value, 60);
  assert.equal(candleSeries.priceLinesCreated, 1);
  assert.equal(volumeSeries.priceLinesCreated, 1);

  const emptyLines = {};
  for (const name of Object.keys(fullLines)) emptyLines[name] = [];
  App.update(payload({
    full: true,
    times: [],
    candles: [],
    lineValues: emptyLines,
    volumes: [],
    volumeAvg: [],
    lastClose: null,
  }));
  assert.equal(volumeSeries.removedPriceLines, 1);
  assert.equal(candleSeries.removedPriceLines, 1);
});

test('hidden rsi and volume collapse the volume pane', () => {
  const { App, created, panes } = loadChart();
  const lines = {
    bbUpper: [2], bbMiddle: [1.5], bbLower: [1], bbPercentB: [0.5],
    adx: [10], plusDi: [20], minusDi: [10],
    mfi: [0.1], pricePercentB: [0.4], mfiBProduct: [0.3], rsi: [50],
  };
  App.update(payload({
    full: true,
    times: [1000],
    candles: [[1, 2, 0, 1.5, 0]],
    lineValues: lines,
    volumes: [10],
    volumeAvg: [10],
    lastClose: 1.5,
    visible: { bb: true, dmi: true, mfib: true, rsi: false, volume: false },
  }));
  const rsiSeries = created[8];
  const volumeSeries = created[6];
  assert.equal(rsiSeries.applyOptionsCalls.at(-1).visible, false);
  assert.equal(volumeSeries.applyOptionsCalls.at(-1).visible, false);
  assert.equal(panes[2].stretchFactors.at(-1), 0);
});

test('double-tap fallback still detects panes when pane.js is missing', () => {
  const cases = [[100, 'price'], [250, 'dmi'], [350, 'mfib'], [850, 'price']];
  for (const [y, expected] of cases) {
    const { handlers, fullscreenCalls } = loadChart({ withPane: false });
    handlers.dblclick({ clientY: y });
    assert.deepEqual(fullscreenCalls, [expected], `y=${y}`);
  }
});
