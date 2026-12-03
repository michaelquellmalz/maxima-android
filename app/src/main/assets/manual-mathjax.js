/*
    Maxima on Android: MathJax settings for the bundled Maxima manual.
    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).

    The manual pages define window.MathJax themselves and then load MathJax
    from a CDN; engine/build-manual.sh changes them to load this file and
    the app's own MathJax (assets/mathjax) instead. This adds what the app's
    MathJax copy needs: the local font path, and no menu or speech features
    (their Web Worker cannot load from file:// pages).
*/
(function () {
  var mj = window.MathJax = window.MathJax || {};
  mj.loader = mj.loader || {};
  mj.loader.paths = mj.loader.paths || {};
  mj.loader.paths.fonts = 'file:///android_asset/mathjax/fonts';
  mj.options = mj.options || {};
  var off = {
    enableMenu: false, enableExplorer: false, enableSpeech: false,
    enableBraille: false, enableEnrichment: false, enableComplexity: false,
    a11y: { speech: false, braille: false },
    menuOptions: {
      settings: {
        enrich: false, speech: false, braille: false,
        collapsible: false, assistiveMml: false
      }
    }
  };
  for (var k in off) mj.options[k] = off[k];
  mj.svg = mj.svg || {};
  // formulas wider than the screen are broken into lines
  if (!mj.svg.displayOverflow) mj.svg.displayOverflow = 'linebreak';

  // The pages typeset only texinfo's @math (class tex2jax_process; the body
  // has class tex2jax_ignore). Some sections (e.g. Struve functions) have
  // formulas written as raw HTML, \(...\) and $$...$$: mark the paragraphs
  // that contain them so that they are typeset too.
  // The delimiters are set here because some texinfo versions write the
  // page's displayMath as '\[' in JavaScript, which is a bare "[".
  mj.tex = mj.tex || {};
  mj.tex.inlineMath = [['\\(', '\\)']];
  mj.tex.displayMath = [['\\[', '\\]'], ['$$', '$$']];
  function markRawMath() {
    var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    var marked = [];
    for (var n = walker.nextNode(); n; n = walker.nextNode()) {
      var t = n.data;
      if (t.indexOf('\\(') < 0 && t.indexOf('$$') < 0 && t.indexOf('\\[') < 0) continue;
      var e = n.parentElement;
      if (!e || e.closest('.tex2jax_process, pre, code, script, style')) continue;
      e.classList.add('tex2jax_process');
      marked.push(e);
    }
    // but not the code examples in what was marked
    marked.forEach(function (e) {
      var code = e.querySelectorAll('pre, code');
      for (var j = 0; j < code.length; j++) {
        if (code[j].closest('.tex2jax_process') === e) code[j].classList.add('tex2jax_ignore');
      }
    });
  }
  // Opened at an entry (page.html#anchor): the browser keeps the entry in
  // view while the page loads, but the formulas are typeset after that and
  // push it down. So go to it again when they are done, unless the reader
  // has touched or scrolled the page meanwhile.
  // (The app does the same after it has added its styles to the page:
  // ManualView; window.moaReaderMoved is shared with it.)
  window.moaReaderMoved = false;
  ['touchstart', 'wheel', 'keydown', 'mousedown'].forEach(function (ev) {
    window.addEventListener(ev, function () { window.moaReaderMoved = true; }, { passive: true });
  });
  window.addEventListener('hashchange', function () { window.moaReaderMoved = false; });
  function keepAnchor() {
    if (window.moaReaderMoved || !location.hash) return;
    var id;
    try { id = decodeURIComponent(location.hash.substring(1)); } catch (e) { return; }
    var t = document.getElementById(id);
    if (t) t.scrollIntoView();
  }

  mj.startup = mj.startup || {};
  var pageReady = mj.startup.pageReady;
  mj.startup.pageReady = function () {
    markRawMath();
    var p = pageReady ? pageReady() : MathJax.startup.defaultPageReady();
    return Promise.resolve(p).then(function (r) { keepAnchor(); return r; });
  };
})();
