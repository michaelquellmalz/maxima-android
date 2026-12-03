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
  mj.startup = mj.startup || {};
  var pageReady = mj.startup.pageReady;
  mj.startup.pageReady = function () {
    markRawMath();
    return pageReady ? pageReady() : MathJax.startup.defaultPageReady();
  };
})();
