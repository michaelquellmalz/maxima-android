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
import android.content.SharedPreferences;
import android.text.Editable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

/**
 * The extra keys above the input field. The first row has the characters
 * used most, a key that opens the second row, and the cursor keys (up/down
 * walk through the command history); the second row has further characters
 * Maxima needs (hard to reach on phone keyboards) and scrolls sideways.
 * Whether the second row is open is remembered.
 */
final class ExtraKeys {

    /** Label and text inserted. "|" in the text marks the cursor position. */
    private static final String[][] MAIN = {
            {"(", "("}, {")", ")"}, {"+", "+"}, {"−", "-"}, {"*", "*"}, {"/", "/"}, {"=", "="},
    };
    private static final String[][] MORE = {
            {"[", "["}, {"]", "]"}, {"^", "^"}, {":", ":"}, {";", ";"}, {",", ","},
            {"↵", "\n"},
            {"$", "$"}, {"'", "'"}, {"\"", "\""}, {"%", "%"}, {"_", "_"},
            {"!", "!"}, {"<", "<"}, {">", ">"}, {"#", "#"},
            {"{", "{"}, {"}", "}"},
            {"π", "%pi"}, {"e", "%e"}, {"i", "%i"}, {"∞", "inf"},
            {"√", "sqrt(|)"},
    };
    private static final String PREF_MORE = "extra_keys_more";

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

    /**
     * mainRow: keys share its width equally; moreRow: the second row's keys;
     * moreContainer: what is shown or hidden for the second row.
     */
    void build(LinearLayout mainRow, LinearLayout moreRow, final View moreContainer) {
        Context c = mainRow.getContext();
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(c);
        mainRow.removeAllViews();
        for (String[] k : MAIN) {
            final String insert = k[1];
            mainRow.addView(equalWidth(makeKey(c, k[0], v -> insert(insert))));
        }
        final TextView toggle = makeKey(c, "", null, null, 0);
        toggle.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            boolean open = moreContainer.getVisibility() != View.VISIBLE;
            prefs.edit().putBoolean(PREF_MORE, open).apply();
            showMore(toggle, moreContainer, open);
        });
        showMore(toggle, moreContainer, prefs.getBoolean(PREF_MORE, false));
        mainRow.addView(equalWidth(toggle));
        mainRow.addView(equalWidth(makeKey(c, "←", v -> moveCursor(-1),
                v -> { edit.setSelection(0); return true; }, R.string.key_left)));
        mainRow.addView(equalWidth(makeKey(c, "↑", v -> showHistory(true), null, R.string.key_up)));
        mainRow.addView(equalWidth(makeKey(c, "↓", v -> showHistory(false), null, R.string.key_down)));
        mainRow.addView(equalWidth(makeKey(c, "→", v -> moveCursor(1),
                v -> { edit.setSelection(edit.length()); return true; }, R.string.key_right)));

        moreRow.removeAllViews();
        for (String[] k : MORE) {
            final String insert = k[1];
            TextView key = makeKey(c, k[0], v -> insert(insert));
            if ("\n".equals(insert)) {
                key.setContentDescription(c.getString(R.string.key_newline));
            }
            moreRow.addView(key);
        }
    }

    private static void showMore(TextView toggle, View moreContainer, boolean open) {
        moreContainer.setVisibility(open ? View.VISIBLE : View.GONE);
        toggle.setText(open ? "▴" : "▾");
        toggle.setContentDescription(toggle.getContext().getString(
                open ? R.string.key_fewer : R.string.key_more));
    }

    /** Lets a key of the first row take an equal share of its width. */
    private static TextView equalWidth(TextView key) {
        key.setMinWidth(0);
        key.setMinimumWidth(0);
        key.setPadding(0, 0, 0, 0);
        key.setLayoutParams(new LinearLayout.LayoutParams(0, key.getLayoutParams().height, 1f));
        return key;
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
        if (click != null) {
            key.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                click.onClick(v);
            });
        }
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
