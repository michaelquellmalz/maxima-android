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
  // {img, light, removed}, oldest first; an animation also has frames
  // (their light URLs, light is the one shown), dark (copies made so far),
  // size, div and stop
  var plotImages = [];
  // Plot images kept in the page at most (characters of their data URLs);
  // beyond that the oldest are replaced by a note (tap opens the plot).
  var PLOT_BUDGET = 12000000;

  function showPlotImage(p) {
    var url = p.light;
    if (dark && window.moaDarkPlotUrl) {
      if (p.frames) {
        url = p.dark[p.cur] || (p.dark[p.cur] = window.moaDarkPlotUrl(url));
      } else {
        url = window.moaDarkPlotUrl(url);
      }
    }
    p.img.src = url;
  }

  // A plot is at most as high as the worksheet with the keyboard hidden,
  // less room for its command above and a line below (console.css). The
  // keyboard makes the page lower, so the largest height seen at the
  // current width counts.
  var viewWidth = 0, viewHeight = 0;
  function updateViewHeight() {
    if (window.innerWidth !== viewWidth) {
      viewWidth = window.innerWidth;
      viewHeight = 0;
    }
    if (window.innerHeight > viewHeight) {
      viewHeight = window.innerHeight;
      document.documentElement.style.setProperty('--sheet-height', viewHeight + 'px');
    }
  }
  window.addEventListener('resize', updateViewHeight);
  updateViewHeight();

  // Copying a selection of the worksheet (long-press, then drag the
  // handles over several commands and results): commands and other text as
  // selected, results as their label and one-line input form, e.g.
  // "(%o2) x^3/3" (selected formulas would give their glyphs), plots left
  // out. So the copy can be pasted into Maxima or a text file.
  document.addEventListener('copy', function (e) {
    var sel = window.getSelection();
    if (!sel || sel.isCollapsed || !sel.rangeCount || !e.clipboardData) return;
    var range = sel.getRangeAt(0), parent = sheet();
    if (!parent.contains(range.commonAncestorContainer)
        && !range.commonAncestorContainer.contains(parent)) return;
    var out = '';
    for (var n = parent.firstChild; n; n = n.nextSibling) {
      if (!range.intersectsNode(n)) continue;
      if (n.moaCopy !== undefined) {
        if (out && !/\n$/.test(out)) out += '\n';
        out += n.moaCopy + '\n';
      } else if (n.nodeType === 1 && (n.classList.contains('plot')
          || n.classList.contains('trimmed'))) {
        continue;
      } else {
        // the selected part of this text or command
        var part = document.createRange();
        part.selectNodeContents(n);
        if (range.compareBoundaryPoints(Range.START_TO_START, part) > 0) {
          part.setStart(range.startContainer, range.startOffset);
        }
        if (range.compareBoundaryPoints(Range.END_TO_END, part) < 0) {
          part.setEnd(range.endContainer, range.endOffset);
        }
        out += part.toString();
      }
    }
    // no empty lines where plots were left out
    e.clipboardData.setData('text/plain', out.replace(/\n{2,}/g, '\n').replace(/\n+$/, '\n'));
    e.preventDefault();
  });

  // The view stays at the end, unless the user scrolled away from it, when
  // the window changes size (keyboard, rotation, split screen, theme) or
  // the page grows later (formulas typeset, plots loaded).
  var stickToEnd = true;
  window.addEventListener('scroll', function () { stickToEnd = nearBottom(); });
  function keepEnd() {
    if (stickToEnd) scrollToEnd();
  }
  window.addEventListener('resize', keepEnd);
  document.addEventListener('DOMContentLoaded', function () {
    if (window.ResizeObserver) new ResizeObserver(keepEnd).observe(document.body);
  });

  // A tap on the waiting prompt (the last line, e.g. "(%i3)") or below it
  // goes to the input field.
  document.addEventListener('click', function (e) {
    var s = sheet(), last = s && s.lastChild;
    if (!last || last.className !== 'prompt') return;
    if (e.clientY < last.getBoundingClientRect().top) return;
    if (window.getSelection && String(window.getSelection()) !== '') return;
    var b = bridge();
    if (b && b.promptTapped) b.promptTapped();
  });

  function forgetRemovedPlots() {
    plotImages = plotImages.filter(function (p) { return p.img.isConnected; });
  }

  function limitPlots() {
    var total = 0;
    plotImages.forEach(function (p) { total += p.size || p.light.length; });
    while (total > PLOT_BUDGET && plotImages.length > 1) {
      var p = plotImages.shift();
      total -= p.size || p.light.length;
      if (p.stop) p.stop();
      var div = p.div || p.img.parentNode;
      if (div) {
        p.img.remove();
        div.className += ' placeholder';
        div.textContent = p.removed;
      }
    }
  }

  // The SVG is sized in ex of the page's font, so MathJax must know the
  // real ex to fit lines to the width (about 0.54 em in Android's serif
  // font, not the 0.5 em MathJax assumes).
  var exRatio = 0;
  function exSize(el, em) {
    if (!exRatio) {
      var probe = document.createElement('div');
      probe.style.cssText = 'position:absolute;visibility:hidden;width:100ex;height:0';
      el.appendChild(probe);
      var w = probe.getBoundingClientRect().width;
      el.removeChild(probe);
      var fs = parseFloat(getComputedStyle(el).fontSize) || 16;
      exRatio = w > 0 ? w / 100 / fs : 0.5;
    }
    return em * exRatio;
  }

  // MathJax breaks lines only between the parts of a formula, not inside
  // text: a long string (\text{...}, see moa-tex-text in init.lisp) was cut
  // off at the edge. Long text runs get break points after spaces and
  // / , ; . - and, where a run has none, every LONG_WORD characters.
  var LONG_RUN = 20, LONG_WORD = 20, BREAK_AFTER = ' /,;.-';
  var TEXT_RUN = new RegExp('\\\\text\\{([^{}\\\\]{' + LONG_RUN + ',})\\}', 'g');
  function breakableText(tex) {
    return tex.replace(TEXT_RUN, function (m, s) {
      var parts = [], piece = '', word = 0;
      for (var i = 0; i < s.length; i++) {
        var c = s.charAt(i);
        piece += c;
        word = BREAK_AFTER.indexOf(c) >= 0 ? 0 : word + 1;
        // after ". " only once, after the space
        var more = i + 1 < s.length && BREAK_AFTER.indexOf(s.charAt(i + 1)) >= 0;
        if ((word === 0 && !more) || word >= LONG_WORD) {
          parts.push(piece);
          piece = '';
          word = 0;
        }
      }
      if (piece) parts.push(piece);
      return parts.map(function (p) {
        // a space at the end of \text{...} could be dropped: written as \
        var sp = / $/.test(p);
        return '\\text{' + p.replace(/ $/, '') + '}' + (sp ? '\\ ' : '');
      }).join('\\allowbreak ');
    });
  }

  function typeset(r, fit) {
    var math = r.el.querySelector('.math');
    if (!mathIsReady) { pending.push(r); return; }
    var width;
    typesetChain = typesetChain.then(function () {
      // Tell MathJax how wide the result may be, so long results are
      // broken into lines that fit the screen (phone or tablet).
      var em = parseFloat(getComputedStyle(math).fontSize) || 16;
      width = math.clientWidth || (window.innerWidth - 80);
      return MathJax.tex2svgPromise(breakableText(r.tex), {
        display: true, em: em, ex: exSize(math, em),
        containerWidth: width * (fit || 1)
      });
    }).then(function (node) {
      if (!r.el) return; // removed meanwhile
      math.textContent = '';
      math.appendChild(node);
      // The lines can come out wider than asked (the device's font metrics
      // differ from MathJax's): once, ask for less by the overshoot.
      var got = math.scrollWidth;
      if (!fit && width > 0 && got > math.clientWidth + 2) {
        typeset(r, 0.98 * math.clientWidth / got);
      }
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

    /** Text in small print: Maxima's start-up message. */
    note: function (s) {
      appending(function () { appendText(s, 'note'); });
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
      // copied in Maxima's input form when it is part of a selection
      div.moaCopy = (label ? '(' + label + ') ' : '') + (text || tex);
      var r = { tex: tex, text: text, label: label, session: sessionNo, el: div };
      results.push(r);
      var long = tex.length > LONG_TEX;
      if (long) showLong(r, math, fallback);
      appending(function () {
        // results of one command (disp in a loop, …): no empty line between
        var s = sheet(), last = s.lastChild, prev = last && last.previousSibling;
        if (last && last.nodeType === 3 && last.data === '\n'
            && prev && prev.className === 'result') {
          s.removeChild(last);
        }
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
          // its aspect ratio limits its width when the height is limited
          if (img.naturalWidth > 0 && img.naturalHeight > 0) {
            img.style.setProperty('--aspect', img.naturalWidth / img.naturalHeight);
          }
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

    /**
     * An animation (with_slider, with_slider_draw, ...): plots n, n+1, ...
     * as data: URLs ("" if one is too large), one for each value of the
     * variable, shown one at a time with a slider and a play button
     * (fps pictures a second). Tapping the picture opens the one shown.
     */
    animation: function (n, dataUrls, values, variable, fps, tooLarge, removed,
                         playLabel, pauseLabel) {
      var div = document.createElement('div');
      div.className = 'plot anim';
      if (dataUrls.indexOf('') >= 0) {
        div.className += ' placeholder';
        div.textContent = tooLarge;
        div.addEventListener('click', function () {
          var b = bridge();
          if (b) b.plotTapped(n);
        });
        appending(function () {
          endLine();
          sheet().appendChild(div);
        });
        return;
      }
      var box = document.createElement('div');
      box.className = 'anim-box';
      var img = document.createElement('img');
      img.alt = 'animation';
      var size = 0;
      dataUrls.forEach(function (u) { size += u.length; });
      var p = { img: img, light: dataUrls[0], frames: dataUrls, dark: [], cur: 0,
                size: size, div: div, removed: removed };
      img.onload = function () {
        img.onload = null;
        if (img.naturalWidth > 0 && img.naturalHeight > 0) {
          box.style.setProperty('--aspect', img.naturalWidth / img.naturalHeight);
        }
        if (nearBottom()) scrollToEnd();
      };
      // the picture, or the note once it was taken out (limitPlots)
      div.addEventListener('click', function (e) {
        if (e.target !== img && !div.classList.contains('placeholder')) return;
        var b = bridge();
        if (b) b.plotTapped(n + p.cur);
      });
      box.appendChild(img);

      var bar = document.createElement('div');
      bar.className = 'anim-bar';
      var play = document.createElement('button');
      play.className = 'anim-play';
      var slider = document.createElement('input');
      slider.type = 'range';
      slider.min = 0;
      slider.max = dataUrls.length - 1;
      slider.step = 1;
      slider.value = 0;
      var value = document.createElement('span');
      value.className = 'anim-value';
      bar.appendChild(play);
      bar.appendChild(slider);
      bar.appendChild(value);
      box.appendChild(bar);
      div.appendChild(box);

      var PLAY = '<svg viewBox="0 0 24 24" width="24" height="24"><path d="M8 5v14l11-7z"/></svg>';
      var PAUSE = '<svg viewBox="0 0 24 24" width="24" height="24">'
          + '<path d="M6 19h4V5H6v14zm8-14v14h4V5h-4z"/></svg>';
      var timer = null;
      function show(i) {
        p.cur = i;
        p.light = dataUrls[i];
        slider.value = i;
        value.textContent = variable + ' = ' + values[i];
        if (p.img.parentNode) showPlotImage(p);
      }
      function setPlaying(on) {
        if (timer) { clearInterval(timer); timer = null; }
        if (on) {
          timer = setInterval(function () {
            show((p.cur + 1) % dataUrls.length);
          }, 1000 / (fps > 0 ? fps : 2));
        }
        play.innerHTML = on ? PAUSE : PLAY;
        play.title = on ? pauseLabel : playLabel;
        play.setAttribute('aria-label', play.title);
      }
      p.stop = function () { setPlaying(false); };
      play.addEventListener('click', function () { setPlaying(!timer); });
      slider.addEventListener('input', function () {
        setPlaying(false);
        show(+slider.value);
      });
      setPlaying(false);
      plotImages.push(p);
      show(0);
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
      p.forEach(function (r) { typeset(r); });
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

    /** Largest width of plots in the worksheet (px); 0: the full width. */
    setPlotWidth: function (px) {
      document.documentElement.style.setProperty('--plot-width', px > 0 ? px + 'px' : '100%');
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

    /**
     * The worksheet as a web page that needs nothing else (formulas as
     * SVG, plots as images), handed to the app's onHtml to be saved. It has
     * the colours the app shows: in the dark theme a dark page with the
     * dark copies of the plots. The page says which colours it has, so that
     * a browser's automatic dark mode leaves it alone (otherwise it darkens
     * the page but only dims the plots, which then look light grey).
     */
    exportHtml: function (title) {
      var copy = sheet().cloneNode(true);
      if (!dark) {
        var lights = new Map();
        plotImages.forEach(function (p) { lights.set(p.img, p.light); });
        var orig = sheet().querySelectorAll('img'), imgs = copy.querySelectorAll('img');
        for (var i = 0; i < imgs.length && i < orig.length; i++) {
          var light = lights.get(orig[i]);
          if (light) imgs[i].src = light;
        }
      }
      // (in the dark theme the images already show the dark copies, as data URLs)
      copy.querySelectorAll('button, input').forEach(function (e) { e.remove(); });
      copy.querySelectorAll('.selected').forEach(function (e) { e.classList.remove('selected'); });
      // The page may not read console.css (an asset): the app puts it in
      // place of this marker. MathJax's CSS follows.
      var css = '/*@CONSOLE_CSS@*/\n';
      for (var s = 0; s < document.styleSheets.length; s++) {
        try {
          var rules = document.styleSheets[s].cssRules;
          for (var j = 0; j < rules.length; j++) css += rules[j].cssText + '\n';
        } catch (e) { /* a style sheet that cannot be read */ }
      }
      function esc(t) {
        return String(t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;');
      }
      var html = '<!DOCTYPE html>\n<html' + (dark ? ' class="dark"' : '')
          + ' style="' + esc(document.documentElement.getAttribute('style') || '')
          + '"><head><meta charset="utf-8">\n'
          + '<meta name="viewport" content="width=device-width, initial-scale=1">\n'
          + '<meta name="color-scheme" content="' + (dark ? 'dark' : 'only light') + '">\n'
          + '<title>' + esc(title) + '</title>\n<style>\n' + css + '</style>\n</head>\n'
          + '<body style="' + esc(document.body.getAttribute('style') || '') + '">\n'
          + '<div id="sheet">' + copy.innerHTML + '</div>\n</body></html>\n';
      var b = bridge();
      if (b) b.onHtml(html);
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
