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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Ready-made commands, inspired by wxMaxima's menus and dialogs: the
 * templates of the app bar's Σ button (the parts in ‹ › are placeholders,
 * see FunctionTemplates.insertMarked), and the simplifications and plots
 * offered when a result is tapped.
 */
final class MathTemplates {
    private MathTemplates() {
    }

    static final class Entry {
        final int title;
        final String template;

        Entry(int title, String template) {
            this.title = title;
            this.template = template;
        }

        /** The Maxima function the template calls, shown next to its title. */
        String hint() {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("^([a-z_0-9]+)\\(").matcher(template);
            return m.find() ? m.group(1) : null;
        }
    }

    static final class Section {
        final int title;
        final Entry[] entries;

        Section(int title, Entry... entries) {
            this.title = title;
            this.entries = entries;
        }
    }

    /** Plots use x (and y) from -5 to 5 unless changed, as wxMaxima's dialogs do. */
    static final Section[] TEMPLATES = {
            new Section(R.string.tpl_section_plot,
                    new Entry(R.string.tpl_plot2d, "plot2d(‹expr›, [‹x›, ‹-5›, ‹5›])"),
                    new Entry(R.string.tpl_plot2d_several,
                            "plot2d([‹expr1›, ‹expr2›], [‹x›, ‹-5›, ‹5›])"),
                    new Entry(R.string.tpl_parametric,
                            "plot2d([parametric, ‹cos(t)›, ‹sin(t)›, [‹t›, ‹0›, ‹2*%pi›]], same_xy)"),
                    new Entry(R.string.tpl_points,
                            "plot2d([discrete, [‹1, 2, 3, 4›], [‹1, 4, 9, 16›]], [style, points])"),
                    new Entry(R.string.tpl_plot3d,
                            "plot3d(‹expr›, [‹x›, ‹-5›, ‹5›], [‹y›, ‹-5›, ‹5›])"),
                    new Entry(R.string.tpl_contour,
                            "plot2d([contour, ‹expr›], [‹x›, ‹-5›, ‹5›], [‹y›, ‹-5›, ‹5›], same_xy)"),
                    // y fixed, so that the axes stay the same from frame to frame
                    new Entry(R.string.tpl_animation,
                            "with_slider(‹a›, makelist(‹k/4›, ‹k›, ‹1›, ‹12›), ‹sin(a*x)›, "
                                    + "[‹x›, ‹-5›, ‹5›], [‹y›, ‹-1.5›, ‹1.5›])")),
            new Section(R.string.tpl_section_calculus,
                    new Entry(R.string.tpl_diff, "diff(‹expr›, ‹x›)"),
                    new Entry(R.string.tpl_integrate, "integrate(‹expr›, ‹x›)"),
                    new Entry(R.string.tpl_integrate_definite, "integrate(‹expr›, ‹x›, ‹a›, ‹b›)"),
                    new Entry(R.string.tpl_limit, "limit(‹expr›, ‹x›, ‹0›)"),
                    new Entry(R.string.tpl_taylor, "taylor(‹expr›, ‹x›, ‹0›, ‹5›)"),
                    new Entry(R.string.tpl_sum, "sum(‹expr›, ‹k›, ‹1›, ‹n›), simpsum")),
            new Section(R.string.tpl_section_equations,
                    new Entry(R.string.tpl_solve, "solve(‹expr = 0›, ‹x›)"),
                    new Entry(R.string.tpl_solve_system,
                            "solve([‹eq1›, ‹eq2›], [‹x›, ‹y›])"),
                    new Entry(R.string.tpl_find_root, "find_root(‹expr›, ‹x›, ‹a›, ‹b›)"),
                    new Entry(R.string.tpl_ode, "ode2(‹'diff(y, x) = y›, ‹y›, ‹x›)"),
                    new Entry(R.string.tpl_ode_ivp,
                            "ic1(ode2(‹'diff(y, x) = y›, ‹y›, ‹x›), ‹x = 0›, ‹y = 1›)")),
            new Section(R.string.tpl_section_algebra,
                    new Entry(R.string.tpl_define, "‹f›(‹x›) := ‹expr›"),
                    new Entry(R.string.tpl_subst, "subst(‹x› = ‹0›, ‹expr›)"),
                    new Entry(R.string.tpl_matrix, "matrix([‹a›, ‹b›], [‹c›, ‹d›])")),
    };

