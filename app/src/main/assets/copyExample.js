/*
    Maxima manual: tapping a session example ("(%i1) ...") copies it to
    Maxima. This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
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
})();
