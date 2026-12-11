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
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a 3D plot in the plot viewer: gnuplot draws it again from another
 * view. init.lisp keeps the script of a 3D plot next to it (plot.svg.gnuplot);
 * one gnuplot process runs it while the plot is shown, and then for each
 * view asked for "set view" and "refresh" (which uses the data already
 * read) write a new SVG file. Views asked for while one is drawn are
 * skipped but the last. On a screen taller than the plot, the views are
 * drawn as tall as the screen, so that a zoomed plot can fill it.
 */
final class PlotTurner {
    private static final String TAG = "MoA";
    /** Scripts larger than this are not run again. */
    private static final long MAX_SCRIPT = 16L * 1024 * 1024;

    interface Listener {
        /** gnuplot has run the script: the plot's own view (UI thread). */
        void onReady(double rotX, double rotZ, double scale);

        /** Drawing number n, at this scale, is in svg (UI thread). */
        void onFrame(int n, File svg, double scale);

        /** The plot cannot be turned (UI thread). */
        void onFailed();
    }

    /** The kept script of a plot, if it is a 3D plot that can be turned. */
    static File scriptOf(File svg) {
        File f = new File(svg.getPath() + ".gnuplot");
        return f.isFile() && f.length() > 0 && f.length() <= MAX_SCRIPT ? f : null;
    }

    private final Context context;
    private final File script;
    private final File dir;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private double[] wanted;   // rotX, rotZ, scale, height/width; null: nothing new
    private boolean stopped;
    private Process process;
    private double zScale = 1;
    /** The script's "set term svg ..." line, its size and the height/width drawn. */
    private String termLine;
    private int termWidth = 600, termHeight = 480;
    private double aspect;
    /** The plot's own height/width, once the script is read; 0 before. */
    private volatile double plotAspect;
    /** The script's "set size" and "set origin" (screen fractions). */
    private double sizeX = 1, sizeY = 1, originX = 0, originY = 0;
    private static final Pattern TERM = Pattern.compile("(?m)^[ \\t]*set\\s+term(inal)?\\s+svg\\b.*$");
    private static final Pattern SIZE = Pattern.compile("\\bsize\\s+(\\d+)\\s*,\\s*(\\d+)");
    private static final String NUMBER = "([-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?)";
    private static final Pattern PLACE = Pattern.compile("(?m)^[ \\t]*set\\s+(size|origin)\\s+"
            + NUMBER + "\\s*,\\s*" + NUMBER + "\\s*$");

    PlotTurner(Context c, File script, Listener listener) {
        this.context = c.getApplicationContext();
        this.script = script;
        this.dir = new File(c.getCacheDir(), "plotview");
        this.listener = listener;
    }

    void start() {
        new Thread(this::run, "plot-turner").start();
    }

    /**
     * Draws the plot with this view (degrees; scale 1 is the plot's size)
     * for a screen of this height/width.
     */
    void view(double rotX, double rotZ, double scale, double screenAspect) {
        synchronized (lock) {
            wanted = new double[]{rotX, rotZ, scale, screenAspect};
            lock.notifyAll();
        }
    }

    void stop() {
        Process p;
        synchronized (lock) {
            stopped = true;
            lock.notifyAll();
            p = process;
        }
        if (p != null) p.destroy();
    }

    /**
     * The plot's own height/width (0 if not known yet). A drawing made
     * taller for the screen has the plot in a band of this shape across
     * its middle, which is what copy, share and save take.
     */
    double plotAspect() {
        return plotAspect;
    }

    /** The file of drawing number n (the page asks for it by number). */
    File frame(int n) {
        return new File(dir, "view-" + n + ".svg");
    }

    private void run() {
        Process p = null;
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no " + dir);
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) f.delete();
            // the script writes the plot to maxout.svg, which Maxima watches
            String text = read(script).replace(
                    new File(context.getFilesDir(), "maxout.svg").getAbsolutePath(),
                    frame(0).getAbsolutePath());
            File copy = new File(dir, "plot.gnuplot");
            write(copy, text);
            Matcher m = TERM.matcher(text);
            while (m.find()) termLine = m.group().trim();
            if (termLine != null) {
                Matcher size = SIZE.matcher(termLine);
                if (size.find()) {
                    termWidth = Integer.parseInt(size.group(1));
                    termHeight = Integer.parseInt(size.group(2));
                }
            }
            aspect = (double) termHeight / termWidth;
            plotAspect = aspect;
            Matcher place = PLACE.matcher(text);
            while (place.find()) {
                double a = Double.parseDouble(place.group(2)), b = Double.parseDouble(place.group(3));
                if (place.group(1).equals("size")) {
                    sizeX = a;
                    sizeY = b;
                } else {
                    originX = a;
                    originY = b;
                }
            }