    /** Offered for a result: {title, Maxima function}. */
    static final Object[][] SIMPLIFY = {
            {R.string.simp_ratsimp, "ratsimp"},
            {R.string.simp_factor, "factor"},
            {R.string.simp_expand, "expand"},
            {R.string.simp_radcan, "radcan"},
            {R.string.simp_trigsimp, "trigsimp"},
            {R.string.simp_trigexpand, "trigexpand"},
            {R.string.simp_trigreduce, "trigreduce"},
            {R.string.simp_logcontract, "logcontract"},
            {R.string.simp_rectform, "rectform"},
            {R.string.simp_float, "float"},
    };

    private static final Set<String> NOT_VARIABLES = new HashSet<>(Arrays.asList(
            "and", "or", "not", "true", "false", "inf", "minf", "infinity", "und", "ind",
            "zeroa", "zerob", "if", "then", "else", "elseif", "do", "for", "while",
            "unless", "thru", "step", "in", "from", "next"));

    /**
     * The variables in a result's one-line form, in order of appearance:
     * names not followed by "(" (functions) or "[" (subscripts), without
     * constants such as %pi, numbers or strings. "sin(x)*y" gives [x, y].
     */
    static List<String> variables(String text) {
        Set<String> vars = new LinkedHashSet<>();
        int n = text.length();
        for (int i = 0; i < n; ) {
            char c = text.charAt(i);
            if (c == '"') {
                for (i++; i < n && text.charAt(i) != '"'; i++) {
                    if (text.charAt(i) == '\\') i++;
                }
                i++;
            } else if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(text.charAt(i + 1)))) {
                // a number such as 1.5e-3 or 2b10
                while (i < n && (Character.isDigit(text.charAt(i)) || text.charAt(i) == '.')) i++;
                if (i + 1 < n && "eEbBdD".indexOf(text.charAt(i)) >= 0
                        && (Character.isDigit(text.charAt(i + 1))
                        || ("+-".indexOf(text.charAt(i + 1)) >= 0 && i + 2 < n
                        && Character.isDigit(text.charAt(i + 2))))) {
                    i += 2;
                    while (i < n && Character.isDigit(text.charAt(i))) i++;
                }
            } else if (Character.isLetter(c) || c == '_' || c == '%') {
                int from = i;
                while (i < n && (Character.isLetterOrDigit(text.charAt(i))
                        || text.charAt(i) == '_' || text.charAt(i) == '%')) i++;
                String name = text.substring(from, i);
                int j = i;
                while (j < n && text.charAt(j) == ' ') j++;
                boolean call = j < n && (text.charAt(j) == '(' || text.charAt(j) == '[');
                boolean quoted = from > 0 && text.charAt(from - 1) == '\'';
                if (!call && !quoted && c != '%' && !NOT_VARIABLES.contains(name)) vars.add(name);
            } else {
                i++;
            }
        }
        return new ArrayList<>(vars);
    }

    /**
     * Where the right-hand side of an equation "a = b" starts (outside
     * brackets and strings), or -1 if the text is not an equation.
     */
    static int equationRight(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                for (i++; i < text.length() && text.charAt(i) != '"'; i++) {
                    if (text.charAt(i) == '\\') i++;
                }
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (c == '=' && depth == 0 && i > 0 && "<>:".indexOf(text.charAt(i - 1)) < 0) {
                return i + 1;
            }
        }
        return -1;
    }
}
