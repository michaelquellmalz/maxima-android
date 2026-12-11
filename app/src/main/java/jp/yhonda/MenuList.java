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
import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * A list dialog with dividers, section headers and entries that show a
 * hint on the right: the Maxima command ("ratsimp"), or a chevron for an
 * entry that opens another list. (AlertDialog's plain lists have none of these.)
 */
final class MenuList {
    private static final int ITEM = 0, DIVIDER = 1, HEADER = 2;

    private static final class Row {
        final int type;
        final String title, hint;
        final Runnable action;
        final boolean submenu;

        Row(int type, String title, String hint, Runnable action, boolean submenu) {
            this.type = type;
            this.title = title;
            this.hint = hint;
            this.action = action;
            this.submenu = submenu;
        }
    }

    private final List<Row> rows = new ArrayList<>();

    MenuList item(String title, String hint, Runnable action) {
        rows.add(new Row(ITEM, title, hint, action, false));
        return this;
    }

    /** An entry that opens another list. */
    MenuList submenu(String title, Runnable action) {
        rows.add(new Row(ITEM, title, null, action, true));
        return this;
    }

    MenuList divider() {
        rows.add(new Row(DIVIDER, null, null, null, false));
        return this;
    }

    MenuList header(String title) {
        rows.add(new Row(HEADER, title, null, null, false));
        return this;
    }

    AlertDialog show(Context c, CharSequence title, DialogInterface.OnDismissListener onDismiss) {
        LayoutInflater inflater = LayoutInflater.from(c);
        BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return rows.size();
            }

            @Override
            public Object getItem(int i) {
                return rows.get(i);
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public int getViewTypeCount() {
                return 3;
            }

            @Override
            public int getItemViewType(int i) {
                return rows.get(i).type;
            }

            @Override
            public boolean areAllItemsEnabled() {
                return false;
            }

            @Override
            public boolean isEnabled(int i) {
                return rows.get(i).type == ITEM;
            }

            @Override
            public View getView(int i, View v, ViewGroup parent) {
                Row row = rows.get(i);
                if (row.type == DIVIDER) {
                    return v != null ? v : inflater.inflate(R.layout.menu_divider, parent, false);
                }
                if (row.type == HEADER) {
                    if (v == null) v = inflater.inflate(R.layout.menu_header, parent, false);
                    ((TextView) v).setText(row.title);
                    return v;
                }
                if (v == null) v = inflater.inflate(R.layout.menu_row, parent, false);
                ((TextView) v.findViewById(R.id.menuTitle)).setText(row.title);
                TextView hint = v.findViewById(R.id.menuHint);
                hint.setText(row.hint);
                hint.setVisibility(row.hint == null ? View.GONE : View.VISIBLE);
                v.findViewById(R.id.menuChevron).setVisibility(row.submenu ? View.VISIBLE : View.GONE);
                return v;
            }
        };
        // Material's dialogs keep 80dp free above and below, which cuts a long
        // list (the templates) far short of the screen; 16dp lets it use
        // almost the full height. Short lists stay as they are, centred.
        int inset = Math.round(16 * c.getResources().getDisplayMetrics().density);
        AlertDialog.Builder b = new MaterialAlertDialogBuilder(c)
                .setBackgroundInsetTop(inset)
                .setBackgroundInsetBottom(inset)
                .setAdapter(adapter, (d, which) -> {
                    Row row = rows.get(which);
                    if (row.action != null) row.action.run();
                });
        if (title != null) b.setTitle(title);
        if (onDismiss != null) b.setOnDismissListener(onDismiss);
        return b.show();
    }
}
