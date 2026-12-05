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

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;

import androidx.activity.ComponentActivity;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Locations of the bundled engine and helpers that depend on the Android
 * version. The engine executables are shipped as lib*.so files so that
 * Android installs them in nativeLibraryDir, the only directory from which
 * apps targeting Android 10+ may execute files.
 */
public final class Platform {
    public static final String MAXIMA_EXE = "libmaxima.so";
    public static final String GNUPLOT_EXE = "libgnuplot.so";
    public static final String STDERR_LOG = "maxima-stderr.log";
    public static final String STARTUP_LOG = "maxima-startup.log";

    private Platform() {
    }

    public static String nativeDir(Context c) {
        return c.getApplicationInfo().nativeLibraryDir;
    }

    public static File maximaExecutable(Context c) {
        return new File(nativeDir(c), MAXIMA_EXE);
    }

    public static File gnuplotExecutable(Context c) {
        return new File(nativeDir(c), GNUPLOT_EXE);
    }

    public static File eclDir(Context c) {
        return new File(c.getFilesDir(), "ecl");
    }

    /**
     * The ABI the engine was built for: the first of the device's ABIs with an
     * ecl-[abi].zip asset. Not simply SUPPORTED_ABIS[0]: x86_64 Chromebooks,
     * tablets and emulators run the arm64 build through ARM translation.
     */
    public static String engineAbi(Context c) {
        try {
            List<String> assets = Arrays.asList(c.getAssets().list(""));
            for (String abi : Build.SUPPORTED_ABIS) {
                if (assets.contains("ecl-" + abi + ".zip")) return abi;
            }
        } catch (IOException ignored) {
        }
        return Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown";
    }

    /** Environment for running Maxima and gnuplot. */
    public static Map<String, String> engineEnvironment(Context c) {
        Map<String, String> env = new HashMap<>();
        String filesDir = c.getFilesDir().getAbsolutePath();
        env.put("LD_LIBRARY_PATH", nativeDir(c));
        env.put("ECLDIR", eclDir(c).getAbsolutePath() + "/");
        env.put("HOME", filesDir);
        env.put("TMPDIR", c.getCacheDir().getAbsolutePath());
        env.put("MAXIMA_TEMPDIR", filesDir);
        env.put("MAXIMA_USERDIR", filesDir + "/maxima-user");
        env.put("LANG", "C.UTF-8");
        // init.lisp makes Maxima run this gnuplot for plot2d/plot3d/draw
        File gnuplot = gnuplotExecutable(c);
        if (gnuplot.exists()) {
            env.put("MOA_GNUPLOT", gnuplot.getAbsolutePath());
        }
        return env;
    }

    /** Settings key of the theme: "system" (default), "light" or "dark". */
    public static final String PREF_THEME = "theme";

    /**
     * Applies the theme setting (light, dark or as the system). Called by
     * every activity before super.onCreate (the app may be restarted at any
     * of them); a change while running is applied by the settings screen.
     */
    public static void applyTheme(Context c) {
        String t = androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                .getString(PREF_THEME, "system");
        int mode = "light".equals(t) ? AppCompatDelegate.MODE_NIGHT_NO
                : "dark".equals(t) ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        if (AppCompatDelegate.getDefaultNightMode() != mode) AppCompatDelegate.setDefaultNightMode(mode);
    }

