#!/usr/bin/env bash
#
# Build the HTML manual of the bundled Maxima version (English and the
# translations Maxima ships) so that the app's manual matches its Maxima.
#
# Needs the host ECL built by build-engine.sh (step 1) and makeinfo
# (texinfo >= 6.8).
#
# Output (in $OUT, default ./engine-out):
#   assets/maxima-doc/<lang>/index.html, maxima_*.html, figures/...
#   (lang = en, de, es, ja, pt, pt_BR, ru)
#
# Usage: ./engine/build-manual.sh   (after ./engine/build-engine.sh)

set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
DEFAULT_MAXIMA_VERSION=$(sed -n 's/^maximaVersion=//p' "$HERE/../gradle.properties" | tr -d '\r')
MAXIMA_VERSION=${MAXIMA_VERSION:-${DEFAULT_MAXIMA_VERSION:-5.50.0}}
WORK=${WORK:-$PWD/engine-build}
OUT=${OUT:-$PWD/engine-out}
LANGS=${LANGS:-"de es ja pt pt_BR ru"}

die() { printf '\nERROR: %s\n' "$*" >&2; exit 1; }

MAX_SRC=$WORK/src/maxima-$MAXIMA_VERSION
[ -d "$MAX_SRC" ] || die "Maxima sources not found in $MAX_SRC (run build-engine.sh first)"
[ -x "$WORK/host-prefix/bin/ecl" ] || die "Host ECL not found (run build-engine.sh first)"
export PATH=$WORK/host-prefix/bin:$PATH
command -v makeinfo >/dev/null || die "makeinfo (texinfo) is required"

DOC=$WORK/doc-maxima
rm -rf "$DOC"; cp -a "$MAX_SRC" "$DOC"; cd "$DOC"
lang_opts=""
for l in $LANGS; do lang_opts="$lang_opts --enable-lang-$l"; done
# shellcheck disable=SC2086
./configure --enable-ecl $lang_opts >/dev/null

# The release tarball contains a stale index.html for some languages, which
# would make "make index.html" think the manual is already built.
rm -f doc/info/index.html doc/info/*/index.html

DEST=$OUT/assets/maxima-doc
rm -rf "$DEST"; mkdir -p "$DEST"

copy_html() { # builddir destdir
  local from=$1 to=$2
  mkdir -p "$to"
  cp "$from"/*.html "$to"/
  rm -f "$to/maxima_singlepage.html"   # same content as the split pages
  [ -f "$from/manual.css" ] && cp "$from/manual.css" "$to"/
  if [ -d "$from/figures" ]; then
    mkdir -p "$to/figures"
    # the manual only uses the .png/.gif/.jpg figures
    find "$from/figures" -maxdepth 1 \( -name '*.png' -o -name '*.gif' -o -name '*.jpg' \) \
      -exec cp {} "$to/figures/" \;
  fi
}

echo "=== English manual"
make -C doc/info index.html
copy_html doc/info "$DEST/en"
for l in $LANGS; do
  echo "=== Manual ($l)"
  if make -C "doc/info/$l" index.html; then
    copy_html "doc/info/$l" "$DEST/$l"
    # translated pages refer to the shared figures and stylesheet one level up
    [ -d "$DEST/$l/figures" ] || cp -a "$DEST/en/figures" "$DEST/$l/" 2>/dev/null || true
  else
    echo "WARNING: could not build the $l manual; skipping it"
  fi
done
du -sh "$DEST"/*
echo "Manual build finished"
