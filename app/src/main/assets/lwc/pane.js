(function (global) {
  'use strict';
  function paneFromHeights(y, heights) {
    if (!heights || heights.length < 3) return 'price';
    var priceHeight = heights[0];
    var indicatorHeight = heights[1];
    if (y < priceHeight) return 'price';
    if (y < priceHeight + indicatorHeight / 2) return 'dmi';
    if (y < priceHeight + indicatorHeight) return 'mfib';
    return 'price';
  }
  global.LwcPane = { paneFromHeights: paneFromHeights };
})(typeof window !== 'undefined' ? window : globalThis);
