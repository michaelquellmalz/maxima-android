/*
    Maxima manual, added to every page by the app:
      - tapping a session example ("(%i1) ...") copies it to Maxima;
      - sections about packages the app cannot load get a note;
      - wide examples (Maxima's 2D output) are shown a little smaller.
    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
*/
(function () {
  if (window.moaExamplesReady) return;
  window.moaExamplesReady = true;
  var nodes = document.querySelectorAll('pre.example, pre.example-preformatted, div.example pre');
  for (var i = 0; i < nodes.length; i++) {
    if (nodes[i].textContent.indexOf('(%i') < 0) continue;
    nodes[i].style.cursor = 'pointer';
    nodes[i].addEventListener('click', function (ev) {
      if (window.MOAMAN) window.MOAMAN.copyExample(ev.currentTarget.textContent);
    });
  }

  // Examples keep their lines (the app's page style: white-space: pre), as
  // the 2D output is drawn with spaces. One wider than the screen is shown
  // smaller, down to 3/4 of its size, and scrolls sideways if that is not
  // enough.
  var MIN_SCALE = 0.75;
  function fitExamples() {
    var pres = document.querySelectorAll('pre');
    for (var i = 0; i < pres.length; i++) {
      var p = pres[i];
      p.style.fontSize = '';
      var cs = getComputedStyle(p);
      var pad = (parseFloat(cs.paddingLeft) || 0) + (parseFloat(cs.paddingRight) || 0);
      var need = p.scrollWidth - pad, room = p.clientWidth - pad;
      if (room > 0 && need > room + 1) {
        var size = parseFloat(cs.fontSize) || 13;
        p.style.fontSize = (size * Math.max(MIN_SCALE, room / need)) + 'px';
      }
    }
  }
  fitExamples();
  var fitTimer = null;
  window.addEventListener('resize', function () {
    clearTimeout(fitTimer);
    fitTimer = setTimeout(fitExamples, 150);
  });

  // Heading ids (texinfo) of the sections about packages that cannot be
  // loaded on the phone; keep in step with *moa-unavailable-packages* in
  // init.lisp.
  var unavailable = ['Package-lapack', 'Package-cobyla', 'Functions-and-Variables-for-FFTPACK5'];
  var heads = document.querySelectorAll('h2[id], h3[id]');
  for (var j = 0; j < heads.length; j++) {
    for (var k = 0; k < unavailable.length; k++) {
      if (heads[j].id.indexOf(unavailable[k]) !== 0) continue;
      var note = document.createElement('p');
      note.textContent = 'Note: this package is not available in Maxima on Android. '
        + 'It cannot be compiled on the phone.';
      note.style.cssText = 'border-left:4px solid #e65100;padding:6px 10px;'
        + 'background:rgba(230,81,0,0.1);font-weight:bold';
      heads[j].parentNode.insertBefore(note, heads[j].nextSibling);
      break;
    }
  }
})();
