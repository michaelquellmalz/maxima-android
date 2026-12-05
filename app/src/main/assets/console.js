/*
    Maxima on Android: worksheet logic. The app (Java) calls the functions
    of window.moa; the page calls back through window.MOA (a Java object).

    This file is part of MaximaOnAndroid.

    MaximaOnAndroid is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 2 of the License, or
    (at your option) any later version.

    MaximaOnAndroid is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with MaximaOnAndroid.  If not, see <http://www.gnu.org/licenses/>.
*/
(function () {
  'use strict';

  var results = [];          // {tex, text, label, session, el}
  var sessionNo = 0;         // labels such as %o3 belong to one Maxima session
  var pending = [];          // results waiting for MathJax
  var mathIsReady = false;
  var typesetChain = Promise.resolve();
  var batchInput = /^(\(%i\d+\) )(.+)$/;
  // Results with longer TeX are not typeset unless asked (slow, and they
  // need much memory); results with longer text show only its beginning.
  var LONG_TEX = 20000, SHORT_TEXT = 3000;

  function sheet() { return document.getElementById('sheet'); }

  function bridge() { return window.MOA || null; }

  function nearBottom() {
    var doc = document.documentElement;
    return (window.innerHeight + window.scrollY) >= (doc.scrollHeight - 160);
  }

  function scrollToEnd() {
    window.scrollTo(0, document.documentElement.scrollHeight);
  }

  // Run fn, keeping the view at the bottom if it was there before.
  function appending(fn, force) {
    var stick = force || nearBottom();
    fn();
    if (stick) scrollToEnd();
  }

  function appendText(s, cls) {
    var parent = sheet();
    var last = parent.lastChild;
    if (!cls && last && last.nodeType === 3) {
      last.appendData(s);
    } else if (cls) {
      var span = document.createElement('span');
      span.className = cls;
      span.textContent = s;
      parent.appendChild(span);
    } else {
      parent.appendChild(document.createTextNode(s));
    }
  }

  function appendInput(s) {
    var span = document.createElement('span');
    span.className = 'input';
    span.textContent = s;
    span.addEventListener('click', function () {
      var b = bridge();
      if (b) b.reuseInput(s);
    });
    sheet().appendChild(span);
  }

  // Long sessions: keep the page (and the WebView's memory) bounded by
  // removing the oldest part of the worksheet. Maxima keeps all results.
  var MAX_RESULTS = 300, TRIM_TO = 250, firstLive = 0;
  function trim() {
    if (results.length - firstLive <= MAX_RESULTS) return;
    var keepFrom = results.length - TRIM_TO;
    var stop = results[keepFrom].el;
    var parent = sheet();
    while (parent.firstChild && parent.firstChild !== stop) {
      parent.removeChild(parent.firstChild);
    }
    for (var i = firstLive; i < keepFrom; i++) results[i].el = null;
    firstLive = keepFrom;
    forgetRemovedPlots();
    var note = document.createElement('div');
    note.className = 'trimmed';
    note.textContent = '… earlier output removed to save memory …';
    parent.insertBefore(note, stop);
  }

  // Plots in the worksheet: their original (light) SVG data URL; in the
  // dark theme the image shows a copy with dark colours (plot-dark.js).
  var dark = false;
  var plotImages = [];       // {img, light, removed}, oldest first
  // Plot images kept in the page at most (characters of their data URLs);
  // beyond that the oldest are replaced by a note (tap opens the plot).
  var PLOT_BUDGET = 12000000;

  function showPlotImage(p) {
    var url = p.light;
    if (dark && window.moaDarkPlotUrl) url = window.moaDarkPlotUrl(url);
    p.img.src = url;
  }

  function forgetRemovedPlots() {
    plotImages = plotImages.filter(function (p) { return p.img.isConnected; });
  }

  function limitPlots() {
    var total = 0;
    plotImages.forEach(function (p) { total += p.light.length; });
    while (total > PLOT_BUDGET && plotImages.length > 1) {
      var p = plotImages.shift();
      total -= p.light.length;
      var div = p.img.parentNode;
      if (div) {
        div.removeChild(p.img);
        div.className += ' placeholder';
        div.textContent = p.removed;
      }
    }
  }

  function typeset(r) {
    var math = r.el.querySelector('.math');
    if (!mathIsReady) { pending.push(r); return; }
    typesetChain = typesetChain.then(function () {
      // Tell MathJax how wide the result may be, so long results are
      // broken into lines that fit the screen (phone or tablet).
      var em = parseFloat(getComputedStyle(math).fontSize) || 16;
      var width = math.clientWidth || (window.innerWidth - 80);
      return MathJax.tex2svgPromise(r.tex, {
        display: true, em: em, ex: em / 2, containerWidth: width
      });
    }).then(function (node) {
      if (!r.el) return; // removed meanwhile
      math.textContent = '';
      math.appendChild(node);
      if (nearBottom()) scrollToEnd();
    }).catch(function (e) {
      console.log('MathJax failed: ' + e);
    });
  }

  // A result ends the current line of text.
  function endLine() {
    var last = sheet().lastChild;
    if (last && last.nodeType === 3 && /[^\n]$/.test(last.data)) {
      appendText('\n');
    }
  }

  function button(label, onClick) {
    var b = document.createElement('button');
    b.className = 'more';
    b.textContent = label;
    b.addEventListener('click', function (e) {
      e.stopPropagation(); // not a tap on the result
      onClick();
    });
    return b;
  }

  // A long result: the beginning of its text, and buttons to show it all
  // as text or as a formula.
  function showLong(r, math, fallback) {
    var text = r.text || r.tex;
    if (text.length > SHORT_TEXT) {
      fallback.textContent = text.substring(0, SHORT_TEXT) + ' …';
    }
    var bar = document.createElement('div');
    bar.className = 'long';
    var note = document.createElement('span');
    note.textContent = 'Long result (' + text.length + ' characters). ';
    bar.appendChild(note);
    if (text.length > SHORT_TEXT) {
      bar.appendChild(button('Show all text', function () {
        fallback.textContent = text;
        bar.removeChild(bar.querySelector('.all'));
      })).classList.add('all');
    }
    bar.appendChild(button('Show as formula', function () {
      math.removeChild(bar);
      typeset(r);
    }));
    math.appendChild(bar);
  }

  window.moa = {
    /** Plain output text from Maxima. */
    text: function (s) {
      appending(function () {
        // Lines like "(%i3) expr;" come from batch(): make them reusable.
        var lines = s.split('\n');
        for (var i = 0; i < lines.length; i++) {
          var m = lines[i].match(batchInput);
          if (m) {
            appendText(m[1], 'prompt');
            appendInput(m[2]);
          } else if (lines[i] !== '') {
            appendText(lines[i]);
          }
          if (i < lines.length - 1) appendText('\n');
        }
      });
    },

    /** The input prompt, e.g. "(%i3) ". */
    prompt: function (s) {
      appending(function () { appendText(s, 'prompt'); });
    },

    /** The command the user sent. */
    input: function (s) {
      appending(function () {
        appendInput(s);
        appendText('\n');
      }, true);
    },

    /** A result: label like "%o3" (or ""), TeX, one-line input form. */
    result: function (label, tex, text) {
      var index = results.length;
      var div = document.createElement('div');
      div.className = 'result';
      var lab = document.createElement('span');
      lab.className = 'label';
      lab.textContent = label ? '(' + label + ')' : '';
      var math = document.createElement('div');
      math.className = 'math';
      var fallback = document.createElement('span');
      fallback.className = 'fallback';
      fallback.textContent = text || tex;
      math.appendChild(fallback);
      div.appendChild(lab);
      div.appendChild(math);
      div.addEventListener('click', function () {
        var b = bridge();
        if (b) b.resultTapped(index);
      });
      var r = { tex: tex, text: text, label: label, session: sessionNo, el: div };
      results.push(r);
      var long = tex.length > LONG_TEX;
      if (long) showLong(r, math, fallback);
      appending(function () {
        endLine();
        sheet().appendChild(div);
      });
      if (!long) {
        if (mathIsReady) typeset(r); else pending.push(r);
      }
      trim();
    },

    /**
     * Plot number n: dataUrl is the SVG as a data: URL, or "" if it is too
     * large to show here (then the text tooLarge is shown instead); removed
     * is shown if it is later taken out of the page to save memory.
     */
    plot: function (n, dataUrl, tooLarge, removed) {
      var div = document.createElement('div');
      div.className = 'plot';
      if (dataUrl) {
        var img = document.createElement('img');
        img.alt = 'plot';
        img.onload = function () {
          img.onload = null;
          if (nearBottom()) scrollToEnd();
        };
        plotImages.push({ img: img, light: dataUrl, removed: removed || tooLarge });
        showPlotImage(plotImages[plotImages.length - 1]);
        div.appendChild(img);
      } else {
        div.className += ' placeholder';
        div.textContent = tooLarge;
      }
      div.addEventListener('click', function () {
        var b = bridge();
        if (b) b.plotTapped(n);
      });
      appending(function () {
        endLine();
        sheet().appendChild(div);
      });
      limitPlots();
    },

    /** Called once MathJax has started. */
    mathReady: function () {
      mathIsReady = true;
      var p = pending;
      pending = [];
      p.forEach(typeset);
    },

    /** Dark theme on or off: colours of the page and of the plots. */
    setDark: function (on) {
      on = !!on;
      document.documentElement.classList.toggle('dark', on);
      if (on === dark) return;
      dark = on;
      plotImages.forEach(showPlotImage);
    },

    clear: function () {
      sheet().textContent = '';
      plotImages = [];
      for (var i = firstLive; i < results.length; i++) results[i].el = null;
      firstLive = results.length;
    },

    setMathSize: function (px) {
      document.documentElement.style.setProperty('--math-size', px + 'px');
    },

    setTextSize: function (px) {
      document.body.style.fontSize = px + 'px';
    },

    scrollToEnd: scrollToEnd,

    /** JSON with the TeX and the input form of result number i. */
    resultData: function (i) {
      var r = results[i];
      return JSON.stringify(r ? {
        tex: r.tex, text: r.text, label: r.label,
        // whether its label (%o3) still means this result in Maxima
        current: r.session === sessionNo
      } : null);
    },

    /** Maxima was (re)started: the labels of earlier results mean nothing now. */
    newSession: function () {
      sessionNo++;
    },

    select: function (i) {
      results.forEach(function (r, j) {
        if (r.el) r.el.classList.toggle('selected', j === i);
      });
    },

    /**
     * Renders result i as a PNG (black on white) and passes it as a data URL
     * to MOA.onPng(requestId, dataUrl); errors go to MOA.onPngError.
     */
    renderPng: function (i, requestId, scale) {
      var b = bridge();
      var r = results[i];
      var svg = r && r.el && r.el.querySelector('mjx-container svg');
      if (!svg) {
        if (b) b.onPngError(requestId, 'not rendered');
        return;
      }
      try {
        scale = scale || 3;
        var rect = svg.getBoundingClientRect();
        var w = Math.max(1, Math.ceil(rect.width * scale));
        var h = Math.max(1, Math.ceil(rect.height * scale));
        var pad = Math.round(8 * scale);
        var clone = svg.cloneNode(true);
        clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
        clone.setAttribute('xmlns:xlink', 'http://www.w3.org/1999/xlink');
        clone.setAttribute('width', w);
        clone.setAttribute('height', h);
        clone.setAttribute('style', 'color:#000');
        var data = new XMLSerializer().serializeToString(clone);
        var img = new Image();
        img.onload = function () {
          var c = document.createElement('canvas');
          c.width = w + 2 * pad;
          c.height = h + 2 * pad;
          var g = c.getContext('2d');
          g.fillStyle = '#fff';
          g.fillRect(0, 0, c.width, c.height);
          g.drawImage(img, pad, pad, w, h);
          b.onPng(requestId, c.toDataURL('image/png'));
        };
        img.onerror = function () { b.onPngError(requestId, 'image error'); };
        img.src = 'data:image/svg+xml;base64,' +
          btoa(unescape(encodeURIComponent(data)));
      } catch (e) {
        if (b) b.onPngError(requestId, String(e));
      }
    }
  };
})();
