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
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A running Maxima process.
 *
 * Commands are written to Maxima's standard input on a background thread;
 * a reader thread parses its standard output and reports text, results and
 * prompts to a {@link Listener} on the main thread. Nothing here blocks the
 * main thread, so long computations cannot make Android kill the app.
 *
 * Output protocol (set up by init.lisp):
 *   U+0004 ends every prompt;
 *   U+0002 label U+001F tex U+001F text U+0003 is a displayed result;
 *   U+0005 name U+0003 asks for the manual entry of name (describe, ?);
 *   U+0006 path U+0003 announces a new plot (an SVG file).
 */
public final class MaximaSession {
    private static final String TAG = "MoA";
    private static final char PROMPT_END = '\u0004';
    private static final char MATH_START = '\u0002';
    private static final char MATH_END = '\u0003';
    private static final char HELP_START = '\u0005';
    private static final char PLOT_START = '\u0006';
    /** Names init.lisp gives to plots: plot-<pid>-<n>.svg. */
    private static final java.util.regex.Pattern PLOT_NAME =
            java.util.regex.Pattern.compile("plot-\\d+-\\d+\\.svg");
    /** Larger plots are not shown in the worksheet (only on request). */
    static final long MAX_INLINE_PLOT = 4L * 1024 * 1024;
    private static final char FIELD_SEP = '\u001f';

    public interface Listener {
        /** Plain output text (may be part of a line). */
        void onText(String text);

        /** A displayed result. label is "" or e.g. "%o3". */
        void onResult(String label, String tex, String text);

        /** describe(name) or "? name": show the manual entry of name. */
        void onHelp(String name);

        /**
         * A new plot. dataUrl is the SVG as a data: URL, or null if the file
         * is too large to show in the worksheet or could not be read.
         */
        void onPlot(File svg, String dataUrl);

        /** Maxima waits for input; prompt is e.g. "(%i3) ". */
        void onPrompt(String prompt);

        /** The process has ended. */
        void onExit(Integer exitCode);
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private Process process;
    private OutputStream stdin;
    private volatile boolean running;
    private volatile boolean busy;
    private volatile boolean quitRequested;
    private volatile boolean stopped;

