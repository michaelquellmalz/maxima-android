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

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What the worksheet shows, as the calls of console.js that built it
 * (["moa.input", command], ["moa.result", label, tex, text], ...; plots as
 * ["plot", file name] and ["animation", variable, fps, [values], [file
 * names]], their files staying in plots/). Saved when the app goes to the
 * background, so that the worksheet can be shown again after Android has
 * ended the app; Maxima itself starts afresh then.
 */
final class WorksheetLog {
    private static final String TAG = "MoA";
    private static final String FILE = "worksheet.json";
    /** Older entries are dropped beyond this many characters. */
    private static final long MAX_CHARS = 4_000_000;

    private final ArrayDeque<JSONArray> entries = new ArrayDeque<>();
    private long chars;
    private boolean changed;
    private static final ExecutorService saver = Executors.newSingleThreadExecutor();

    // after a restore: the notice, start-up message and prompt are kept back
    // until the first command, so that starts without one do not pile up
    private List<JSONArray> held;

    /** Keeps what is added from now on back, until {@link #release()}. */
    void hold() {
        held = new ArrayList<>();
    }

    /** Adds what was kept back by {@link #hold()}. */
    void release() {
        List<JSONArray> h = held;
        held = null;
        if (h != null) for (JSONArray e : h) addEntry(e);
    }

    void add(Object... call) {
        JSONArray e = new JSONArray();
        for (Object o : call) e.put(o);
        if (held != null) {
            held.add(e);
        } else {
            addEntry(e);
        }
    }

    private void addEntry(JSONArray e) {
        entries.addLast(e);
        chars += e.toString().length();
        while (chars > MAX_CHARS && entries.size() > 1) {
            chars -= entries.removeFirst().toString().length();
        }
        changed = true;
    }

    void clear() {
        held = null;
        entries.clear();
        chars = 0;
        changed = true;
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    List<JSONArray> entries() {
        return new ArrayList<>(entries);
    }

    /** Names of the plot files the worksheet still shows. */
    Set<String> plotFiles() {
        Set<String> names = new HashSet<>();
        for (JSONArray e : entries) {
            String f = e.optString(0);
            if (f.equals("plot")) {
                names.add(e.optString(1));
            } else if (f.equals("animation")) {
                JSONArray files = e.optJSONArray(4);
                for (int i = 0; files != null && i < files.length(); i++) names.add(files.optString(i));
            }
        }
        return names;
    }

    /** Writes the log in the background (if it changed since the last time). */
    void saveAsync(File dir) {
        if (!changed) return;
        changed = false;
        final String text = toJson();
        saver.execute(() -> {
            File tmp = new File(dir, FILE + ".tmp");
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                Log.w(TAG, "could not save the worksheet", e);
                return;
            }
            if (!tmp.renameTo(new File(dir, FILE))) Log.w(TAG, "could not save the worksheet");
        });
    }

    /** Forgets the saved worksheet (Quit). */
    void deleteSaved(File dir) {
        clear();
        changed = false;
        saver.execute(() -> new File(dir, FILE).delete());
    }

    private String toJson() {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (JSONArray e : entries) {
            if (!first) sb.append(",\n");
            sb.append(e.toString());
            first = false;
        }
        return sb.append("]").toString();
    }

    /** The saved log, or an empty one. */
    static WorksheetLog load(File dir) {
        WorksheetLog log = new WorksheetLog();
        File f = new File(dir, FILE);
        if (!f.exists() || f.length() > 4 * MAX_CHARS) return log;
        try (InputStream in = new FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0, n;
            while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            JSONArray all = new JSONArray(new String(data, 0, off, StandardCharsets.UTF_8));
            for (int i = 0; i < all.length(); i++) {
                JSONArray e = all.optJSONArray(i);
                if (e != null) {
                    log.entries.addLast(e);
                    log.chars += e.toString().length();
                }
            }
        } catch (IOException | JSONException e) {
            Log.w(TAG, "could not read the saved worksheet", e);
            log.entries.clear();
        }
        return log;
    }
}
