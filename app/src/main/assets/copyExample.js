/*
    Maxima manual, added to every page by the app:
      - tapping a session example ("(%i1) ...") copies it to Maxima;
      - sections about packages the app cannot load get a note.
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
