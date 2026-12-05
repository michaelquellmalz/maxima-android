/*
    Copyright 2012, 2013 Yasuaki Honda (yasuaki.honda@gmail.com)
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

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.util.Log;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Unpacks the Maxima data after the app was installed or updated. Everything
 * goes to the app's internal files directory:
 *   maxima-[version]/   Maxima's share files  (assets/maxima-[version].zip)
 *   ecl/                ECL runtime directory (assets/ecl-[abi].zip)
 *   init.lisp           start-up file         (assets/init.lisp)
 *   package-index.txt   functions of share packages (assets/package-index.txt)
 * The executables themselves are installed by Android in nativeLibraryDir.
 */
public final class MOAInstallerActivity extends AppCompatActivity {
    private static final long MIN_FREE_MB = 150;

    private TextView msg;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate(Bundle savedInstanceState) {
        Platform.applyTheme(this);
        super.onCreate(savedInstanceState);
        Platform.edgeToEdge(this);
        setContentView(R.layout.moainstallerview);
        Platform.setUpScreen(this);
        msg = findViewById(R.id.checkedTextView1);
        // the installation must not be interrupted half way
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
            }
        });
        final String version = getIntent().getStringExtra("version");
        new Thread(() -> {
            boolean ok = install(version);
            main.post(() -> {
                setResult(ok ? RESULT_OK : RESULT_CANCELED);
                finish();
            });
        }, "maxima-install").start();
    }

    private void status(final int text) {
        main.post(() -> msg.setText(text));
    }

    private boolean install(String version) {
        File filesDir = getFilesDir();
        try {
            status(R.string.install_instructions);
            removeOldFiles(filesDir);
            StatFs fs = new StatFs(filesDir.getAbsolutePath());
            if (fs.getAvailableBytes() / (1024 * 1024) < MIN_FREE_MB) {
                status(R.string.storage_insufficient_for_maxima_data);
                Thread.sleep(4000);
                return false;
            }
            status(R.string.install_maxima_data);
            unzipAsset("maxima-" + version + ".zip", filesDir);
            status(R.string.install_maxima_binary);
            unzipAsset("ecl-" + Platform.engineAbi(this) + ".zip", filesDir);
            writeInitLisp(new File(filesDir, "init.lisp"),
                    new File(filesDir, "maxima-" + version));
            try {
                copyAsset("package-index.txt", new File(filesDir, "package-index.txt"));
            } catch (IOException e) {
                // Maxima works without it, only without offering packages
                Log.w("MoA", "no package index", e);
            }
            return true;
        } catch (IOException | InterruptedException | RuntimeException e) {
            Log.e("MoA", "installation failed", e);
            return false;
        }
    }

    /** Removes the data of earlier installs (any Maxima version). */
    private void removeOldFiles(File filesDir) throws IOException {
        File[] files = filesDir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith("maxima-5.") || n.equals("ecl") || n.equals("additions")
                    || n.equals("init.lisp") || n.equals("x86") || n.startsWith("maxima.")) {
                if (!deleteRecursively(f)) throw new IOException("cannot delete " + f);
            }
        }
        // share packages compiled (to bytecodes) by the previous version
        deleteRecursively(new File(filesDir, "maxima-user/binary"));
    }

    private static boolean deleteRecursively(File f) {
        File[] children = f.isDirectory() ? f.listFiles() : null;
        if (children != null) {
            for (File c : children) {
                if (!deleteRecursively(c)) return false;
            }
        }
        return f.delete() || !f.exists();
    }

    private void unzipAsset(String asset, File dir) throws IOException {
        String root = dir.getCanonicalPath() + File.separator;
        byte[] buf = new byte[256 * 1024];
        try (InputStream in = getAssets().open(asset);
             ZipInputStream zin = new ZipInputStream(in)) {
            ZipEntry ze;
            while ((ze = zin.getNextEntry()) != null) {
                File file = new File(dir, ze.getName());
                // refuse entries that would escape the target directory
                if (!file.getCanonicalPath().startsWith(root)) {
                    throw new IOException("bad zip entry " + ze.getName());
                }
                if (ze.isDirectory()) {
                    if (!file.isDirectory() && !file.mkdirs()) {
                        throw new IOException("cannot create " + file);
                    }
                    continue;
                }
                File parent = file.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("cannot create " + parent);
                }
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file), 64 * 1024)) {
                    int n;
                    while ((n = zin.read(buf)) != -1) out.write(buf, 0, n);
                }
            }
        }
    }

    private void copyAsset(String asset, File dest) throws IOException {
        try (InputStream in = getAssets().open(asset);
             OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    /** Copies assets/init.lisp, adding the Maxima directory and the real paths. */
    private void writeInitLisp(File dest, File maximaDir) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = getAssets().open("init.lisp")) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) bytes.write(buf, 0, n);
        }
        String text = bytes.toString("UTF-8")
                .replace("@FILESDIR@", getFilesDir().getAbsolutePath());
        String firstLine = "(setq *maxima-dir* \"" + maximaDir.getAbsolutePath() + "\")\n";
        try (OutputStream out = new FileOutputStream(dest)) {
            out.write(firstLine.getBytes(StandardCharsets.UTF_8));
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
