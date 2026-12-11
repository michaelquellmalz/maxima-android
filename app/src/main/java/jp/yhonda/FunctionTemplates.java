/*
    Copyright 2026 Michael Quellmalz

    This file is part of MaximaOnAndroid.

    MaximaOnAndroid is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 2 of the License, or
    (at your option) any later version.

    MaximaOnAndroid is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with MaximaOnAndroid.  If not, see <http://www.gnu.org/licenses/>.
*/

package jp.yhonda;

import android.content.Context;
import android.text.Editable;
import android.text.Selection;
import android.text.SpanWatcher;
import android.text.Spannable;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.util.Log;
import android.widget.EditText;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Function templates (like wxMaxima): choosing "integrate" from the
 * completion suggestions inserts "integrate(expr, x)" with "expr" selected,
 * so typing replaces it; tapping another argument name selects that one.
 * Typing "," at the end of an argument selects the next one (with an
 * argument name selected, it is kept as it is: a default such as -5 is
 * taken that way); so do Tab and, while one is selected, the → key.
 * The argument lists come from the manual (signatures.txt, made by
 * engine/manual-signatures.pl).
 */
final class FunctionTemplates {
    private static final String FILE = "maxima-doc/signatures.txt";
    private static Map<String, String[]> signatures;

    private FunctionTemplates() {
    }

