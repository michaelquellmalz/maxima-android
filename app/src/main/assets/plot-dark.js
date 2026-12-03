/*
    Maxima on Android: colours of a gnuplot SVG plot for the dark theme.
    White becomes a dark background and black a light foreground; coloured
    lines and surfaces keep their hue, with the lightness turned round and
    kept in a range that is easy to see on a dark background. Used by the
    worksheet (console.js) and the plot viewer.
    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
*/
(function () {
  'use strict';

  var NAMED = {
    black: [0, 0, 0], white: [255, 255, 255], lightgrey: [211, 211, 211],
    lightgray: [211, 211, 211], grey: [128, 128, 128], gray: [128, 128, 128],
    red: [255, 0, 0], green: [0, 128, 0], blue: [0, 0, 255]
  };

  function toHex(r, g, b) {
    return '#' + [r, g, b].map(function (v) {
      v = Math.max(0, Math.min(255, Math.round(v)));
      return (v < 16 ? '0' : '') + v.toString(16);
    }).join('');
  }

  // The dark-theme colour for r, g, b (0..255), as #rrggbb. Coloured areas
  // (fill) keep their colour; greys (background, axes, text) are turned
  // round, and coloured lines made light enough for a dark background.
  function darkColor(r, g, b, fill) {
    var orig = toHex(r, g, b);
    r /= 255; g /= 255; b /= 255;
    var max = Math.max(r, g, b), min = Math.min(r, g, b);
    var l = (max + min) / 2, d = max - min;
    var s = d === 0 ? 0 : d / (1 - Math.abs(2 * l - 1));
    var h = 0;
    if (d !== 0) {
      if (max === r) h = ((g - b) / d) % 6;
      else if (max === g) h = (b - r) / d + 2;
      else h = (r - g) / d + 4;
      h *= 60;
      if (h < 0) h += 360;
    }
    if (s < 0.15) {
      // white -> #121212 (background), black -> #ededed (axes, text)
      return fromHsl(h, s, 0.07 + 0.86 * (1 - l));
    }
    if (fill) return orig;
    // dark colours lighter, light ones darker; but bright enough to be
    // seen on the dark background (pure blue needs more lightness than
    // yellow for that)
    var l2 = 0.35 + 0.5 * (1 - l);
    var rgb = fromHsl(h, s, l2, true);
    while (luminance(rgb) < 0.28 && l2 < 0.85) {
      l2 += 0.02;
      rgb = fromHsl(h, s, l2, true);
    }
    return toHex(rgb[0] * 255, rgb[1] * 255, rgb[2] * 255);
  }

  // HSL to RGB: #rrggbb, or (asArray) [r, g, b] in 0..1
  function fromHsl(h, s, l, asArray) {
    var c = (1 - Math.abs(2 * l - 1)) * s;
    var x = c * (1 - Math.abs((h / 60) % 2 - 1));
    var m = l - c / 2, rgb;
    if (h < 60) rgb = [c, x, 0];
    else if (h < 120) rgb = [x, c, 0];
    else if (h < 180) rgb = [0, c, x];
    else if (h < 240) rgb = [0, x, c];
    else if (h < 300) rgb = [x, 0, c];
    else rgb = [c, 0, x];
    rgb = [rgb[0] + m, rgb[1] + m, rgb[2] + m];
    return asArray ? rgb : toHex(rgb[0] * 255, rgb[1] * 255, rgb[2] * 255);
  }

  // relative luminance (sRGB), 0..1
  function luminance(rgb) {
    var lin = rgb.map(function (v) {
      return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    });
    return 0.2126 * lin[0] + 0.7152 * lin[1] + 0.0722 * lin[2];
  }

  /** The SVG source svg with colours for a dark background. */
  // one pass, so that no colour is changed twice
  var COLOR = new RegExp(
    '((?:fill|flood-color|stop-color)\\s*[=:]\\s*[\'"]?\\s*)?'               // 1: area colour?
    + '(?:rgb\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)'           // 2-4: rgb(r, g, b)
    + '|#([0-9a-fA-F]{6})(?![0-9a-zA-Z_]))'                                 // 5: #rrggbb
    + '|((?:fill|stroke|color|flood-color|stop-color)\\s*=\\s*)([\'"])([a-z]+)\\7', // 6-8: ="name"
    'g');

  function darkSvg(svg) {
    return svg.replace(COLOR, function (m, area, r, g, b, hex, attr, q, name) {
      var pre = area || '';
      if (r !== undefined) return pre + darkColor(+r, +g, +b, !!area);
      if (hex !== undefined) {
        var n = parseInt(hex, 16);
        return pre + darkColor((n >> 16) & 255, (n >> 8) & 255, n & 255, !!area);
      }
      var c = NAMED[name];
      return c ? attr + q + darkColor(c[0], c[1], c[2], /^(fill|flood|stop)/.test(attr)) + q : m;
    });
  }

  function decode(dataUrl) {
    var b64 = dataUrl.substring(dataUrl.indexOf(',') + 1);
    return decodeURIComponent(escape(atob(b64)));
  }

  function encode(svg) {
    return 'data:image/svg+xml;base64,' + btoa(unescape(encodeURIComponent(svg)));
  }

  /** A data: URL of an SVG plot, with dark-theme colours. */
  window.moaDarkPlotUrl = function (dataUrl) {
    try {
      return encode(darkSvg(decode(dataUrl)));
    } catch (e) {
      return dataUrl;
    }
  };
  window.moaDarkSvg = darkSvg;
})();
