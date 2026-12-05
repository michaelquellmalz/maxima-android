#!/usr/bin/env bash
#
# Tests the app's init.lisp: runs Maxima for the build machine with it, as
# the app runs Maxima on the phone, feeds it tests/init-test.mac and checks
# the records Maxima sends to the app (see the header of init.lisp).
# gnuplot is replaced by a stand-in that writes an empty SVG file, and the
# question whether to load a package is answered with yes.
#
# Usage: bash tests/init-test.sh [MAXIMA_BUILD_DIR [ECL_PREFIX]]
#   MAXIMA_BUILD_DIR: a Maxima source tree built with ECL (has
#                     src/binary-ecl/maxima), default engine-build/host-maxima
#   ECL_PREFIX:       where that ECL is installed, default engine-build/host-prefix
# Both are made by: HOST_ONLY=1 bash engine/build-engine.sh

set -euo pipefail
HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ROOT=$HERE/..
MAXIMA_DIR=$(realpath "${1:-engine-build/host-maxima}")
ECL_PREFIX=$(realpath "${2:-engine-build/host-prefix}")
MAXIMA=$MAXIMA_DIR/src/binary-ecl/maxima
[ -x "$MAXIMA" ] || { echo "No Maxima at $MAXIMA" >&2; exit 2; }
ECLDIR=$(ls -d "$ECL_PREFIX"/lib/ecl-* | head -n 1)

T=$(mktemp -d)
trap 'kill $ANSWERER 2>/dev/null || true; rm -rf "$T"' EXIT
F=$T/files
mkdir -p "$F/maxima-user"

# gnuplot stand-in: writes an empty SVG to the file the script names
cat > "$T/gnuplot" <<'EOF'
#!/bin/sh
for a; do f=$a; done
f=$(echo "$f" | tr -d '"')
out=$(sed -n "s/^set out[a-z]* ['\"]\(.*\)['\"].*/\1/p" "$f" | tail -n 1)
[ -n "$out" ] && echo '<svg xmlns="http://www.w3.org/2000/svg"/>' > "$out"
exit 0
EOF
chmod +x "$T/gnuplot"

# init.lisp and package-index.txt as the app installs them
{ echo "(setq *maxima-dir* \"$MAXIMA_DIR\")"
  sed -e "s#@FILESDIR@#$F#g" -e 's#/system/bin/sh#/bin/sh#' "$ROOT/app/src/main/assets/init.lisp"
} > "$F/init.lisp"
cp "$ROOT/app/src/main/assets/package-index.txt" "$F/"

# answers "load the package?" with yes, as the app's dialog would
( while :; do
    [ -f "$F/moa-load-answer" ] \
      || { echo y > "$F/moa-load-answer.tmp" && mv "$F/moa-load-answer.tmp" "$F/moa-load-answer"; } 2>/dev/null \
      || true
    sleep 0.2
  done ) &
ANSWERER=$!

cd "$F"
env -i PATH=/usr/bin:/bin LD_LIBRARY_PATH="$ECL_PREFIX/lib" ECLDIR="$ECLDIR/" HOME="$F" \
    TMPDIR="$T" MAXIMA_TEMPDIR="$F" MAXIMA_USERDIR="$F/maxima-user" LANG=C.UTF-8 \
    MOA_GNUPLOT="$T/gnuplot" \
    timeout 900 "$MAXIMA" --init-lisp="$F/init.lisp" < "$HERE/init-test.mac" > "$T/out" 2> "$T/err" \
  || { echo "Maxima ended with exit code $?"; cat "$T/out" "$T/err"; exit 1; }
# control characters shown as ^B, ^_, ... (cat -v), one record per line
cat -v "$T/out" | sed 's/\^C/^C\n/g' > "$T/shown"

failed=0
expect() { # description, text that must appear in the output
  if grep -qF -- "$2" "$T/shown"; then
    echo "ok    $1"
  else
    echo "FAIL  $1: expected $2"
    failed=1
  fi
}
VERSION=$(sed -n 's/^maximaVersion=//p' "$ROOT/gradle.properties" | tr -d '\r')
expect "start-up message"       "Maxima $VERSION, ECL"
expect "dedication"             "Dedicated to the memory of William Schelter."
expect "prompt"                 "(%i1) ^D"
expect "result record"          "^B%o1^_x^2^_x^2^C"
expect "matrix as pmatrix"      "\\begin{pmatrix}1&2\\\\ 3&4\\end{pmatrix}"
expect "subscripts"             "{x}_{a}"
expect "Greek subscript"        "{\\alpha}_{i}"
expect "dot before a digit"     "2\\cdot 3^{"
expect "plot record"            "^F$F/plots/plot-"
expect "plot returns done"      "^_done^C"
expect "animation record"       "^Na^_2.0^_1^_$F/plots/plot-"
expect "load question"          "^Gsimplify_sum^_simplify_sum^C"
expect "package loaded and run" "^_(n^2+n)/2^C"
expect "table_form"             "^B^_\\begin{array}{|c|c|}\\hline 1 & \\text{b} \\\\ \\hline x^2 & 4"
expect "unavailable package"    "the package lapack is not available in Maxima on Android"
expect "describe opens manual"  "^Eintegrate^C"
expect "compile (bytecodes)"    "^_10^C"
expect "wx statistics plot"     "^Gwxhistogram^_descriptive^C"
expect "TeX: negative fraction"  "\\left[ -{{1}\\over{2}} , a\\bmod b , 1.5_B , "
expect "TeX: long number breaks" "1393796574\\allowbreak 9081639463\\allowbreak "
expect "TeX: user infix"         "a \\mathbin{{<}{<}} b"
expect "error message as text"  "expt: undefined: 0 to a negative exponent."

if [ "$failed" -ne 0 ]; then
  echo "--- Maxima's output"; cat "$T/shown"
  echo "--- standard error"; cat "$T/err"
  exit 1
fi
echo "All init.lisp tests passed."
