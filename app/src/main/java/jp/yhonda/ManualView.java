/*
    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
 */

package jp.yhonda;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.RequiresApi;
import androidx.preference.PreferenceManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The bundled Maxima manual in a WebView: used full screen by
 * {@link ManualActivity} and, on wide screens, as a pane next to the
 * worksheet in {@link MaximaOnAndroidActivity}.
 */
final class ManualView {
    static final String ONLINE_MANUAL = "https://maxima.sourceforge.io/docs/manual/";
    private static final String DOC_ASSET = "maxima-doc";
    private static final String ASSET_URL = "file:///android_asset/";
    private static final String DOC_URL = ASSET_URL + DOC_ASSET + "/";
    private static final String INDEX_URL = DOC_URL + "index.html";
    private static final String LAST_PAGE = "manLastUrl";
    private static final String TEXT_ZOOM = "manTextZoom";

    /** Receives the input lines of a tapped manual example. */
    interface Listener {
        void onExample(String text);
    }

    private static Map<String, String> functionIndex;

    private final Activity activity;
    private final WebView webview;

    /**
     * URL of the page of the bundled manual read last (or its contents page),
     * or null if this build has no manual.
     */
    static String manualUrl(Context c) {
        if (!assetExists(c, DOC_ASSET + "/index.html")) return null;
        String last = PreferenceManager.getDefaultSharedPreferences(c).getString(LAST_PAGE, null);
        // the page may be gone after an update to a newer manual
        if (last != null && last.startsWith(DOC_URL)
                && assetExists(c, last.substring(ASSET_URL.length()).replaceAll("#.*$", ""))) {
            return last;
        }
        return INDEX_URL;
    }

    /**
     * URL of the manual entry of a function or variable, or null. Without an
     * exact entry (e.g. "?? integ") the shortest name starting with it is used.
     */
    static String helpUrl(Context c, String name) {
        Map<String, String> index = index(c);
        String page = index.get(name);
        if (page == null && !name.isEmpty()) {
            String best = null;
            for (String key : index.keySet()) {
                if (key.startsWith(name) && (best == null || key.length() < best.length())) best = key;
            }
            if (best != null) page = index.get(best);
        }
        return page == null ? null : DOC_URL + page;
    }

    /** True if the manual documents this function or variable. */
    static boolean hasHelp(Context c, String name) {
        return index(c).containsKey(name);
    }

    /** function-index.txt (built with the manual): name TAB page#anchor. */
    private static synchronized Map<String, String> index(Context c) {
        if (functionIndex != null) return functionIndex;
        Map<String, String> map = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                c.getAssets().open(DOC_ASSET + "/function-index.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int tab = line.indexOf('\t');
                if (tab > 0) map.put(line.substring(0, tab), line.substring(tab + 1));
            }
        } catch (IOException e) {
            Log.i("MoA", "no function index in this build");
        }
        functionIndex = map;
        return map;
    }

    private static boolean assetExists(Context c, String path) {
        try (InputStream ignored = c.getAssets().open(path)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private Runnable onRendererGone;

    /** What to do if the page's renderer ends; default: finish the activity. */
    void setOnRendererGone(Runnable r) {
        onRendererGone = r;
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    ManualView(Activity activity, WebView webview, final Listener listener) {
        this.activity = activity;
        this.webview = webview;
        WebSettings s = webview.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false); // assets only
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(PreferenceManager.getDefaultSharedPreferences(activity).getInt(TEXT_ZOOM, 100));
        webview.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void copyExample(final String text) {
                activity.runOnUiThread(() -> {
                    if (!text.trim().startsWith("(%i")) {
                        Toast.makeText(activity, R.string.toast_not_example, Toast.LENGTH_SHORT).show();
                    } else {
                        listener.onExample(text);
                    }
                });
            }
        }, "MOAMAN");
        webview.setWebViewClient(new WebViewClient() {
            /** Android ended the page's renderer (e.g. to free memory). */
            @RequiresApi(26)
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Log.w("MoA", "manual renderer gone, crashed: " + detail.didCrash());
                if (onRendererGone != null) {
                    onRendererGone.run();
                } else {
                    activity.finish();
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                // phone-friendly layout and tap-to-copy for examples
                view.evaluateJavascript(
                        "(function(){if(!document.querySelector('meta[name=viewport]')){"
                                + "var m=document.createElement('meta');m.name='viewport';"
                                + "m.content='width=device-width, initial-scale=1';"
                                + "document.head.appendChild(m);}"
                                + "var st=document.createElement('style');"
                                + "st.textContent='body{margin:6px;overflow-wrap:anywhere}"
                                + "pre{white-space:pre-wrap}img{max-width:100%;height:auto}"
                                + "pre.example,pre.example-preformatted{background:#f3f3f3;padding:4px}';"
                                + "document.head.appendChild(st);"
                                + "var s=document.createElement('script');"
                                + "s.src='" + ASSET_URL + "copyExample.js';"
                                + "document.head.appendChild(s);})()", null);
                if (url.startsWith(DOC_URL)) {
                    PreferenceManager.getDefaultSharedPreferences(activity).edit()
                            .putString(LAST_PAGE, url).apply();
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri.toString().startsWith(ASSET_URL)) return false;
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (android.content.ActivityNotFoundException ignored) {
                }
                return true;
            }
        });
    }

    void load(String url) {
        if (url != null) webview.loadUrl(url);
    }

    /** Shows the last page read unless a page is already shown. */
    void showLastPage() {
        if (webview.getUrl() == null) load(manualUrl(activity));
    }

    void contents() {
        webview.loadUrl(INDEX_URL);
    }

    /** Larger (bigger = true) or smaller text; remembered for next time. */
    void zoom(boolean bigger) {
        int zoom = webview.getSettings().getTextZoom() + (bigger ? 15 : -15);
        zoom = Math.max(50, Math.min(250, zoom));
        webview.getSettings().setTextZoom(zoom);
        PreferenceManager.getDefaultSharedPreferences(activity).edit().putInt(TEXT_ZOOM, zoom).apply();
    }

    /** Goes back in the manual's history; false if there is nothing to go back to. */
    boolean goBack() {
        if (!webview.canGoBack()) return false;
        webview.goBack();
        return true;
    }

    void destroy() {
        webview.destroy();
    }
}
