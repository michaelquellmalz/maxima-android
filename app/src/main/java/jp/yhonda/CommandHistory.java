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

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/** Commands entered so far, kept across app starts (up arrow / down arrow). */
final class CommandHistory implements ExtraKeys.History {
    private static final int MAX = 200;
    private static final String PREFS = "history";
    private static final String KEY = "commands";

    private final SharedPreferences prefs;
    private final List<String> items = new ArrayList<>();
    private int position;      // == items.size() while editing a new command
    private String draft = "";

    CommandHistory(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray a = new JSONArray(prefs.getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) items.add(a.getString(i));
        } catch (JSONException ignored) {
        }
        position = items.size();
    }

    void add(String command) {
        if (command.trim().isEmpty()) return;
        if (items.isEmpty() || !items.get(items.size() - 1).equals(command)) {
            items.add(command);
            while (items.size() > MAX) items.remove(0);
            prefs.edit().putString(KEY, new JSONArray(items).toString()).apply();
        }
        position = items.size();
        draft = "";
    }

    @Override
    public String previous(String current) {
        if (position == 0) return null;
        if (position == items.size()) draft = current;
        position--;
        return items.get(position);
    }

    @Override
    public String next() {
        if (position >= items.size()) return null;
        position++;
        return position == items.size() ? draft : items.get(position);
    }
}