    /** The argument lists of a function from the manual, e.g. "(expr, x)"; empty if none. */
    static synchronized String[] signatures(Context c, String name) {
        if (signatures == null) {
            Map<String, String[]> map = new HashMap<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    c.getAssets().open(FILE), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] f = line.split("\t");
                    if (f.length < 2) continue;
                    String[] s = new String[f.length - 1];
                    System.arraycopy(f, 1, s, 0, s.length);
                    map.put(f[0], s);
                }
            } catch (IOException e) {
                Log.i("MoA", "no function signatures in this build");
            }
            signatures = map;
        }
        String[] s = signatures.get(name);
        return s == null ? new String[0] : s;
    }

    /**
     * The argument list to insert, e.g. "(expr, x)"; "()" for a function
     * whose arguments make no simple template; null if the name is not a
     * function. The manual lists the forms of a function; of the simple
     * ones (no "…" and no list) the shortest with at least two arguments
     * is taken (diff(expr, x), not diff(expr) or diff(expr, x, n)), but a
     * one-argument form listed first is taken as it is (expand(expr)).
     * Without a simple form, the arguments before a "…" or a list are used
     * (plot3d(expr, x_range, y_range)). A trailing "options" is left out.
     */
    static String template(String name, String[] sigs) {
        if (sigs.length == 0) return null;
        List<String> best = null, cut = null;
        int bestN = 0; // positional arguments of best (keyword options do not count)
        boolean bestKeywords = false;
        for (int i = 0; i < sigs.length; i++) {
            List<String> args = arguments(sigs[i]);
            int simple = 0;
            while (simple < args.size() && !args.get(simple).contains("…")
                    && !args.get(simple).contains("...") && !args.get(simple).contains("[")) {
                simple++;
            }
            List<String> keywords = simple == args.size() - 1
                    ? keywordOptions(name, args.get(simple)) : null;
            boolean whole = simple == args.size() || keywords != null;
            args = new ArrayList<>(args.subList(0, simple));
            if (keywords != null) args.addAll(keywords);
            if (args.size() > 1 && args.get(args.size() - 1).equals("options")) {
                args.remove(args.size() - 1);
            }
            if (args.isEmpty()) continue;
            int n = keywords == null ? args.size() : simple;
            if (!whole) {
                if (cut == null) cut = args;
            } else if (i == 0 && args.size() == 1) {
                best = args;
                break;
            } else if (best == null || (!(bestKeywords && keywords != null)
                    && (bestN < 2 ? n > bestN : n >= 2 && n < bestN))) {
                // of several forms with keyword options the first is taken:
                // find_root(expr, x, a, b, …), not find_root(f, a, b, …)
                best = args;
                bestN = n;
                bestKeywords = keywords != null;
            }
        }
        if (best == null) best = cut;
        if (best == null) return "()";
        return "(" + String.join(", ", best) + ")";
    }

    /**
     * Default values of keyword options. The manual writes the options of
     * quad_qag and find_root as a list, "(…, key, [epsrel, epsabs, limit])":
     * they are given as quad_qag(…, epsrel=1e-10). Values from the Maxima
     * source (quadpack.lisp, intpol.lisp).
     */
    private static final Map<String, String> KEYWORD_DEFAULTS = new HashMap<>();
    static {
        KEYWORD_DEFAULTS.put("epsrel", "1e-8");
        KEYWORD_DEFAULTS.put("epsabs", "0.0");
        KEYWORD_DEFAULTS.put("quad_qawf epsabs", "1e-10");
        KEYWORD_DEFAULTS.put("limit", "200");
        KEYWORD_DEFAULTS.put("maxp1", "100");
        KEYWORD_DEFAULTS.put("limlst", "10");
        KEYWORD_DEFAULTS.put("abserr", "0.0");
        KEYWORD_DEFAULTS.put("relerr", "0.0");
    }

    /**
     * "[epsrel, epsabs, limit]" as ["epsrel=1e-8", "epsabs=0.0", "limit=200"]
     * if all names in it are known keyword options; null otherwise (then it
     * is a real list argument, as [init] of solve_rec).
     */
    static List<String> keywordOptions(String name, String arg) {
        if (!arg.startsWith("[") || !arg.endsWith("]")) return null;
        List<String> out = new ArrayList<>();
        for (String k : arguments(arg)) {
            String v = KEYWORD_DEFAULTS.get(name + " " + k);
            if (v == null) v = KEYWORD_DEFAULTS.get(k);
            if (v == null) return null;
            out.add(k + "=" + v);
        }
        return out.isEmpty() ? null : out;
    }

    /** The arguments of "(a, b, c)" (commas inside brackets do not split). */
    static List<String> arguments(String sig) {
        String in = sig.substring(1, sig.length() - 1).trim();
        if (in.isEmpty()) return new ArrayList<>(Collections.emptyList());
        List<String> out = new ArrayList<>();
        int depth = 0, from = 0;
        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);
            if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') depth--;
            else if (c == ',' && depth == 0) {
                out.add(in.substring(from, i).trim());
                from = i + 1;
            }
        }
        out.add(in.substring(from).trim());
        return out;
    }

    /**
     * Inserts the template args (e.g. "(expr, x)") at pos. With names, the
     * argument names become placeholders and the first is selected;
     * without, only "()" is inserted with the cursor between them.
     */
    static void insert(EditText edit, int pos, String args, boolean names) {
        Editable text = edit.getText();
        List<String> list = arguments(args);
        if (!names || list.isEmpty()) {
            text.insert(pos, "()");
            edit.setSelection(list.isEmpty() ? pos + 2 : pos + 1);
            return;
        }
        text.insert(pos, args);
        watch(edit);
        int at = pos + 1, first = -1;
        int firstEnd = -1;
        for (String a : list) {
            int start = args.indexOf(a, at - pos) + pos;
            if (start < pos) break;
            int end = start + a.length();
            // keyword option "epsrel=1e-8": only the value is to be replaced
            int eq = a.indexOf('=');
            if (eq > 0 && a.substring(0, eq).matches("[A-Za-z_][A-Za-z_0-9]*")) start += eq + 1;
            text.setSpan(new Placeholder(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (first < 0) {
                first = start;
                firstEnd = end;
            }
            at = end;
        }
        if (first >= 0) {
            edit.setSelection(first, firstEnd);
        } else {
            edit.setSelection(pos + args.length());
        }
    }

    /**
     * Puts a template such as "plot2d(‹expr›, [‹x›, ‹-5›, ‹5›])" in place of
     * start..end of the input: the parts in ‹ › become placeholders (shaded,
     * selected when tapped), and the first one is selected. Text that was
     * selected in the input (fill, may be empty) takes the place of the
     * "expr" placeholder (or else of the first), as in wxMaxima's dialogs.
     */
    static void insertMarked(EditText edit, int start, int end, String template, String fill) {
        StringBuilder sb = new StringBuilder();
        List<int[]> marks = new ArrayList<>();
        int open = -1;
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            if (c == '‹') {
                open = sb.length();
            } else if (c == '›' && open >= 0) {
                marks.add(new int[]{open, sb.length()});
                open = -1;
            } else {
                sb.append(c);
            }
        }
        if (fill != null && !fill.isEmpty() && !marks.isEmpty()) {
            int target = 0;
            for (int i = 0; i < marks.size(); i++) {
                if (sb.substring(marks.get(i)[0], marks.get(i)[1]).startsWith("expr")) {
                    target = i;
                    break;
                }
            }
            int[] m = marks.remove(target);
            sb.replace(m[0], m[1], fill);
            int shift = fill.length() - (m[1] - m[0]);
            for (int[] o : marks) {
                if (o[0] >= m[1]) {
                    o[0] += shift;
                    o[1] += shift;
                }
            }
        }
        Editable text = edit.getText();
        text.replace(start, end, sb);
        watch(edit);
        for (int[] m : marks) {
            text.setSpan(new Placeholder(), start + m[0], start + m[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (marks.isEmpty()) {
            edit.setSelection(start + sb.length());
        } else {
            edit.setSelection(start + marks.get(0)[0], start + marks.get(0)[1]);
        }
    }

    /** start..end of the placeholder that begins at i, or null. */
    private static int[] placeholderAt(Spanned t, int i) {
        for (Placeholder p : t.getSpans(i, i, Placeholder.class)) {
            if (t.getSpanStart(p) == i && t.getSpanEnd(p) > i) return new int[]{i, t.getSpanEnd(p)};
        }
        return null;
    }

    /** Whether start..end is exactly a placeholder. */
    static boolean isPlaceholder(CharSequence s, int start, int end) {
        if (!(s instanceof Spanned) || end <= start) return false;
        int[] p = placeholderAt((Spanned) s, start);
        return p != null && p[1] == end;
    }

    /**
     * The placeholder of the next argument if the text from i on is the
     * comma that separates it, e.g. ", ‹x›" or ", [‹x›" (spaces and opening
     * brackets between); null otherwise.
     */
    static int[] placeholderAfterComma(CharSequence s, int i) {
        if (!(s instanceof Spanned)) return null;
        int n = s.length();
        while (i < n && s.charAt(i) == ' ') i++;
        if (i >= n || s.charAt(i) != ',') return null;
        i++;
        while (i < n && (s.charAt(i) == ' ' || "([{".indexOf(s.charAt(i)) >= 0)) i++;
        return placeholderAt((Spanned) s, i);
    }

    /**
     * Selects the next (or previous) placeholder after (before) the
     * selection; false if there is none.
     */
    static boolean selectPlaceholder(EditText edit, boolean next) {
        Editable t = edit.getText();
        int s = Math.min(edit.getSelectionStart(), edit.getSelectionEnd());
        int e = Math.max(edit.getSelectionStart(), edit.getSelectionEnd());
        int best = -1, bestEnd = -1;
        for (Placeholder p : t.getSpans(0, t.length(), Placeholder.class)) {
            int ps = t.getSpanStart(p), pe = t.getSpanEnd(p);
            if (pe <= ps) continue;
            if (next ? ps >= e && (best < 0 || ps < best) && !(ps == s && pe == e)
                    : pe <= s && ps < s && ps > best) {
                best = ps;
                bestEnd = pe;
            }
        }
        if (best < 0) return false;
        edit.setSelection(best, bestEnd);
        return true;
    }

    /** Takes the placeholder off start..end (its name was typed over). */
    static void removePlaceholder(Spannable t, int start, int end) {
        for (Placeholder p : t.getSpans(start, end, Placeholder.class)) {
            if (t.getSpanStart(p) == start && t.getSpanEnd(p) == end) t.removeSpan(p);
        }
    }

    /** Whether the input has a placeholder left. */
    static boolean hasPlaceholders(EditText edit) {
        Editable t = edit.getText();
        return t.getSpans(0, t.length(), Placeholder.class).length > 0;
    }

    /** Whether the selection is exactly a placeholder. */
    static boolean placeholderSelected(EditText edit) {
        int s = edit.getSelectionStart(), e = edit.getSelectionEnd();
        return isPlaceholder(edit.getText(), Math.min(s, e), Math.max(s, e));
    }

    /** An argument name not yet replaced; shaded. */
    static final class Placeholder extends BackgroundColorSpan {
        Placeholder() {
            super(0x40808080);
        }
    }

    /** Selects a whole placeholder when the cursor is put into it. */
    private static void watch(EditText edit) {
        Editable text = edit.getText();
        if (text.getSpans(0, text.length(), Selector.class).length > 0) return;
        text.setSpan(new Selector(edit), 0, text.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
    }

    private static final class Selector implements SpanWatcher {
        private final EditText edit;

        Selector(EditText edit) {
            this.edit = edit;
        }

        @Override
        public void onSpanChanged(Spannable text, Object what, int ostart, int oend,
                                  int nstart, int nend) {
            if (what != Selection.SELECTION_END) return;
            edit.post(() -> {
                Editable t = edit.getText();
                if (t != text) return;
                int s = Selection.getSelectionStart(t), e = Selection.getSelectionEnd(t);
                if (s != e || s < 0) return;
                for (Placeholder p : t.getSpans(s, s, Placeholder.class)) {
                    int ps = t.getSpanStart(p), pe = t.getSpanEnd(p);
                    if (ps <= s && s < pe) {
                        edit.setSelection(ps, pe);
                        return;
                    }
                }
            });
        }

        @Override
        public void onSpanAdded(Spannable text, Object what, int start, int end) {
        }

        @Override
        public void onSpanRemoved(Spannable text, Object what, int start, int end) {
        }
    }
}