    /** Whether the activity is shown dark now (by the setting or the system's). */
    public static boolean isDark(Context c) {
        return (c.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Opens a web or mail link from a page (worksheet, manual, About) in
     * another app. Other kinds of links (intent:, content:, file:, tel:, …)
     * are ignored: results and manual pages may contain links that someone
     * else wrote, and they must not start arbitrary activities.
     * Returns false if the link was not opened.
     */
    public static boolean openLink(Context c, android.net.Uri uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http") && !scheme.equals("mailto")) return false;
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                .addCategory(android.content.Intent.CATEGORY_BROWSABLE);
        if (!(c instanceof Activity)) i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
            return true;
        } catch (android.content.ActivityNotFoundException e) {
            return false;
        }
    }

    /**
     * Call before setContentView: the window is drawn edge to edge on every
     * Android version (Android 15+ always does this), with light status bar
     * icons over the app bar.
     */
    public static void edgeToEdge(ComponentActivity activity) {
        EdgeToEdge.enable(activity, SystemBarStyle.dark(Color.TRANSPARENT));
    }

    /**
     * Call after setContentView: makes the layout's Toolbar (layout/toolbar.xml)
     * the app bar and keeps the content clear of the system bars, display
     * cutouts and the keyboard. The app bar's colour extends under the status
     * bar; screens without a Toolbar are padded below the status bar instead.
     */
    public static void setUpScreen(AppCompatActivity activity) {
        setUpScreen(activity, null);
    }

    /** As setUpScreen(activity); onKeyboard is told when the on-screen keyboard opens or closes. */
    public static void setUpScreen(AppCompatActivity activity, Consumer<Boolean> onKeyboard) {
        final Toolbar toolbar = activity.findViewById(R.id.toolbar);
        if (toolbar != null) activity.setSupportActionBar(toolbar);
        // Shown behind the navigation bar and beside a display cutout. Set
        // here because a light/dark switch does not recreate the main screen
        // (MaximaOnAndroidActivity.rebuildForTheme), so the theme's
        // background would stay that of the start.
        activity.getWindow().setBackgroundDrawable(new ColorDrawable(
                ContextCompat.getColor(activity, R.color.sheet_background)));
        View content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            if (toolbar != null) {
                toolbar.setPadding(toolbar.getPaddingLeft(), bars.top,
                        toolbar.getPaddingRight(), toolbar.getPaddingBottom());
                // lower on screens of little height (res/values-h480dp);
                // set here as rotating does not inflate the layout again
                int height = bars.top + activity.getResources().getDimensionPixelSize(R.dimen.appbar_height);
                android.view.ViewGroup.LayoutParams lp = toolbar.getLayoutParams();
                if (lp.height != height) {
                    lp.height = height;
                    toolbar.setLayoutParams(lp);
                }
            }
            // first: it may hide the app bar (MaximaOnAndroidActivity)
            if (onKeyboard != null) onKeyboard.accept(insets.isVisible(WindowInsetsCompat.Type.ime()));
            boolean bar = toolbar != null && toolbar.getVisibility() == View.VISIBLE;
            v.setPadding(bars.left, bar ? 0 : bars.top, bars.right,
                    Math.max(bars.bottom, ime.bottom));
            return insets;
        });
        ViewCompat.requestApplyInsets(content);
    }

    /** Text the user can paste into a bug report. */
    public static String debugInfo(Context c, String extra) {
        StringBuilder sb = new StringBuilder();
        sb.append("App: ").append(BuildConfig.APPLICATION_ID).append(' ')
                .append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE)
                .append("), Maxima ").append(BuildConfig.MAXIMA_VERSION).append('\n');
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(", Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("ABIs: ").append(Arrays.toString(Build.SUPPORTED_ABIS))
                .append(", engine ").append(engineAbi(c)).append('\n');
        sb.append("nativeLibraryDir: ").append(nativeDir(c)).append('\n');
        File[] libs = new File(nativeDir(c)).listFiles();
        if (libs == null) {
            sb.append("  (cannot list)\n");
        } else {
            for (File f : libs) {
                sb.append("  ").append(f.getName()).append(' ').append(f.length())
                        .append(f.canExecute() ? " exec" : " no-exec").append('\n');
            }
        }
        sb.append("filesDir: ");
        String[] files = c.getFilesDir().list();
        sb.append(files == null ? "(empty)" : Arrays.toString(files)).append('\n');
        if (extra != null && !extra.isEmpty()) {
            sb.append("Note: ").append(extra).append('\n');
        }
        sb.append("--- ").append(STARTUP_LOG).append(" ---\n");
        sb.append(tail(new File(c.getFilesDir(), STARTUP_LOG), 3000));
        sb.append("--- ").append(STDERR_LOG).append(" (end) ---\n");
        sb.append(tail(new File(c.getFilesDir(), STDERR_LOG), 6000));
        return sb.toString();
    }

    private static String tail(File f, int maxBytes) {
        if (!f.exists()) return "(no log)\n";
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long len = raf.length();
            long start = Math.max(0, len - maxBytes);
            byte[] buf = new byte[(int) (len - start)];
            raf.seek(start);
            raf.readFully(buf);
            return new String(buf, "UTF-8");
        } catch (Exception e) {
            return "(cannot read log: " + e + ")\n";
        }
    }
}