    public MaximaSession(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** Starts Maxima. Throws if the executable cannot be started. */
    public void start() throws IOException {
        File filesDir = context.getFilesDir();
        new File(filesDir, "maxima-user").mkdirs();
        new File(filesDir, "maxima.pid").delete();

        List<String> cmd = new ArrayList<>();
        cmd.add(Platform.maximaExecutable(context).getAbsolutePath());
        cmd.add("--init-lisp=" + new File(filesDir, "init.lisp").getAbsolutePath());
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().putAll(Platform.engineEnvironment(context));
        pb.directory(filesDir);
        process = pb.start();
        stdin = process.getOutputStream();
        running = true;
        busy = true; // until the first prompt

        final File stderrLog = new File(filesDir, Platform.STDERR_LOG);
        stderrLog.delete();
        final InputStream err = process.getErrorStream();
        Thread errThread = new Thread(() -> copyToFile(err, stderrLog), "maxima-stderr");
        errThread.setDaemon(true);
        errThread.start();

        final InputStream out = process.getInputStream();
        Thread outThread = new Thread(() -> readLoop(out), "maxima-stdout");
        outThread.setDaemon(true);
        outThread.start();
    }

    public boolean isRunning() {
        return running;
    }

    /** True from sending a command until Maxima shows its next prompt. */
    public boolean isBusy() {
        return busy;
    }

    /** Sends one line of input (a newline is added). */
    public void send(final String input) {
        if (!running) return;
        busy = true;
        if (input.trim().matches("(?s)quit\\s*\\(\\s*\\)\\s*[;$]")) {
            quitRequested = true;
        }
        writer.execute(() -> {
            try {
                stdin.write((input + "\n").getBytes(StandardCharsets.UTF_8));
                stdin.flush();
            } catch (IOException e) {
                Log.w(TAG, "could not write to Maxima", e);
            }
        });
    }

    public boolean quitRequested() {
        return quitRequested;
    }

    /**
     * Interrupts the running computation (like Ctrl-C in a terminal).
     * Returns false if the process id is unknown.
     */
    public boolean interrupt() {
        int pid = readPid();
        if (pid <= 0) return false;
        android.os.Process.sendSignal(pid, 2 /* SIGINT */);
        return true;
    }

    /** Ends the process. */
    public void stop() {
        stopped = true;
        running = false;
        writer.shutdownNow();
        if (process != null) {
            process.destroy();
        }
    }

    private int readPid() {
        File f = new File(context.getFilesDir(), "maxima.pid");
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[32];
            int n = in.read(buf);
            return n > 0 ? Integer.parseInt(new String(buf, 0, n, StandardCharsets.US_ASCII).trim()) : -1;
        } catch (IOException | NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------ reading

    private void readLoop(InputStream in) {
        Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8);
        StringBuilder text = new StringBuilder();
        StringBuilder math = null; // non-null while inside a record
        char kind = MATH_START;    // which record: result, help or plot
        char[] buf = new char[8192];
        try {
            int n;
            while ((n = reader.read(buf)) != -1) {
                for (int i = 0; i < n; i++) {
                    char c = buf[i];
                    if (math != null) {
                        if (c == MATH_END) {
                            if (kind == HELP_START) {
                                emitHelp(math.toString());
                            } else if (kind == PLOT_START) {
                                emitPlot(math.toString());
                            } else {
                                emitResult(math.toString());
                            }
                            math = null;
                        } else {
                            math.append(c);
                        }
                    } else if (c == MATH_START || c == HELP_START || c == PLOT_START) {
                        emitText(text);
                        math = new StringBuilder();
                        kind = c;
                    } else if (c == PROMPT_END) {
                        emitPrompt(text);
                    } else if (c != '\r') {
                        text.append(c);
                    }
                }
                // Show partial output (e.g. from print() during a long
                // computation) as soon as Maxima pauses.
                if (!reader.ready()) {
                    emitText(text);
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "reading Maxima output failed", e);
        }
        emitText(text);
        running = false;
        busy = false;
        Integer code = null;
        try {
            code = process.waitFor();
        } catch (InterruptedException ignored) {
        }
        final Integer exitCode = code;
        post(() -> listener.onExit(exitCode));
    }

    private void emitText(StringBuilder sb) {
        if (sb.length() == 0) return;
        final String s = sb.toString();
        sb.setLength(0);
        post(() -> listener.onText(s));
    }

    private void emitPrompt(StringBuilder sb) {
        // The prompt is the last line of the text before U+0004.
        String all = sb.toString();
        sb.setLength(0);
        int nl = all.lastIndexOf('\n');
        final String before = nl >= 0 ? all.substring(0, nl + 1) : "";
        final String prompt = nl >= 0 ? all.substring(nl + 1) : all;
        busy = false;
        post(() -> {
            if (!before.isEmpty()) listener.onText(before);
            listener.onPrompt(prompt);
        });
    }

    private void emitResult(String record) {
        String[] f = record.split(String.valueOf(FIELD_SEP), -1);
        final String label = f.length > 0 ? f[0].trim() : "";
        final String tex = f.length > 1 ? f[1] : "";
        final String text = f.length > 2 ? f[2] : "";
        post(() -> listener.onResult(label, tex, text));
    }

    private void emitHelp(String name) {
        final String topic = name.trim();
        post(() -> listener.onHelp(topic));
    }

    /** Reads the plot here (not on the main thread) and passes it on. */
    private void emitPlot(String path) {
        final File svg = new File(path.trim());
        // Only plots that init.lisp moved to plots/ are shown: any program
        // run in Maxima can print the marker, and the app must not be made
        // to show, share or later delete another of its files.
        try {
            File dir = new File(context.getFilesDir(), "plots").getCanonicalFile();
            File f = svg.getCanonicalFile();
            if (!dir.equals(f.getParentFile()) || !PLOT_NAME.matcher(f.getName()).matches()) {
                Log.w(TAG, "ignored plot outside plots/: " + path);
                return;
            }
        } catch (IOException e) {
            return;
        }
        String url = null;
        long size = svg.length();
        if (size > 0 && size <= MAX_INLINE_PLOT) {
            try (FileInputStream in = new FileInputStream(svg)) {
                byte[] data = new byte[(int) size];
                int off = 0, n;
                while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
                url = "data:image/svg+xml;base64," + Base64.encodeToString(data, 0, off, Base64.NO_WRAP);
            } catch (IOException e) {
                Log.w(TAG, "could not read plot " + svg, e);
            }
        }
        final String dataUrl = url;
        post(() -> listener.onPlot(svg, dataUrl));
    }

    /** Delivers an event on the main thread unless this session was stopped. */
    private void post(final Runnable event) {
        main.post(() -> {
            if (!stopped) event.run();
        });
    }

    private static void copyToFile(InputStream in, File file) {
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException e) {
            Log.w(TAG, "stderr copy ended", e);
        }
    }
}
