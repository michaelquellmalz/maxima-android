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

import android.content.Context;
import android.text.Editable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

/**
 * The row of extra keys above the input field: characters Maxima needs
 * often (hard to reach on phone keyboards), a newline key, and the cursor
 * keys, where up/down walk through the command history.
 */
final class ExtraKeys {

    /** Label and text inserted. "|" in the text marks the cursor position. */
    private static final String[][] SYMBOLS = {
            {"(", "("}, {")", ")"}, {"[", "["}, {"]", "]"},
            {"+", "+"}, {"−", "-"}, {"*", "*"}, {"/", "/"}, {"^", "^"},
            {"=", "="}, {":", ":"}, {";", ";"}, {",", ","},
            {"↵", "\n"},
            {"$", "$"}, {"'", "'"}, {"\"", "\""}, {"%", "%"}, {"_", "_"},
            {"!", "!"}, {"<", "<"}, {">", ">"}, {"#", "#"},
            {"{", "{"}, {"}", "}"}, {":=", ":="},
            {"π", "%pi"}, {"e", "%e"}, {"i", "%i"}, {"∞", "inf"},
            {"√", "sqrt(|)"},
    };

    interface History {
        /** Text for the previous (older) command, or null. */
        String previous(String current);

        /** Text for the next (newer) command, or null. */
        String next();
    }

    private final EditText edit;
    private final History history;

    ExtraKeys(EditText edit, History history) {
        this.edit = edit;
        this.history = history;
    }

    void build(LinearLayout symbolRow, LinearLayout cursorRow) {
        Context c = symbolRow.getContext();
        symbolRow.removeAllViews();
        for (String[] k : SYMBOLS) {
            final String insert = k[1];
            TextView key = makeKey(c, k[0], v -> insert(insert));
            if ("\n".equals(insert)) {
                key.setContentDescription(c.getString(R.string.key_newline));
            }
            symbolRow.addView(key);
        }
        cursorRow.removeAllViews();
        cursorRow.addView(makeKey(c, "←", v -> moveCursor(-1),
                v -> { edit.setSelection(0); return true; }, R.string.key_left));
        cursorRow.addView(makeKey(c, "↑", v -> showHistory(true), null, R.string.key_up));
        cursorRow.addView(makeKey(c, "↓", v -> showHistory(false), null, R.string.key_down));
        cursorRow.addView(makeKey(c, "→", v -> moveCursor(1),
                v -> { edit.setSelection(edit.length()); return true; }, R.string.key_right));
    }

    private TextView makeKey(Context c, String label, View.OnClickListener click) {
        return makeKey(c, label, click, null, 0);
    }

    private TextView makeKey(Context c, String label, View.OnClickListener click,
                             View.OnLongClickListener longClick, int description) {
        TextView key = new TextView(c);
        key.setText(label);
        key.setGravity(Gravity.CENTER);
        key.setTextSize(TypedValue.COMPLEX_UNIT_SP, label.length() > 2 ? 15 : 19);
        key.setTextColor(ContextCompat.getColor(c, R.color.key_text));
        key.setMinWidth(dp(c, 40));
        key.setMinHeight(dp(c, 40));
        key.setPadding(dp(c, 6), 0, dp(c, 6), 0);
        TypedValue tv = new TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        key.setBackgroundResource(tv.resourceId);
        key.setClickable(true);
        // keep the focus (and the soft keyboard) in the input field
        key.setFocusable(false);
        key.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            click.onClick(v);
        });
        if (longClick != null) key.setOnLongClickListener(longClick);
        if (description != 0) key.setContentDescription(c.getString(description));
        key.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(c, 40)));
        return key;
    }

    private static int dp(Context c, int dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }

    private void insert(String text) {
        Editable e = edit.getText();
        int start = Math.max(0, Math.min(edit.getSelectionStart(), edit.getSelectionEnd()));
        int end = Math.max(0, Math.max(edit.getSelectionStart(), edit.getSelectionEnd()));
        int caret = text.indexOf('|');
        String plain = caret >= 0 ? text.replace("|", "") : text;
        e.replace(start, end, plain);
        edit.setSelection(start + (caret >= 0 ? caret : plain.length()));
        edit.requestFocus();
    }

    private void moveCursor(int delta) {
        int pos = edit.getSelectionEnd() + delta;
        edit.setSelection(Math.max(0, Math.min(edit.length(), pos)));
    }

    private void showHistory(boolean older) {
        String s = older ? history.previous(edit.getText().toString()) : history.next();
        if (s != null) {
            edit.setText(s);
            edit.setSelection(s.length());
        }
    }
}
