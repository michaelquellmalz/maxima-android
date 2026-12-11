/*
    Maxima on Android: turning a 3D plot in the plot viewer. Dragging turns
    it (sideways about its vertical axis, up and down tilts it), two
    fingers zoom, a double tap goes back to the plot's own view. The app
    draws each view with gnuplot (PlotTurner.java): the page asks for one
    with MOAPLOT.view(rotX, rotZ, scale, screen height/width), the app answers with
    moaTurn.frame(n, scale) when view-n.svg is drawn.
    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
*/
(function () {
  'use strict';

  var MIN_SCALE = 0.4, MAX_SCALE = 4;
  var img = null;
  var home = null;          // the plot's own view {x, z, s}
  var view = null;          // the view asked for last
  var shownScale = 1;       // scale of the drawing shown
  var newest = 0;           // number of the newest drawing loaded
  var blobUrl = null;       // the dark copy shown
  var gesture = null;
  var lastTap = 0;
  var hint = null;

  function clamp(v, lo, hi) { return Math.max(lo, Math.min(hi, v)); }

  var asked = false;
  function ask() {
    if (asked || !view) return;
    asked = true;
    requestAnimationFrame(function () {
      asked = false;
      if (window.MOAPLOT) {
        MOAPLOT.view(view.x, view.z, view.s, window.innerHeight / Math.max(1, window.innerWidth));
      }
    });
  }

  // While a new drawing is made, the one shown is scaled to the zoom asked.
  function preview() {
    if (img && view) img.style.transform = 'scale(' + (view.s / shownScale) + ')';
  }

  function hideHint() {
    if (hint) {
      hint.style.opacity = '0';
      hint = null;
    }
  }

  function distance(t) {
    var dx = t[0].clientX - t[1].clientX, dy = t[0].clientY - t[1].clientY;
    return Math.sqrt(dx * dx + dy * dy) || 1;
  }

  function onStart(e) {
    if (!view) return;
    e.preventDefault();
    hideHint();
    var t = e.touches;
    if (t.length === 1) {
      gesture = { kind: 'turn', x0: t[0].clientX, y0: t[0].clientY,
                  vx: view.x, vz: view.z, moved: false };
    } else if (t.length === 2) {
      gesture = { kind: 'zoom', d0: distance(t), s0: view.s };
    }
  }

  function onMove(e) {
    if (!view || !gesture) return;
    e.preventDefault();
    var t = e.touches;
    if (gesture.kind === 'turn' && t.length === 1) {
      var dx = t[0].clientX - gesture.x0, dy = t[0].clientY - gesture.y0;
      if (Math.abs(dx) + Math.abs(dy) > 8) gesture.moved = true;
      // half a turn for a drag across the smaller side of the screen
      var k = 180 / Math.max(200, Math.min(window.innerWidth, window.innerHeight));
      var z = (gesture.vz - dx * k) % 360;
      view.z = z < 0 ? z + 360 : z;
      view.x = clamp(gesture.vx - dy * k, 0, 180);
      ask();
    } else if (gesture.kind === 'zoom' && t.length === 2) {
      view.s = clamp(gesture.s0 * distance(t) / gesture.d0, MIN_SCALE, MAX_SCALE);
      preview();
      ask();
    }
  }

  function onEnd(e) {
    if (!view || !gesture) return;
    e.preventDefault();
    if (e.touches.length > 0) {
      // from two fingers to one: go on turning from here
      if (e.touches.length === 1) {
        gesture = { kind: 'turn', x0: e.touches[0].clientX, y0: e.touches[0].clientY,
                    vx: view.x, vz: view.z, moved: true };
      }
      return;
    }
    var tap = gesture.kind === 'turn' && !gesture.moved;
    gesture = null;
    if (!tap) return;
    var now = Date.now();
    if (now - lastTap < 350) {
      lastTap = 0;
      moaTurn.reset();
    } else {
      lastTap = now;
    }
  }

  function show(url, scale) {
    var next = new Image();
    next.onload = function () {
      img.src = url;
      shownScale = scale;
      preview();
    };
    next.src = url;
  }

  window.moaTurn = {
    /** gnuplot has run the plot: its own view, and the view to show. */
    ready: function (x, z, s, cx, cz, cs, hintText) {
      home = { x: x, z: z, s: s };
      view = { x: cx, z: cz, s: cs };
      shownScale = s;
      img = document.getElementById('plot');
      if (cx !== x || cz !== z || cs !== s) ask();
      if (hintText) {
        hint = document.createElement('div');
        hint.className = 'hint';
        hint.textContent = hintText;
        document.body.appendChild(hint);
        setTimeout(hideHint, 5000);
      }
    },

    /** Drawing n (at scale) is ready as view-n.svg. */
    frame: function (n, scale) {
      if (n <= newest) return;
      newest = n;
      var url = 'view-' + n + '.svg';
      window.moaCurrent = url;   // what copy, share and save take
      if (window.moaDarkSvg) {
        fetch(url).then(function (r) { return r.text(); }).then(function (t) {
          if (n !== newest) return;
          var old = blobUrl;
          blobUrl = URL.createObjectURL(new Blob([moaDarkSvg(t)], { type: 'image/svg+xml' }));
          show(blobUrl, scale);
          if (old) setTimeout(function () { URL.revokeObjectURL(old); }, 1000);
        }).catch(function () { show(url, scale); });
      } else {
        show(url, scale);
      }
    },

    /** Back to the plot's own view. */
    reset: function () {
      if (!home) return;
      view = { x: home.x, z: home.z, s: home.s };
      preview();
      ask();
    }
  };

  // The screen changed its shape (the phone was turned, a split screen):
  // a drawing of a view is made again to fit it; the plot itself fits as it is.
  var resized = null;
  window.addEventListener('resize', function () {
    if (!newest) return;
    clearTimeout(resized);
    resized = setTimeout(ask, 150);
  });

  document.addEventListener('touchstart', onStart, { passive: false });
  document.addEventListener('touchmove', onMove, { passive: false });
  document.addEventListener('touchend', onEnd, { passive: false });
  document.addEventListener('touchcancel', onEnd, { passive: false });
})();
