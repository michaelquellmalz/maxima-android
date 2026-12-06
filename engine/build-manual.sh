#!/usr/bin/env bash
#
# Build the English HTML manual of the bundled Maxima version, so that the
# app's manual matches its Maxima. (The translations are not bundled: each
# one would add about 2 MB to the APK, and they lag behind the English text.)
#
# Needs makeinfo (texinfo >= 6.8), perl and an ECL for the build machine:
# the one build-engine.sh builds, or else any "ecl" on the PATH (the
# manual's build scripts only use it for small helper programs). Downloads
# the Maxima sources (checksum as in build-engine.sh) unless build-engine.sh
# has already done so.
#
# Output (in $OUT, default ./engine-out):
#   assets/maxima-doc/index.html, *.html, manual.css, figures/*.png|gif|jpg
#   assets/maxima-doc/function-index.txt  (function name -> page, for help)
#   assets/maxima-doc/signatures.txt      (argument lists, for templates)
# The pages load MathJax from the app (assets/mathjax, set up by
# assets/manual-mathjax.js) instead of from a CDN, so they work offline.
#
# Usage: ./engine/build-manual.sh

set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
DEFAULT_MAXIMA_VERSION=$(sed -n 's/^maximaVersion=//p' "$HERE/../gradle.properties" | tr -d '\r')
MAXIMA_VERSION=${MAXIMA_VERSION:-${DEFAULT_MAXIMA_VERSION:-5.50.0}}
WORK=${WORK:-$PWD/engine-build}
OUT=${OUT:-$PWD/engine-out}

die() { printf '\nERROR: %s\n' "$*" >&2; exit 1; }

# the checksum is pinned in one place: build-engine.sh
MAXIMA_SHA256=${MAXIMA_SHA256:-$(sed -n 's/^MAXIMA_SHA256=${MAXIMA_SHA256:-\([0-9a-f]*\)}$/\1/p' "$HERE/build-engine.sh")}

[ -x "$WORK/host-prefix/bin/ecl" ] && export PATH=$WORK/host-prefix/bin:$PATH
command -v ecl >/dev/null || die "ecl is required (run build-engine.sh, or install ecl)"
command -v makeinfo >/dev/null || die "makeinfo (texinfo) is required"

MAX_SRC=$WORK/src/maxima-$MAXIMA_VERSION
if [ ! -d "$MAX_SRC" ]; then
  [ -n "$MAXIMA_SHA256" ] || die "Maxima checksum not found in build-engine.sh"
  mkdir -p "$WORK/src"; cd "$WORK/src"
  tarball=maxima-$MAXIMA_VERSION.tar.gz
  if [ ! -f "$tarball" ]; then
    curl -fL --retry 5 --retry-delay 5 -o "$tarball.part" \
      "https://downloads.sourceforge.net/sourceforge/maxima/Maxima-source/$MAXIMA_VERSION-source/$tarball"
    mv "$tarball.part" "$tarball"
  fi
  echo "$MAXIMA_SHA256  $tarball" | sha256sum -c - || die "Checksum mismatch for $tarball"
  tar xf "$tarball"
fi

DOC=$WORK/doc-maxima
rm -rf "$DOC"; cp -a "$MAX_SRC" "$DOC"; cd "$DOC"
git_found=false ./configure --enable-ecl >/dev/null   # (see build-engine.sh)

# The release tarball may contain a stale index.html, which would make
# "make index.html" think the manual is already built.
rm -f doc/info/index.html

DEST=$OUT/assets/maxima-doc
rm -rf "$DEST"; mkdir -p "$DEST"

echo "=== English manual"
make -C doc/info index.html
cp doc/info/*.html "$DEST"/
rm -f "$DEST/maxima_singlepage.html"   # same content as the split pages
[ -f doc/info/manual.css ] && cp doc/info/manual.css "$DEST"/
mkdir -p "$DEST/figures"
# the HTML pages only use the .png/.gif/.jpg figures (not .pdf, .eps, .mac)
find doc/info/figures -maxdepth 1 \( -name '*.png' -o -name '*.gif' -o -name '*.jpg' \)   -exec cp {} "$DEST/figures/" \;

# MathJax from the app instead of the CDN
perl -0pi -e 's{<script[^>]*id="MathJax-script"[^>]*src="https://cdn\.jsdelivr\.net/npm/mathjax[^"]*"[^>]*>\s*</script>}{<script src="../manual-mathjax.js"></script><script id="MathJax-script" async src="../mathjax/tex-svg.js"></script>}g' "$DEST"/*.html
if grep -l 'src="https://cdn\.jsdelivr\.net' "$DEST"/*.html; then
  echo "WARNING: some pages above still load MathJax from the CDN"
fi

# name -> page table for "help" in the app (completion list, describe, ?)
perl "$HERE/manual-index.pl" "$DEST/Function-and-Variable-Index.html" > "$DEST/function-index.txt"
echo "$(wc -l < "$DEST/function-index.txt") entries in function-index.txt"
# argument lists of the functions, for the completion's templates
perl "$HERE/manual-signatures.pl" "$DEST"/*.html > "$DEST/signatures.txt"
N=$(wc -l < "$DEST/signatures.txt")
echo "$N functions in signatures.txt"
# about 1900 with Maxima 5.50; far fewer means the HTML markup has changed
if [ "$N" -lt 1000 ]; then
  echo "::warning::only $N function signatures found: check engine/manual-signatures.pl against this texinfo's HTML"
fi

du -sh "$DEST"
echo "Manual build finished"
