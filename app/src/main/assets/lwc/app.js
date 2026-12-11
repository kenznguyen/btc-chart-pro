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
    rsi: '#E879F9',
    zoneGreen: '#20C997',
    zoneRed: '#FF647C'
  };

  var BAR_COLORS = [COLORS.up, COLORS.down];

  // Which visibility toggle owns each series.
  var SERIES_GROUP = {
    bbUpper: 'bb', bbMiddle: 'bb', bbLower: 'bb',
    adx: 'dmi',
    mfiBProduct: 'mfib',
    rsi: 'rsi'
  };

  var chart = null;
  var candleSeries = null;
  var labelPrimitive = null;
  var candleByTime = {};
  var lines = {};
  var dmiPane = null;
  var volumePane = null;
  var volumeSeries = null;
  var volumeAvgSeries = null;
  var volumeValueLine = null;
  var mfiBands = null;
  var adxBands = null;
  var adxPriceLine = null;
  var adxThreshold = null;
  var lastDmiFactor = 0.38;
  var lastVolumeFactor = 0.18;
  var priceLine = null;
  var times = [];
  var chartElement = null;
  var lastTapAt = 0;
  var lastTapX = 0;
  var lastTapY = 0;
  var lastFullscreenAt = 0;
  var pendingClickTimer = null;
  var touchStartX = 0;
  var touchStartY = 0;
  var touchStartAt = 0;
  var mouseDownX = 0;
  var mouseDownY = 0;
  var mouseDownAt = 0;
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

  function formatAxisPrice(price) {
    if (!isFinite(price)) return '';
    if (Math.abs(price) >= 1000) return (price / 1000).toFixed(1) + 'K';
    return price.toFixed(1);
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
      var heights = chart.panes().map(function (pane) { return pane.getHeight(); });
      if (window.LwcPane) {
        return window.LwcPane.paneFromHeights(y, heights);
      }
      if (heights.length >= 3) {
        if (y < heights[0]) return 'price';
        if (y < heights[0] + heights[1] / 2) return 'dmi';
        if (y < heights[0] + heights[1]) return 'mfib';
        return 'price';
      }
    } catch (e) {
    }
    var height = chartElement ? chartElement.clientHeight : 0;
    if (height > 0 && y > height * 0.38 && y < height * 0.53) return 'dmi';
    if (height > 0 && y >= height * 0.53 && y < height * 0.68) return 'mfib';
    return 'price';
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

  function LabelView(primitive) {
    this.primitive = primitive;
    this.items = [];
  }

  LabelView.prototype.update = function () {
    var primitive = this.primitive;
    if (!primitive.chart || !primitive.series) {
      this.items = [];
      primitive.hitBoxes = [];
      return;
    }
    var timeScale = primitive.chart.timeScale();
    var paneWidth = 0;
    try { paneWidth = primitive.chart.panes()[0].getWidth(); } catch (e) { paneWidth = 0; }
    var boxes = [];
    this.items = primitive.items.map(function (item) {
      var x = timeScale.timeToCoordinate(item.time);
      if (x === null || x === undefined) return null;
      var y = primitive.series.priceToCoordinate(item.price);
      if (y === null || y === undefined) return null;
      var width = 30 + item.text.length * 7.8;
      var height = 24;
      var left = x - width / 2;
      if (paneWidth > 0) left = Math.max(4, Math.min(left, paneWidth - width - 4));
      var top = item.position === 'aboveBar' ? y - height - 6 : y + 6;
      boxes.push({
        left: left - 6, top: top - 6, right: left + width + 6, bottom: top + height + 6,
        groupKeys: item.groupKeys
      });
      return {
        x: left, y: top, width: width, height: height, color: item.color, text: item.text,
        fillColor: item.fillColor, textColor: item.textColor
      };
    }).filter(Boolean);
    primitive.hitBoxes = boxes;
  };

  LabelView.prototype.renderer = function () {
    var items = this.items;
    return {
      draw: function (target) {
        target.useBitmapCoordinateSpace(function (scope) {
          var ctx = scope.context;
          var hx = scope.horizontalPixelRatio;
          var hy = scope.verticalPixelRatio;
          ctx.font = '600 ' + (13 * hx) + 'px sans-serif';
          ctx.textBaseline = 'middle';
          items.forEach(function (item) {
            var x = item.x * hx;
            var y = item.y * hy;
            var w = item.width * hx;
            var h = item.height * hy;
            var r = 5 * hx;
            ctx.beginPath();
            ctx.moveTo(x + r, y);
            ctx.lineTo(x + w - r, y);
            ctx.arcTo(x + w, y, x + w, y + h, r);
            ctx.lineTo(x + w, y + h - r);
            ctx.arcTo(x + w, y + h, x, y + h, r);
            ctx.lineTo(x + r, y + h);
            ctx.arcTo(x, y + h, x, y, r);
            ctx.lineTo(x, y + r);
            ctx.arcTo(x, y, x + w, y, r);
            ctx.closePath();
            ctx.fillStyle = item.fillColor || 'rgba(17,24,39,0.82)';
            ctx.fill();
            ctx.strokeStyle = item.color;
            ctx.lineWidth = 1.25 * hx;
            ctx.stroke();
            ctx.beginPath();
            ctx.arc(x + 10 * hx, y + h / 2, 4 * hx, 0, Math.PI * 2);
            ctx.fillStyle = item.color;
            ctx.fill();
            ctx.fillStyle = item.textColor || '#FFFFFF';
            ctx.fillText(item.text, x + 18 * hx, y + h / 2);
          });
        });
      }
    };
  };

  function createLabelPrimitive() {
    var primitive = {
      items: [],
      hitBoxes: [],
      chart: null,
      series: null,
      requestUpdate: null,
      views: [],
      setData: function (items) { this.items = items || []; },
      paneViews: function () { return this.views; },
      updateAllViews: function () {
        this.views.forEach(function (view) { view.update(); });
      },
      attached: function (param) {
        this.chart = param.chart;
        this.series = param.series;
        this.requestUpdate = param.requestUpdate;
      },
      detached: function () {
        this.chart = null;
        this.series = null;
        this.requestUpdate = null;
      },
      updateWidth: function () {},
      updateHeight: function () {}
    };
    primitive.views = [new LabelView(primitive)];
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
        lastValueVisible: false,
        priceFormat: { type: 'custom', precision: 1, minMove: 0.1, formatter: formatAxisPrice }
      });
      labelPrimitive = createLabelPrimitive();
      candleSeries.attachPrimitive(labelPrimitive);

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
      dmiPane.setStretchFactor(0.38);

      volumePane = chart.addPane(true);
      volumeSeries = volumePane.addSeries(LightweightCharts.HistogramSeries, {
        priceScaleId: 'volume',
        priceFormat: { type: 'volume' },
        priceLineVisible: false,
        lastValueVisible: false,
        title: 'Vol'
      });
      volumeAvgSeries = volumePane.addSeries(LightweightCharts.AreaSeries, {
        priceScaleId: 'volume',
        lineColor: '#FACC15',
        topColor: 'rgba(250,204,21,0.45)',
        bottomColor: 'rgba(250,204,21,0.08)',
        lineWidth: 2,
        priceLineVisible: false,
        lastValueVisible: false
      });
      chart.priceScale('volume', 2).applyOptions({ scaleMargins: { top: 0.08, bottom: 0 } });
      lines.rsi = addLine(volumePane, {
        priceScaleId: 'rsi', color: COLORS.rsi, lineWidth: 2, title: 'RSI',
        lastValueVisible: true,
        priceFormat: { type: 'price', precision: 0, minMove: 1 }
      });
      chart.priceScale('rsi', 2).applyOptions({ position: 'left', scaleMargins: { top: 0.08, bottom: 0.08 } });
      [30, 70].forEach(function (level) {
        lines.rsi.createPriceLine({
          price: level, color: '#475569', lineWidth: 1,
          lineStyle: LightweightCharts.LineStyle.Dotted,
          axisLabelVisible: false, title: ''
        });
      });
      volumePane.setStretchFactor(0.18);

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

      function cancelPendingClick() {
        if (pendingClickTimer !== null) {
          clearTimeout(pendingClickTimer);
          pendingClickTimer = null;
        }
      }
      function scheduleChartClick(clientX, clientY) {
        if (Date.now() - lastFullscreenAt < 600) return;
        cancelPendingClick();
        pendingClickTimer = setTimeout(function () {
          pendingClickTimer = null;
          var rect = element.getBoundingClientRect();
          var x = clientX - rect.left;
          var y = clientY - rect.top;
          var boxes = labelPrimitive ? labelPrimitive.hitBoxes : [];
          for (var i = 0; i < boxes.length; i++) {
            var box = boxes[i];
            if (x >= box.left && x <= box.right && y >= box.top && y <= box.bottom) {
              if (box.groupKeys.length > 0) AppBridge.chartClickMarker(box.groupKeys.join(','));
              return;
            }
          }
          var logical = chart.timeScale().coordinateToLogical(x);
          if (logical === null || logical === undefined) return;
          var index = Math.round(logical);
          if (index < 0 || index >= times.length) return;
          AppBridge.chartClick(times[index]);
        }, 350);
      }

      element.addEventListener('dblclick', function (e) {
        cancelPendingClick();
        handleDouble(e.clientY - element.getBoundingClientRect().top);
      });
      element.addEventListener('touchstart', function (e) {
        var touch = e.changedTouches[0];
        if (!touch) return;
        touchStartX = touch.clientX;
        touchStartY = touch.clientY;
        touchStartAt = Date.now();
        var now = Date.now();
        var near = Math.abs(touch.clientX - lastTapX) < 30 &&
            Math.abs(touch.clientY - lastTapY) < 30;
        if (now - lastTapAt < 350 && near) {
          lastTapAt = 0;
          cancelPendingClick();
          handleDouble(touch.clientY - element.getBoundingClientRect().top);
        } else {
          lastTapAt = now;
          lastTapX = touch.clientX;
          lastTapY = touch.clientY;
        }
      });
      element.addEventListener('touchend', function (e) {
        var touch = e.changedTouches[0];
        if (!touch) return;
        if (Date.now() - touchStartAt < 350 &&
            Math.abs(touch.clientX - touchStartX) < 12 &&
            Math.abs(touch.clientY - touchStartY) < 12) {
          scheduleChartClick(touch.clientX, touch.clientY);
        }
      });
      element.addEventListener('mousedown', function (e) {
        mouseDownX = e.clientX;
        mouseDownY = e.clientY;
        mouseDownAt = Date.now();
      });
      element.addEventListener('mouseup', function (e) {
        if (Date.now() - mouseDownAt < 350 &&
            Math.abs(e.clientX - mouseDownX) < 12 &&
            Math.abs(e.clientY - mouseDownY) < 12) {
          scheduleChartClick(e.clientX, e.clientY);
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
        candleByTime = {};
        candleSeries.setData(candles);
      } else {
        candles.forEach(function (candle) { candleSeries.update(candle); });
      }
      candles.forEach(function (candle) { candleByTime[candle.time] = candle; });
      var markerGroups = {};
      (payload.events || []).forEach(function (event) {
        var key = event[0] + '|' + event[1] + '|' + event[3];
        if (!markerGroups[key]) {
          markerGroups[key] = {
            time: event[0], text: event[1], color: event[2], position: event[3],
            count: 0, groupKeys: []
          };
        }
        markerGroups[key].count += 1;
        if (event[4]) markerGroups[key].groupKeys.push(event[4]);
      });
      var labelItems = Object.keys(markerGroups).map(function (key) {
        var group = markerGroups[key];
        var candle = candleByTime[group.time];
        if (!candle) return null;
        return {
          time: group.time,
          text: group.count > 1 ? group.text + ' x' + group.count : group.text,
          color: group.color,
          position: group.position,
          price: group.position === 'aboveBar' ? candle.high : candle.low,
          groupKeys: group.groupKeys,
          fillColor: payload.dark ? 'rgba(17,24,39,0.82)' : 'rgba(255,255,255,0.92)',
          textColor: payload.dark ? '#FFFFFF' : '#111827'
        };
      }).filter(Boolean);
      labelPrimitive.setData(labelItems);
      labelPrimitive.updateAllViews();
      if (labelPrimitive.requestUpdate) labelPrimitive.requestUpdate();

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

      var volumes = payload.volumes || [];
      var averages = payload.volumeAvg || [];
      var flags = payload.volumeFlags || [];
      var flagColors = [null, '#FACC15', '#F97316', '#A855F7'];
      var volumePoints = volumes.map(function (value, i) {
        var flag = flags[i] || 0;
        var candle = candles[i];
        return {
          time: updateTimes[i],
          value: value,
          color: flagColors[flag] ||
            (candle && candle.close >= candle.open ? '#22C55E' : '#EF4444')
        };
      }).filter(function (point) { return isFinite(point.value); });
      if (full) {
        volumeSeries.setData(volumePoints);
        volumeAvgSeries.setData(lineData(updateTimes, averages));
      } else {
        volumePoints.forEach(function (point) { volumeSeries.update(point); });
        lineData(updateTimes, averages).forEach(function (point) {
          if (point.value !== undefined) volumeAvgSeries.update(point);
        });
      }
      volumeSeries.applyOptions({ visible: payload.visible.volume !== false });
      volumeAvgSeries.applyOptions({ visible: payload.visible.volume !== false });
      var lastVolume = null;
      for (var v = volumes.length - 1; v >= 0; v--) {
        if (volumes[v] !== undefined && isFinite(volumes[v])) {
          lastVolume = volumes[v];
          break;
        }
      }
      if (lastVolume !== null && payload.visible.volume !== false) {
        if (volumeValueLine !== null) {
          volumeValueLine.applyOptions({ price: lastVolume });
        } else {
          volumeValueLine = volumeSeries.createPriceLine({
            price: lastVolume,
            color: '#FACC15',
            lineWidth: 2,
            axisLabelVisible: true,
            title: 'Vol'
          });
        }
      } else if (volumeValueLine !== null) {
        volumeSeries.removePriceLine(volumeValueLine);
        volumeValueLine = null;
      }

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
      var paneFactor = 0.38;
      if (payload.visible.dmi === false && payload.visible.mfib === false) paneFactor = 0;
      else if (focus === 'dmi' || focus === 'mfib') paneFactor = 0.70;
      if (paneFactor !== lastDmiFactor) {
        dmiPane.setStretchFactor(paneFactor);
        lastDmiFactor = paneFactor;
      }
      var volumeFactor = (payload.visible.volume === false && payload.visible.rsi === false) ? 0 : 0.18;
      if (volumeFactor !== lastVolumeFactor) {
        volumePane.setStretchFactor(volumeFactor);
        lastVolumeFactor = volumeFactor;
      }

      if (payload.lastClose !== null) {
        if (priceLine !== null) {
          priceLine.applyOptions({ price: payload.lastClose });
        } else {
          priceLine = candleSeries.createPriceLine({
            price: payload.lastClose,
            color: COLORS.down,
            axisLabelVisible: true,
            title: ''
          });
        }
      } else if (priceLine !== null) {
        candleSeries.removePriceLine(priceLine);
        priceLine = null;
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
