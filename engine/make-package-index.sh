#!/bin/bash
# Writes app/src/main/assets/package-index.txt: which share package defines
# each function of the manual that plain Maxima does not know. The app uses
# it to offer loading the package when a command calls such a function
# (init.lisp, moa-offer-packages).
#
# Run it again after a Maxima update, with a Maxima of the same version
# built for this computer (any Lisp):
#   bash engine/make-package-index.sh /path/to/maxima-local /path/to/maxima-doc
# maxima-doc is the app's manual (engine/build-manual.sh), whose
# function-index.txt lists the documented names and whose pages name the
# packages (load("...")).
#
# Line format: Lisp symbol name TAB package, e.g. "$SIMPLIFY_SUM	simplify_sum".
set -euo pipefail
MAXIMA=${1:?maxima-local of a Maxima built for this computer}
DOC=${2:?the manual directory (maxima-doc)}
OUT=$(cd "$(dirname "$0")/.." && pwd)/app/src/main/assets/package-index.txt
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT

# Documented names that can be function names. Left out: names of up to
# three characters (but those below) and Greek letters: phi, psi, gd, af,
# ... are as likely to be the user's own undefined functions.
KEEP="cor|cov|fft|lcm|std|var|npv|irr|ggf"
GREEK="alpha|beta|gamma|delta|epsilon|zeta|eta|theta|iota|kappa|lambda|mu|nu|xi|omicron|pi|rho|sigma|tau|upsilon|phi|chi|psi|omega"
cut -f1 "$DOC/function-index.txt" | grep -E '^[%A-Za-z_][%A-Za-z_0-9]*$' \
    | grep -vixE "[%A-Za-z_0-9]{1,3}|$GREEK" | sort -u > "$W/names"
grep -xE "$KEEP" <(cut -f1 "$DOC/function-index.txt") | sort -u >> "$W/names"
# wxMaxima's names for the statistics plots and drawdf, defined by the
# packages but not in Maxima's manual
printf '%s\n' wxhistogram wxscatterplot wxbarsplot wxpiechart wxboxplot \
    wxstarplot wxdrawdf >> "$W/names"

# The packages each manual page loads: page TAB package
for f in "$DOC"/*.html; do
    grep -ohE 'load *\( *(&quot;|")?[A-Za-z_][A-Za-z_0-9-]*(&quot;|")? *\)' "$f" \
        | sed -E 's/load *\( *(&quot;|")?//; s/(&quot;|")? *\)//' | sort -u \
        | sed "s|^|$(basename "$f")\t|" || true
done > "$W/page-packages"
cut -f2 "$W/page-packages" | sort -u \
    | grep -vxE 'lapack|cobyla|fmin_cobyla|bf_fmin_cobyla|fftpack5|foo' > "$W/packages"
PRELOADED="draw stringproc"   # init.lisp loads these

# Writes the names of $W/names that are functions now: Lisp symbol name TAB
# name. The same test as moa-defined-p in init.lisp.
cat > "$W/dump.lisp" <<EOF
(in-package :maxima)
(defun moa-defined-p (s)
  (and (symbolp s)
       (or (fboundp s) (mfboundp s) (get s 'autoload) (get s 'operators)
           (get s 'mfexpr*) (get s 'alias))))
(defun pkgidx-dump (out)
  (with-open-file (in "$W/names")
    (with-open-file (o out :direction :output :if-exists :supersede)
      (loop for line = (read-line in nil) while line do
        ;; the symbol Maxima reads for the name (as its reader does: the
        ;; case of all-lowercase and all-uppercase names is inverted)
        (let ((s (find-symbol (maybe-invert-string-case (concatenate 'string "\$" line))
                              :maxima)))
          (when (and s (moa-defined-p s))
            (format o "~A~C~A~%" (symbol-name s) #\Tab line)))))))
EOF

run() { # run OUTFILE [package]: the defined names, after loading the package
    local load="" q
    for q in $PRELOADED; do load="$load load(\"$q\")\$"; done
    [ -n "${2:-}" ] && load="$load load(\"$2\")\$"
    printf ':lisp (load "%s")\n%s\n:lisp (pkgidx-dump "%s")\nquit();\n' \
        "$W/dump.lisp" "$load" "$1" \
        | timeout 300 "$MAXIMA" --very-quiet > "$W/log" 2>&1 || true
    [ -s "$1" ]
}

run "$W/base" || { echo "Maxima did not run:"; cat "$W/log"; exit 1; }
sort -o "$W/base" "$W/base"
n=0
while read -r p; do
    if run "$W/pkg-$p" "$p"; then
        sort "$W/pkg-$p" | comm -13 "$W/base" - > "$W/new-$p"
        echo "$p: $(wc -l < "$W/new-$p") functions"
        n=$((n + 1))
    else
        echo "$p: could not be loaded"
    fi
done < "$W/packages"

# A function that several packages define (stats loads descriptive, ...)
# goes to the package its manual page loads; else to one of its name;
# else to the one that defines the fewest functions: the most specific.
for f in "$W"/new-*; do
    p=${f#"$W"/new-}
    c=$(wc -l < "$f")
    [ "$c" -gt 0 ] && sed "s/\$/\t$c\t$p/" "$f"
done > "$W/candidates"
awk -F'\t' '
    FILENAME == ARGV[1] { loads[$1 "\t" $2] = 1; next }
    FILENAME == ARGV[2] { split($2, a, "#"); if (!($1 in page)) page[$1] = a[1]; next }
    {   # symbol, name, count, package
        key = (loads[page[$2] "\t" $4] ? 0 : 1) (($4 == $2) ? 0 : 1) sprintf("%06d", $3) $4
        if (!($1 in best) || key < best[$1]) { best[$1] = key; pkg[$1] = $4 }
    }
    END { for (s in pkg) print s "\t" pkg[s] }
' "$W/page-packages" "$DOC/function-index.txt" "$W/candidates" | LC_ALL=C sort > "$OUT"
echo "$n packages, $(wc -l < "$OUT") functions: $OUT"
