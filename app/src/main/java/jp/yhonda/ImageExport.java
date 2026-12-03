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
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Copy, share and save PNG images (formulas and plots) and text. */
final class ImageExport {
    private ImageExport() {
    }

    /** Decodes "data:image/png;base64,...". Returns null if malformed. */
    static byte[] decodeDataUrl(String dataUrl) {
        if (dataUrl == null) return null;
        int comma = dataUrl.indexOf(',');
        if (!dataUrl.startsWith("data:image/png;base64") || comma < 0) return null;
        try {
            return Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String fileName(String prefix) {
        return prefix + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(new Date()) + ".png";
    }

    /** Writes the image to the cache (shared through the FileProvider). */
    /**
     * Writes the image to the cache for another app: a copied image to
     * images/clip (only the one on the clipboard is kept there), a shared
     * one to images (the latest few are kept).
     */
    static Uri toCacheUri(Context c, byte[] png, String name, boolean clip) throws IOException {
        File dir = new File(c.getCacheDir(), clip ? "images/clip" : "images");
        dir.mkdirs();
        File[] old = dir.listFiles(File::isFile);
        if (old != null) {
            java.util.Arrays.sort(old, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (int i = clip ? 0 : 9; i < old.length; i++) old[i].delete();
        }
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(png);
        }
        return FileProvider.getUriForFile(c, c.getPackageName() + ".fileprovider", f);
    }

    static void copyImage(Context c, byte[] png, String name) {
        try {
            Uri uri = toCacheUri(c, png, name, true);
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newUri(c.getContentResolver(), name, uri));
            confirmCopy(c);
        } catch (IOException | IllegalArgumentException e) {
            Log.w("MoA", "copy image failed", e);
            Toast.makeText(c, R.string.toast_image_failed, Toast.LENGTH_LONG).show();
        }
    }

    static void shareImage(Activity a, byte[] png, String name) {
        try {
            Uri uri = toCacheUri(a, png, name, false);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("image/png");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newRawUri(name, uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(send, a.getString(R.string.share_image)));
        } catch (IOException | IllegalArgumentException | android.content.ActivityNotFoundException e) {
            Log.w("MoA", "share image failed", e);
            Toast.makeText(a, R.string.toast_image_failed, Toast.LENGTH_LONG).show();
        }
    }

    /** Writes the image to a document the user picked (ACTION_CREATE_DOCUMENT). */
    static void writeTo(Context c, Uri target, byte[] png) {
        if (png == null || png.length == 0) {
            // e.g. Android ended the app while the file picker was open
            deleteDocument(c, target);
            Toast.makeText(c, R.string.toast_image_failed, Toast.LENGTH_LONG).show();
            return;
        }
        try (OutputStream out = c.getContentResolver().openOutputStream(target)) {
            if (out == null) throw new IOException("no stream");
            out.write(png);
            Toast.makeText(c, R.string.toast_image_saved, Toast.LENGTH_SHORT).show();
        } catch (IOException | SecurityException e) {
            Log.w("MoA", "save image failed", e);
            Toast.makeText(c, R.string.toast_image_failed, Toast.LENGTH_LONG).show();
        }
    }

    /** Removes a document created for a file that cannot be written. */
    static void deleteDocument(Context c, Uri doc) {
        try {
            android.provider.DocumentsContract.deleteDocument(c.getContentResolver(), doc);
        } catch (Exception e) {
            Log.w("MoA", "could not remove " + doc, e);
        }
    }

    static void copyText(Context c, String label, String text) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, text));
        confirmCopy(c);
    }

    private static void confirmCopy(Context c) {
        // Android 13+ shows its own confirmation.
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(c, R.string.toast_copied, Toast.LENGTH_SHORT).show();
        }
    }
}
