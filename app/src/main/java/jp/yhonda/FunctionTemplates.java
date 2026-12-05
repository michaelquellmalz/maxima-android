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
    static String template(String[] sigs) {
        if (sigs.length == 0) return null;
        List<String> best = null, cut = null;
        for (int i = 0; i < sigs.length; i++) {
            List<String> args = arguments(sigs[i]);
            int simple = 0;
            while (simple < args.size() && !args.get(simple).contains("…")
                    && !args.get(simple).contains("...") && !args.get(simple).contains("[")) {
                simple++;
            }
            boolean whole = simple == args.size();
            args = new ArrayList<>(args.subList(0, simple));
            if (args.size() > 1 && args.get(args.size() - 1).equals("options")) {
                args.remove(args.size() - 1);
            }
            if (args.isEmpty()) continue;
            if (!whole) {
                if (cut == null) cut = args;
            } else if (i == 0 && args.size() == 1) {
                best = args;
                break;
            } else if (best == null || (best.size() < 2 ? args.size() > best.size()
                    : args.size() >= 2 && args.size() < best.size())) {
                best = args;
            }
        }
        if (best == null) best = cut;
        if (best == null) return "()";
        return "(" + String.join(", ", best) + ")";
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
        for (String a : list) {
            int start = args.indexOf(a, at - pos) + pos;
            if (start < pos) break;
            int end = start + a.length();
            text.setSpan(new Placeholder(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (first < 0) first = start;
            at = end;
        }
        if (first >= 0) {
            edit.setSelection(first, first + list.get(0).length());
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