            ProcessBuilder pb = new ProcessBuilder(Platform.gnuplotExecutable(context).getAbsolutePath());
            pb.environment().putAll(Platform.engineEnvironment(context));
            pb.directory(context.getFilesDir());
            pb.redirectErrorStream(true);
            synchronized (lock) {
                if (stopped) return;
                p = pb.start();
                process = p;
            }
            Writer in = new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8);
            BufferedReader out = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            send(in, "load " + quote(copy.getAbsolutePath()) + "\n"
                    + "print sprintf(\"MOA-VIEW %g %g %g %g\","
                    + " exists(\"GPVAL_VIEW_ROT_X\") ? GPVAL_VIEW_ROT_X : 60,"
                    + " exists(\"GPVAL_VIEW_ROT_Z\") ? GPVAL_VIEW_ROT_Z : 30,"
                    + " exists(\"GPVAL_VIEW_SCALE\") ? GPVAL_VIEW_SCALE : 1,"
                    + " exists(\"GPVAL_VIEW_ZSCALE\") ? GPVAL_VIEW_ZSCALE : 1)\n");
            String[] v = waitFor(out, "MOA-VIEW");
            if (v == null || v.length < 5) throw new IOException("gnuplot did not run the script");
            double rotX = Double.parseDouble(v[1]), rotZ = Double.parseDouble(v[2]);
            double scale = Double.parseDouble(v[3]);
            zScale = Double.parseDouble(v[4]);
            ui.post(() -> listener.onReady(rotX, rotZ, scale));

            for (int n = 1; ; n++) {
                double[] w;
                synchronized (lock) {
                    while (!stopped && wanted == null) lock.wait();
                    if (stopped) return;
                    w = wanted;
                    wanted = null;
                }
                File f = frame(n);
                send(in, terminal(w[3]) + String.format(Locale.ROOT,
                        "set view %.3f, %.3f, %.4f, %.4f\nset output %s\nrefresh\nunset output\n"
                                + "print \"MOA-DONE %d\"\n",
                        w[0], w[1], w[2], zScale, quote(f.getAbsolutePath()), n));
                if (waitFor(out, "MOA-DONE") == null || f.length() == 0) {
                    throw new IOException("gnuplot did not draw the view");
                }
                final int done = n;
                ui.post(() -> listener.onFrame(done, f, w[2]));
                // the page may still be loading the one before
                frame(n - 3).delete();
            }
        } catch (IOException | NumberFormatException e) {
            boolean quit;
            synchronized (lock) {
                quit = stopped;
            }
            if (!quit) {
                Log.w(TAG, "plot cannot be turned", e);
                ui.post(listener::onFailed);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (p != null) p.destroy();
        }
    }

    /**
     * The commands that make the drawing as tall as a screen of this
     * height/width (not lower than the plot, at most twice as high as
     * wide), if it is not already; "" otherwise. gnuplot stretches a 3D
     * plot to fill its area, so the plot keeps its own shape in a band
     * across the middle; only what is zoomed beyond it uses the rest
     * (3D plots are cut only at the edge of the drawing).
     */
    private String terminal(double screenAspect) {
        double plot = (double) termHeight / termWidth;
        double want = Math.max(plot, Math.min(2, screenAspect));
        if (termLine == null || Math.abs(want - aspect) < 0.02) return "";
        aspect = want;
        String size = "size " + termWidth + "," + Math.round(termWidth * want);
        Matcher m = SIZE.matcher(termLine);
        double band = plot / want;
        return (m.find() ? m.replaceFirst(size) : termLine + " " + size) + "\n"
                + String.format(Locale.ROOT, "set size %.6f, %.6f\nset origin %.6f, %.6f\n",
                        sizeX, sizeY * band, originX, (1 - band) / 2 + originY * band);
    }

    private static String quote(String path) {
        return "'" + path.replace("'", "''") + "'";
    }

    private static void send(Writer in, String commands) throws IOException {
        in.write(commands);
        in.flush();
    }

    /** Reads gnuplot's output up to the line starting with marker: its words; null at the end. */
    private static String[] waitFor(BufferedReader out, String marker) throws IOException {
        String line;
        while ((line = out.readLine()) != null) {
            if (line.startsWith(marker)) return line.trim().split("\\s+");
            if (!line.trim().isEmpty()) Log.d(TAG, "gnuplot: " + line);
        }
        return null;
    }

    private static String read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }

    private static void write(File f, String text) throws IOException {
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
