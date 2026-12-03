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
  mj.tex = mj.tex || {};
  var display = mj.tex.displayMath || [['\[', '\]']];
  if (!display.some(function (d) { return d[0] === '$$'; })) display.push(['$$', '$$']);
  mj.tex.displayMath = display;
  function markRawMath() {
    var blocks = document.querySelectorAll('p, dd, li, td, blockquote, div.display');
    for (var i = 0; i < blocks.length; i++) {
      var b = blocks[i];
      if (b.closest('.tex2jax_process, pre, code')) continue;
      var t = b.textContent;
      if (t.indexOf('\(') >= 0 || t.indexOf('$$') >= 0 || t.indexOf('\[') >= 0) {
        b.classList.add('tex2jax_process');
      }
    }
  }
  mj.startup = mj.startup || {};
  var pageReady = mj.startup.pageReady;
  mj.startup.pageReady = function () {
    markRawMath();
    return pageReady ? pageReady() : MathJax.startup.defaultPageReady();
  };
})();
