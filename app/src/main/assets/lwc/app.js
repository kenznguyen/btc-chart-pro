(function () {
  'use strict';

  var COLORS = {
    up: '#26A69A',
    down: '#EF5350',
    bbUpper: '#4FC3F7',
    bbMiddle: '#9B8AFB',
    bbLower: '#4FC3F7',
    adx: '#F59E0B',
    mfi: '#FACC15',
    bbPercentB: '#22D3EE',
    pricePercentB: '#60A5FA',
    combined: '#A3E635',
    zoneGreen: '#20C997',
    zoneRed: '#FF647C'
  };

  var BAR_COLORS = [COLORS.up, COLORS.down];

  // Which visibility toggle owns each series.
  var SERIES_GROUP = {
    bbUpper: 'bb', bbMiddle: 'bb', bbLower: 'bb',
    adx: 'dmi',
    bbPercentB: 'mfib', mfi: 'mfib', pricePercentB: 'mfib', mfiBProduct: 'mfib'
  };

  var chart = null;
  var candleSeries = null;
  var eventMarkers = null;
  var lines = {};
  var dmiPane = null;
  var mfiBands = null;
  var adxBands = null;
  var adxPriceLine = null;
  var adxThreshold = null;
  var lastDmiFactor = 0.45;
  var priceLine = null;
  var times = [];
  var chartElement = null;
  var lastTapAt = 0;
  var lastTapX = 0;
  var lastTapY = 0;
  var lastFullscreenAt = 0;
  var dailyBars = false;
  var darkTheme = null;
  var viewportTimer = null;
  var lastAdxValue = null;

  function pad2(value) {
    return (value < 10 ? '0' : '') + value;
  }

  function rgba(hex, alpha) {
    var value = parseInt(hex.slice(1), 16);
    return 'rgba(' + ((value >> 16) & 255) + ',' + ((value >> 8) & 255) + ',' +
      (value & 255) + ',' + alpha + ')';
  }

  function applyTheme(dark) {
    document.body.style.background = dark ? '#0B0E14' : '#ffffff';
    chart.applyOptions({
      layout: {
        background: { color: dark ? '#0B0E14' : '#ffffff' },
        textColor: dark ? '#D1D5DB' : '#1F2937'
      },
      grid: {
        vertLines: { color: dark ? 'rgba(255,255,255,0.06)' : 'rgba(0,0,0,0.08)' },
        horzLines: { color: dark ? 'rgba(255,255,255,0.06)' : 'rgba(0,0,0,0.08)' }
      },
      rightPriceScale: { borderColor: dark ? '#374151' : '#D1D5DB' },
      timeScale: {
        visible: true,
        borderVisible: true,
        borderColor: dark ? '#374151' : '#D1D5DB',
        timeVisible: true,
        secondsVisible: false,
        ticksVisible: true,
        minimumHeight: 26,
        tickMarkFormatter: formatTimeTick
      }
    });
  }

  function formatTimeTick(time) {
    var d = new Date(time * 1000);
    if (dailyBars || (d.getHours() === 0 && d.getMinutes() === 0)) {
      return d.getDate() + '/' + (d.getMonth() + 1);
    }
    return pad2(d.getHours()) + ':' + pad2(d.getMinutes());
  }

  window.onerror = function (message, source, line) {
    AppBridge.error(String(message) + ' @' + line);
  };

  function fail(e) {
    AppBridge.error(String((e && e.message) || e));
  }

  function paneAtY(y) {
    try {
      // y is measured from the top of the chart, so walk panes top-to-bottom.
      var panes = chart.panes();
      var priceHeight = panes[0].getHeight();
      if (y < priceHeight) return 'price';
      if (y < priceHeight + panes[1].getHeight()) return 'dmi';
      return 'mfib';
    } catch (e) {
      var height = chartElement ? chartElement.clientHeight : 0;
      if (height > 0 && y > height * 0.68) return 'mfib';
      if (height > 0 && y > height * 0.38) return 'dmi';
      return 'price';
    }
  }

  function handleDouble(y) {
    var now = Date.now();
    if (now - lastFullscreenAt < 600) return;
    lastFullscreenAt = now;
    AppBridge.fullscreen(paneAtY(y));
  }

  /** Full-height translucent vertical bands drawn behind a pane's series. */
  function BandView(primitive) {
    this.primitive = primitive;
    this.items = [];
  }

  BandView.prototype.update = function () {
    var primitive = this.primitive;
    if (!primitive.chart) {
      this.items = [];
      return;
    }
    var timeScale = primitive.chart.timeScale();
    this.items = primitive.bands.map(function (band) {
      var x1 = timeScale.logicalToCoordinate(band.i - 0.5);
      var x2 = timeScale.logicalToCoordinate(band.i + 0.5);
      if (x1 === null || x2 === null) return null;
      return {
        x: Math.min(x1, x2),
        width: Math.max(1, Math.abs(x2 - x1)),
        color: band.color
      };
    }).filter(Boolean);
  };

  BandView.prototype.renderer = function () {
    var items = this.items;
    return {
      draw: function (target) {
        target.useBitmapCoordinateSpace(function (scope) {
          var ctx = scope.context;
          var hx = scope.horizontalPixelRatio;
          var hy = scope.verticalPixelRatio;
          var height = scope.bitmapSize ? scope.bitmapSize.height / hy : 100000;
          items.forEach(function (item) {
            ctx.fillStyle = item.color;
            ctx.fillRect(item.x * hx, 0, item.width * hx, height * hy);
          });
        });
      }
    };
  };

  function createBandPrimitive() {
    var primitive = {
      bands: [],
      chart: null,
      requestUpdate: null,
      views: [],
      setData: function (bands) { this.bands = bands || []; },
      paneViews: function () { return this.views; },
      updateAllViews: function () {
        this.views.forEach(function (view) { view.update(); });
      },
      attached: function (param) {
        this.chart = param.chart;
        this.requestUpdate = param.requestUpdate;
      },
      detached: function () {
        this.chart = null;
        this.requestUpdate = null;
      },
      updateWidth: function () {},
      updateHeight: function () {}
    };
    primitive.views = [new BandView(primitive)];
    return primitive;
  }

  function addLine(container, options) {
    return container.addSeries(LightweightCharts.LineSeries, Object.assign({
      lineWidth: 1,
      priceLineVisible: false,
      lastValueVisible: false,
      crosshairMarkerVisible: false
    }, options));
  }

  function init() {
    try {
      var element = document.getElementById('chart');
      chartElement = element;
      element.style.width = window.innerWidth + 'px';
      element.style.height = window.innerHeight + 'px';
      chart = LightweightCharts.createChart(element, {
        width: window.innerWidth,
        height: window.innerHeight,
        autoSize: false,
        layout: { textColor: '#1F2937' },
        timeScale: {
          visible: true,
          borderVisible: true,
          timeVisible: true,
          secondsVisible: false,
          ticksVisible: true,
          minimumHeight: 26,
          tickMarkFormatter: formatTimeTick
        }
      });
      candleSeries = chart.addSeries(LightweightCharts.CandlestickSeries, {
        upColor: COLORS.up,
        downColor: COLORS.down,
        borderUpColor: COLORS.up,
        borderDownColor: COLORS.down,
        wickUpColor: COLORS.up,
        wickDownColor: COLORS.down,
        priceLineVisible: false,
        lastValueVisible: false
      });
      eventMarkers = LightweightCharts.createSeriesMarkers(candleSeries, []);

      // Main price pane: Bollinger Bands, no value labels on the price scale.
      lines.bbUpper = addLine(chart, { color: COLORS.bbUpper });
      lines.bbMiddle = addLine(chart, { color: COLORS.bbMiddle, lineWidth: 2 });
      lines.bbLower = addLine(chart, { color: COLORS.bbLower });

      // One indicator pane: ADX histogram plus the combined MFI/%B line on its own scale.
      dmiPane = chart.addPane(true);
      lines.adx = dmiPane.addSeries(LightweightCharts.HistogramSeries, {
        priceScaleId: 'dmi',
        color: COLORS.adx,
        title: 'ADX',
        priceLineVisible: false,
        lastValueVisible: true
      });
      chart.priceScale('dmi', 1).applyOptions({ scaleMargins: { top: 0.08, bottom: 0.08 } });
      adxBands = createBandPrimitive();
      lines.adx.attachPrimitive(adxBands);

      lines.mfiBProduct = addLine(dmiPane, {
        priceScaleId: 'mfib', color: COLORS.combined, lineWidth: 2, title: 'MFI%B',
        lastValueVisible: true
      });
      chart.priceScale('mfib', 1).applyOptions({ scaleMargins: { top: 0.05, bottom: 0.05 } });
      [0.0, 0.5, 1.0].forEach(function (level) {
        lines.mfiBProduct.createPriceLine({
          price: level, color: '#475569', lineWidth: 1,
          lineStyle: LightweightCharts.LineStyle.Dotted,
          axisLabelVisible: false, title: ''
        });
      });
      mfiBands = createBandPrimitive();
      lines.mfiBProduct.attachPrimitive(mfiBands);
      dmiPane.setStretchFactor(0.45);

      // Android system bars can change the viewport after init; keep the canvas inside it so
      // the time axis at the bottom of the chart stays visible.
      function resizeChart() {
        var w = window.innerWidth;
        var h = window.innerHeight;
        if (w === 0 || h === 0) return;
        element.style.width = w + 'px';
        element.style.height = h + 'px';
        chart.resize(w, h);
      }
      window.addEventListener('resize', resizeChart);
      if (window.visualViewport) window.visualViewport.addEventListener('resize', resizeChart);
      setTimeout(resizeChart, 200);

      chart.subscribeCrosshairMove(function (param) {
        var index = param.time === undefined ? -1 : times.indexOf(param.time);
        AppBridge.crosshair(index);
      });

      element.addEventListener('dblclick', function (e) {
        handleDouble(e.clientY - element.getBoundingClientRect().top);
      });
      element.addEventListener('touchstart', function (e) {
        var touch = e.changedTouches[0];
        if (!touch) return;
        var now = Date.now();
        var near = Math.abs(touch.clientX - lastTapX) < 30 &&
            Math.abs(touch.clientY - lastTapY) < 30;
        if (now - lastTapAt < 350 && near) {
          lastTapAt = 0;
          handleDouble(touch.clientY - element.getBoundingClientRect().top);
        } else {
          lastTapAt = now;
          lastTapX = touch.clientX;
          lastTapY = touch.clientY;
        }
      });

      chart.timeScale().subscribeVisibleLogicalRangeChange(function (range) {
        if (!range) return;
        if (viewportTimer) clearTimeout(viewportTimer);
        viewportTimer = setTimeout(function () {
          AppBridge.viewport(range.from, range.to);
        }, 800);
      });

      window.App = { update: update, setViewport: setViewport };
      AppBridge.ready();
    } catch (e) {
      fail(e);
    }
  }

  function lineData(times, values) {
    return times.map(function (time, i) {
      var value = values[i];
      return value === null || value === undefined
        ? { time: time }
        : { time: time, value: value };
    });
  }

  function setLineData(series, points, full) {
    if (full) {
      series.setData(points);
    } else {
      points.forEach(function (point) {
        if (point.value !== undefined) series.update(point);
      });
    }
  }

  /** Computes SeiglerJ combined zones and DMI/ADX trend zones for the current data window. */
  function zoneData(payload, candles, from, threshold, previousAdx) {
    var combined = payload.lines.mfiBProduct || [];
    var adx = payload.lines.adx || [];
    var plusDi = payload.lines.plusDi || [];
    var minusDi = payload.lines.minusDi || [];
    var mfiB = [];
    var adxZones = [];
    var adxColors = [];

    for (var i = 0; i < combined.length; i++) {
      var value = combined[i];
      if (value !== null && value !== undefined && isFinite(value)) {
        if (value < 0) {
          mfiB.push({ i: from + i, color: rgba(COLORS.zoneGreen, 0.24) });
        } else if (value > 1) {
          mfiB.push({ i: from + i, color: rgba(COLORS.zoneRed, 0.24) });
        }
      }

      var a = adx[i];
      var p = plusDi[i];
      var m = minusDi[i];
      var prevA = i > 0 ? adx[i - 1] : previousAdx;
      var rising = a !== null && a !== undefined && isFinite(a) &&
        prevA !== null && prevA !== undefined && isFinite(prevA) && a >= prevA;
      var strong = a !== null && a !== undefined && isFinite(a) && a >= threshold;
      var candle = candles[i];
      var candleUp = candle !== undefined && candle.up;
      var candleDown = candle !== undefined && !candle.up;
      var green = strong && rising && p > m && candleUp;
      var red = strong && rising && m > p && candleDown;

      if (green || red) {
        var zoneColor = green ? COLORS.zoneGreen : COLORS.zoneRed;
        adxZones.push({ i: from + i, color: rgba(zoneColor, 0.18) });
        adxColors[i] = zoneColor;
      } else {
        adxColors[i] = COLORS.adx;
      }
    }
    return { mfiB: mfiB, adxZones: adxZones, adxColors: adxColors };
  }

  function update(payload) {
    try {
      times = payload.times;
      dailyBars = times.length > 1 && (times[1] - times[0]) >= 86400;
      if (payload.dark !== darkTheme) {
        darkTheme = payload.dark;
        applyTheme(darkTheme);
      }
      var full = payload.full !== false;
      var from = full ? 0 : Math.max(0, times.length - payload.candles.length);
      var updateTimes = full ? times : times.slice(from);
      var candles = payload.candles.map(function (c, i) {
        return {
          time: times[from + i],
          open: c[0],
          high: c[1],
          low: c[2],
          close: c[3],
          up: c[4] === 0,
          color: BAR_COLORS[c[4]] || COLORS.up
        };
      });
      if (full) {
        candleSeries.setData(candles);
      } else {
        candles.forEach(function (candle) { candleSeries.update(candle); });
      }
      eventMarkers.setMarkers((payload.events || []).map(function (event) {
        return {
          time: event[0],
          position: event[3],
          shape: 'circle',
          color: event[2],
          text: event[1],
          size: 1
        };
      }));

      // Tail updates start at `from`, so seed the first comparison with the last ADX we saw.
      var previousAdx = full ? null : lastAdxValue;
      var zones = zoneData(payload, candles, from, payload.adxThreshold, previousAdx);

      Object.keys(lines).forEach(function (name) {
        if (name === 'adx') return;
        var values = payload.lines[name] || [];
        setLineData(lines[name], lineData(updateTimes, values), full);
        lines[name].applyOptions({ visible: payload.visible[SERIES_GROUP[name]] !== false });
      });

      var adxValues = payload.lines.adx || [];
      var adxPoints = updateTimes.map(function (time, i) {
        var value = adxValues[i];
        if (value === null || value === undefined || !isFinite(value)) return { time: time };
        return { time: time, value: value, color: zones.adxColors[i] || COLORS.adx };
      });
      if (full) {
        lines.adx.setData(adxPoints);
      } else {
        adxPoints.forEach(function (point) { lines.adx.update(point); });
      }
      lines.adx.applyOptions({ visible: payload.visible.dmi !== false });
      for (var k = adxValues.length - 1; k >= 0; k--) {
        var lastValue = adxValues[k];
        if (lastValue !== null && lastValue !== undefined && isFinite(lastValue)) {
          lastAdxValue = lastValue;
          break;
        }
      }

      mfiBands.setData(payload.visible.mfib === false ? [] : zones.mfiB);
      mfiBands.updateAllViews();
      if (mfiBands.requestUpdate) mfiBands.requestUpdate();
      adxBands.setData(payload.visible.dmi === false ? [] : zones.adxZones);
      adxBands.updateAllViews();
      if (adxBands.requestUpdate) adxBands.requestUpdate();

      if (adxThreshold !== payload.adxThreshold) {
        if (adxPriceLine !== null) lines.adx.removePriceLine(adxPriceLine);
        adxPriceLine = lines.adx.createPriceLine({
          price: payload.adxThreshold,
          color: '#64748B',
          lineWidth: 1,
          lineStyle: LightweightCharts.LineStyle.Dashed,
          axisLabelVisible: false,
          title: 'ADX'
        });
        adxThreshold = payload.adxThreshold;
      }

      var focus = payload.focus || '';
      var paneFactor = 0.45;
      if (payload.visible.dmi === false && payload.visible.mfib === false) paneFactor = 0;
      else if (focus === 'dmi' || focus === 'mfib') paneFactor = 0.70;
      if (paneFactor !== lastDmiFactor) {
        dmiPane.setStretchFactor(paneFactor);
        lastDmiFactor = paneFactor;
      }

      if (priceLine !== null) {
        candleSeries.removePriceLine(priceLine);
        priceLine = null;
      }
      if (payload.lastClose !== null) {
        priceLine = candleSeries.createPriceLine({
          price: payload.lastClose,
          color: COLORS.down,
          axisLabelVisible: true,
          title: ''
        });
      }
      AppBridge.ok();
    } catch (e) {
      fail(e);
    }
  }

  function setViewport(from, to) {
    try {
      chart.timeScale().setVisibleLogicalRange({ from: from, to: to - 1 });
    } catch (e) {
      fail(e);
    }
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
