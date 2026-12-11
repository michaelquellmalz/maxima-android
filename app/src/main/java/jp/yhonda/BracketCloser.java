/*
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

import android.text.Editable;
import android.text.Selection;
import android.text.TextWatcher;
import android.widget.EditText;

/**
 * Closes brackets and quotes while typing (like wxMaxima): typing "(" also
 * inserts ")" after the cursor; typing ")" just before such a ")" steps
 * over it; deleting a "(" right before its ")" deletes both. Works for
 * ( [ { and ". Only single typed characters count, so pasting, history
 * and completion are left alone.
 * <p>
 * Also (whether or not brackets are closed): typing "," at the end of a
 * function template's argument goes to the next argument, see
 * FunctionTemplates.
 */
final class BracketCloser implements TextWatcher {
    private static final String OPEN = "([{\"";
    private static final String CLOSE = ")]}\"";

    private final EditText edit;
    private boolean enabled = true;
    private boolean changing;     // our own change is being made
    private String before;        // text replaced by the current change

    // what afterTextChanged should do
    private static final int NONE = 0, INSERT_CLOSER = 1, SKIP_CLOSER = 2, DELETE_CLOSER = 3,
            NEXT_ARGUMENT = 4, KEEP_AND_NEXT = 5;
    private int action = NONE;
    private int pos;              // where the action applies
    private char closer;

    BracketCloser(EditText edit) {
        this.edit = edit;
    }

    void setEnabled(boolean on) {
        enabled = on;
    }

    /**
     * Runs a change of the text made by the app (history, templates, a
     * restored input), which must not count as typing: replacing "f" by
     * the history entry "f(" would otherwise add ")".
     */
    void quietly(Runnable change) {
        boolean was = changing;
        changing = true;
        try {
            change.run();
        } finally {
            changing = was;
        }
    }

    private boolean overSelection;   // the change replaces the selected text
    // The change replaces a template's argument name (selected: a hardware
    // keyboard's key listener collapses the selection before it types).
    private boolean overPlaceholder;
    // The text that took the place of an argument name: the name's span is
    // taken off it (it stays on a same-length replacement).
    private int typedStart = -1, typedEnd;

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        before = changing ? null : s.subSequence(start, start + count).toString();
        overSelection = count > 0 && Selection.getSelectionStart(s) == start
                && Selection.getSelectionEnd(s) == start + count;
        overPlaceholder = before != null && FunctionTemplates.isPlaceholder(s, start, start + count);
    }

    @Override
    public void onTextChanged(CharSequence s, int start, int replaced, int count) {
        action = NONE;
        typedStart = -1;
        if (before == null) return;
        if (overPlaceholder) {
            typedStart = start;
            typedEnd = start + count;
        }
        // Keyboards with suggestions replace the word being typed: "sin" by
        // "sin(". So a change is one typed character if the new text is the
        // old text plus one character.
        // Typing over selected text (e.g. a template's argument name)
        // replaces it with one character.
        boolean typedOver = (overSelection || overPlaceholder) && count == 1;
        if (typedOver || (count == replaced + 1
                && s.subSequence(start, start + replaced).toString().equals(before))) {
            int at = typedOver ? start : start + replaced;     // the typed character
            char c = s.charAt(at);
            if (c == ',' && (!typedOver || overPlaceholder)
                    && FunctionTemplates.placeholderAfterComma(s, at + 1) != null) {
                // "sin(x)|, ‹x›": the comma goes to the next argument
                action = typedOver ? KEEP_AND_NEXT : NEXT_ARGUMENT;
                pos = at;
                return;
            }
            if (!enabled) return;
            char next = at + 1 < s.length() ? s.charAt(at + 1) : 0;
            int close = CLOSE.indexOf(c);
            if (close >= 0 && next == c && tooManyClosers(s, close)) {
                action = SKIP_CLOSER;      // typed ")" before ")": step over it
                pos = at + 1;
            } else if (OPEN.indexOf(c) >= 0 && closesHere(s, at, c, next)) {
                action = INSERT_CLOSER;
                pos = at + 1;
                closer = CLOSE.charAt(OPEN.indexOf(c));
            }
        } else if (enabled && replaced == count + 1 && before.startsWith(
                s.subSequence(start, start + count).toString())) {
            // one character deleted (backspace)
            char deleted = before.charAt(count);
            int at = start + count;
            int open = OPEN.indexOf(deleted);
            if (open >= 0 && at < s.length() && s.charAt(at) == CLOSE.charAt(open)) {
                action = DELETE_CLOSER;    // "(|)" -> "|"
                pos = at;
            }
        }
    }

    /**
     * Whether the text (with the just typed closer number kind) has more
     * closers than openers of that kind, so the typed one is not needed:
     * "f(x)|)" yes, but "f(g(x)|)" no.
     */
    private static boolean tooManyClosers(CharSequence s, int kind) {
        char open = OPEN.charAt(kind), close = CLOSE.charAt(kind);
        int n = 0, quotes = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') i++;
            else if (c == '"') quotes++;
            else if (open == '"') continue;
            else if (c == open) n++;
            else if (c == close) n--;
        }
        return open == '"' ? quotes % 2 == 1 : n < 0;
    }

    /** Whether to add the closing character after the opening c at index at. */
    private static boolean closesHere(CharSequence s, int at, char c, char next) {
        // only before the end, a space or a closing/separating character
        if (next != 0 && !Character.isWhitespace(next) && ")]},;$".indexOf(next) < 0) return false;
        if (c == '"') {
            // not after a letter or digit, and not when a string is open
            char prev = at > 0 ? s.charAt(at - 1) : 0;
            if (Character.isLetterOrDigit(prev) || prev == '\\') return false;
            int quotes = 0;
            for (int i = 0; i < at; i++) {
                if (s.charAt(i) == '\\') i++;
                else if (s.charAt(i) == '"') quotes++;
            }
            return quotes % 2 == 0;
        }
        return true;
    }

    @Override
    public void afterTextChanged(Editable s) {
        if (typedStart >= 0 && !changing) {
            FunctionTemplates.removePlaceholder(s, typedStart, typedEnd);
            typedStart = -1;
        }
        if (action == NONE || changing) return;
        int a = action;
        action = NONE;
        changing = true;
        try {
            if (a == INSERT_CLOSER) {
                s.insert(pos, String.valueOf(closer));
                Selection.setSelection(s, pos);
            } else if (a == SKIP_CLOSER) {
                s.delete(pos, pos + 1);
                Selection.setSelection(s, pos);
            } else if (a == DELETE_CLOSER && pos < s.length()) {
                s.delete(pos, pos + 1);
                Selection.setSelection(s, pos);
            } else if (a == NEXT_ARGUMENT || a == KEEP_AND_NEXT) {
                // the typed comma is taken out (or, typed over an argument
                // name, the name is put back), and the next one selected
                String back = a == KEEP_AND_NEXT ? before : "";
                s.replace(pos, pos + 1, back);
                int[] p = FunctionTemplates.placeholderAfterComma(s, pos + back.length());
                if (p != null) Selection.setSelection(s, p[0], p[1]);
                else Selection.setSelection(s, pos + back.length());
            }
        } finally {
            changing = false;
        }
    }
}
