# Generates the launcher icon (design K: a ξ over an M, with a gap).
# Usage: python3 art/gen_icon.py
# The gap is a wider stroke of the background colour under the ξ. That works
# because the adaptive icon's background is that one colour. The themed icon
# (one colour) shows the M half transparent instead.
import math, os, sys

REPO = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
BLUE, WHITE, CORAL = '#1B5BC6', '#FFFFFF', '#FF8A7A'
W_M, W_XI, W_GAP = 8.5, 7.0, 15.0
XSHIFT = 6

XI = ('M{34},20 C{39},23 {45},24 {50},22 '
      'M{49},27 C{39},27 {33},31 {33},38 C{33},44 {39},47 {46},47 '
      'C{36},47 {30},52 {30},60 C{30},68 {37},72 {46},72 C{53},72 {55},77 {50},83')
M = [(40, 76), (40, 34), (59, 58), (78, 34), (78, 76)]
XI_PTS = [(34, 20), (39, 23), (45, 24), (50, 22), (49, 27), (39, 27), (33, 31), (33, 38),
          (33, 44), (39, 47), (46, 47), (36, 47), (30, 52), (30, 60), (30, 68), (37, 72),
          (46, 72), (53, 72), (55, 77), (50, 83)]
XI_PTS = [(x - XSHIFT, y) for x, y in XI_PTS]

# fit: bounding box of the shapes (control points bound Béziers), centred,
# farthest point within r = 29.5 of the centre (the safe zone is 33).
pts = M + XI_PTS
minx, maxx = min(p[0] for p in pts) - W_M/2, max(p[0] for p in pts) + W_M/2
miny, maxy = min(p[1] for p in pts) - W_M/2, max(p[1] for p in pts) + W_M/2
cx, cy = (minx + maxx) / 2, (miny + maxy) / 2
reach = max(math.hypot(p[0]-cx, p[1]-cy) + W_M/2 for p in pts)
S = 29.5 / reach
f = lambda v: ('%.2f' % v).rstrip('0').rstrip('.')
def T(x, y): return f(54 + S*(x - cx)) + ',' + f(54 + S*(y - cy))

import re
def xi_d():
    # numbers in braces are x (shifted), the following ones y
    toks = re.findall(r'([MC])|\{(\d+)\},(\d+)', XI)
    out = ''
    for cmd, x, y in toks:
        out += cmd if cmd else T(int(x) - XSHIFT, int(y)) + ' '
    return out.strip().replace(' C', 'C').replace(' M', 'M')
XI_D = xi_d()
M_D = 'M' + 'L'.join(T(*p) for p in M)
wm, wx, wg = S*W_M, S*W_XI, S*W_GAP
print('scale %.3f' % S)

def svg(view, bg):
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view}">
  <!-- Maxima on Android: a ξ over an M (after Maxima's logo). Made by art/gen_icon.py. -->
  {bg}
  <g fill="none" stroke-linecap="round" stroke-linejoin="round">
    <path d="{M_D}" stroke="{WHITE}" stroke-width="{f(wm)}"/>
    <path d="{XI_D}" stroke="{BLUE}" stroke-width="{f(wg)}"/>
    <path d="{XI_D}" stroke="{CORAL}" stroke-width="{f(wx)}"/>
  </g>
</svg>
'''
art = os.path.join(REPO, 'art'); os.makedirs(art, exist_ok=True)
open(os.path.join(art, 'icon.svg'), 'w').write(
    svg('18 18 72 72', f'<circle cx="54" cy="54" r="36" fill="{BLUE}"/>'))
open(os.path.join(art, 'icon-adaptive.svg'), 'w').write(
    svg('0 0 108 108', f'<rect width="108" height="108" fill="{BLUE}"/>'))

def path(d, w, c, alpha=None):
    a = f'\n        android:strokeAlpha="{alpha}"' if alpha else ''
    return f'''    <path
        android:pathData="{d}"
        android:strokeWidth="{f(w)}"
        android:strokeColor="{c}"{a}
        android:strokeLineCap="round"
        android:strokeLineJoin="round" />
'''
def vector(comment, body):
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- {comment} Made by art/gen_icon.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{body}</vector>
'''
res = os.path.join(REPO, 'app/src/main/res')
open(os.path.join(res, 'drawable/ic_launcher_foreground.xml'), 'w').write(vector(
    'Launcher icon, foreground: a ξ over an M. The gap is drawn in the background colour.',
    path(M_D, wm, WHITE) + path(XI_D, wg, '@color/ic_launcher_background') + path(XI_D, wx, CORAL)))
open(os.path.join(res, 'drawable/ic_launcher_monochrome.xml'), 'w').write(vector(
    'Launcher icon in one colour, for themed icons (Android 13+): the M half transparent.',
    path(M_D, wm, '#FF000000', '0.45') + path(XI_D, wx, '#FF000000')))

# App bar logo: the same shapes, cut to their own box. The gap is drawn in the
# app bar's colour (another colour in dark mode).
LOGO_HEIGHT = 30  # dp
tp = [tuple(float(v) for v in T(*p).split(',')) for p in pts]
pad = wm / 2
lx0, lx1 = min(p[0] for p in tp) - pad, max(p[0] for p in tp) + pad
ly0, ly1 = min(p[1] for p in tp) - pad, max(p[1] for p in tp) + pad
lw, lh = lx1 - lx0, ly1 - ly0
logo = vector('App bar logo: a ξ over an M, the gap drawn in the app bar colour.',
              '    <group\n        android:translateX="%s"\n        android:translateY="%s">\n' % (f(-lx0), f(-ly0))
              + ''.join('    ' + line + '\n' for line in
                        (path(M_D, wm, WHITE) + path(XI_D, wg, '@color/toolbar') + path(XI_D, wx, CORAL)).splitlines())
              + '    </group>\n')
logo = logo.replace('android:width="108dp"', 'android:width="%sdp"' % f(LOGO_HEIGHT * lw / lh)) \
           .replace('android:height="108dp"', 'android:height="%ddp"' % LOGO_HEIGHT) \
           .replace('android:viewportWidth="108"', 'android:viewportWidth="%s"' % f(lw)) \
           .replace('android:viewportHeight="108"', 'android:viewportHeight="%s"' % f(lh))
open(os.path.join(res, 'drawable/ic_logo.xml'), 'w').write(logo)
