/*
    This file is part of MaximaOnAndroid (GNU GPL version 2 or later).
 */

package jp.yhonda;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.util.Log;
import android.view.inputmethod.EditorInfo;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AutoCompleteTextView;
import android.widget.Toast;

import androidx.annotation.RequiresApi;
import androidx.appcompat.widget.SearchView;
import androidx.cursoradapter.widget.SimpleCursorAdapter;
import androidx.preference.PreferenceManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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

    /*
     * Added to every manual page: a layout for small screens, and the
     * colours of the manual's own style sheet (manual.css) for the light and
     * the dark theme of the app (manual.css follows the system's setting,
     * the app may be set otherwise). Figures (plots, diagrams) are turned
     * round in the dark theme, with their hues kept. Code in the system's
     * monospace font: manual.css asks for "Courier New", which Android
     * shows in a thin typewriter font (Cutive Mono). Examples keep their
     * lines, as Maxima's 2D output is drawn with spaces: a wide one scrolls
     * sideways (and is made a little smaller, copyExample.js).
     */
    private static final String PAGE_CSS =
            "body{margin:6px;overflow-wrap:anywhere}"
            + "tt,code,kbd,samp,pre,div.example{font-family:monospace}"
            + "pre{white-space:pre;overflow-x:auto}img{max-width:100%;height:auto}"
            + "pre.example,pre.example-preformatted{padding:4px}"
            + ":root{color-scheme:light;--background-color:white;--text-color:black;"
            + "--example-background-color:#f3f3f3;--link-color:#00f;--link-visited-color:#a0a;"
            + "--hover-background-color:#555753;--hover-color:#cdf;"
            + "--nav-panel-background-color:#cdccdd;--pre-example-border:1px solid #b4b4b4;"
            + "--div-categorybox-border:1px solid gray;--div-categorybox-background-color:#fdf6e3}"
            + "html.moa-dark{color-scheme:dark;--background-color:#121212;--text-color:#e3e3e3;"
            + "--example-background-color:#1e1f22;--link-color:#8ab4ff;--link-visited-color:#c58af9;"
            + "--hover-background-color:#3c4043;--hover-color:#cdf;"
            + "--nav-panel-background-color:#1f2a3c;--pre-example-border:1px solid #3c4043;"
            + "--div-categorybox-border:1px solid #5f6368;--div-categorybox-background-color:#26231d}"
            + "html.moa-dark img{filter:invert(.88) hue-rotate(180deg)}";

    private boolean dark;

    /*
     * Opened at an entry (page.html#anchor): the viewport and styles added
     * above, and the formulas typeset after the page has loaded, move the
     * entry; go to it again (after the next layout, and when MathJax is
     * done), unless the reader has touched the page meanwhile.
     */
    private static final String KEEP_ANCHOR =
            "if(window.moaReaderMoved===undefined){window.moaReaderMoved=false;"
            + "['touchstart','wheel','keydown','mousedown'].forEach(function(e){"
            + "addEventListener(e,function(){window.moaReaderMoved=true;},{passive:true});});"
            + "addEventListener('hashchange',function(){window.moaReaderMoved=false;});}"
            + "var go=function(){if(window.moaReaderMoved||!location.hash)return;"
            + "var t;try{t=document.getElementById(decodeURIComponent(location.hash.substring(1)));}"
            + "catch(e){return;}if(t)t.scrollIntoView();};"
            + "requestAnimationFrame(function(){requestAnimationFrame(go);});"
            + "if(window.MathJax&&MathJax.startup&&MathJax.startup.promise)"
            + "MathJax.startup.promise.then(go);";

    /** Shows the manual in the dark (or light) theme. */
    void setDark(boolean on) {
        dark = on;
        webview.setBackgroundColor(on ? 0xff121212 : 0xffffffff);
        webview.evaluateJavascript(
                "document.documentElement.classList.toggle('moa-dark'," + on + ")", null);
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
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (startVisitOnLoad && !isReload) {
                    startVisitOnLoad = false;
                    visitStart = historyIndex();
                }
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
                                + "st.textContent='" + PAGE_CSS + "';"
                                + "document.head.appendChild(st);"
                                + "document.documentElement.classList.toggle('moa-dark'," + dark + ");"
                                + KEEP_ANCHOR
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
                Platform.openLink(activity, uri);
                return true;
            }
        });
    }

    void load(String url) {
        if (url != null) webview.loadUrl(url);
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

    // Back goes through the pages of this visit only: since the manual was
    // last opened (from the worksheet, for a function or with the book).
    private int visitStart;            // history index where this visit began
    private boolean startVisitOnLoad;  // the page being loaded begins a visit

    /** Starts a visit at url, or at the page shown if url is null. */
    /** Keeps the page, its history and this visit, e.g. for a light/dark switch. */
    void saveState(android.os.Bundle out) {
        webview.saveState(out);
        out.putInt("manVisitStart", visitStart);
    }

    /** Shows the saved page again; false if there was none. */
    boolean restoreState(android.os.Bundle in) {
        if (in == null || webview.restoreState(in) == null) return false;
        visitStart = in.getInt("manVisitStart", 0);
        startVisitOnLoad = false;
        return true;
    }

    /**
     * Shows url (null: the page last read, where the reader left it). An
     * entry asked for again (? name twice) is scrolled to again: loading the
     * same URL would leave the page where the reader had scrolled it.
     */
    void startVisit(String url) {
        if (url == null || url.equals(webview.getUrl())) {
            startVisitOnLoad = false;
            visitStart = historyIndex();
            if (webview.getUrl() == null) {
                load(manualUrl(activity));
            } else if (url != null) {
                webview.evaluateJavascript("window.moaReaderMoved=false;"
                        + "(function(){if(!location.hash)return;var t;"
                        + "try{t=document.getElementById(decodeURIComponent(location.hash.substring(1)));}"
                        + "catch(e){return;}if(t)t.scrollIntoView();})()", null);
            }
        } else {
            startVisitOnLoad = true;
            load(url);
        }
    }

    private int historyIndex() {
        return Math.max(0, webview.copyBackForwardList().getCurrentIndex());
    }

    /**
     * Goes back to the previous page of this visit; false if there is none
     * (then the caller returns to the worksheet).
     */
    boolean goBack() {
        if (historyIndex() <= visitStart || !webview.canGoBack()) return false;
        webview.goBack();
        return true;
    }

    void destroy() {
        webview.destroy();
    }

    // ------------------------------------------------------------ search

    private String lastFind;   // text last searched for on the page

    /**
     * Makes sv the manual's search field: while typing it suggests function
     * and variable names from the manual's index; Enter opens the entry of
     * the name typed, or else finds the text on the page shown (Enter again:
     * next place).
     */
    void attachSearch(final SearchView sv) {
        sv.setQueryHint(activity.getString(R.string.man_search_hint));
        sv.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        final SimpleCursorAdapter adapter = new SimpleCursorAdapter(activity,
                android.R.layout.simple_list_item_1, null, new String[]{"name"},
                new int[]{android.R.id.text1}, 0);
        sv.setSuggestionsAdapter(adapter);
        AutoCompleteTextView field = sv.findViewById(androidx.appcompat.R.id.search_src_text);
        if (field != null) field.setThreshold(1);
        sv.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                String q = query.trim();
                if (q.isEmpty()) return true;
                String page = index(activity).get(q);
                if (page != null) {
                    openFromSearch(sv, DOC_URL + page);
                } else if (q.equals(lastFind)) {
                    webview.findNext(true);
                } else {
                    lastFind = q;
                    webview.findAllAsync(q);
                }
                return true;
            }

            @Override
            public boolean onQueryTextChange(String q) {
                adapter.changeCursor(suggestions(q.trim()));
                clearFind();
                return true;
            }
        });
        sv.setOnSuggestionListener(new SearchView.OnSuggestionListener() {
            @Override
            public boolean onSuggestionSelect(int position) {
                return false;
            }

            @Override
            public boolean onSuggestionClick(int position) {
                Cursor c = adapter.getCursor();
                if (c != null && c.moveToPosition(position)) {
                    openFromSearch(sv, helpUrl(activity, c.getString(1)));
                }
                return true;
            }
        });
        webview.setFindListener((active, matches, done) -> {
            if (done && matches == 0 && lastFind != null) {
                Toast.makeText(activity, R.string.toast_not_found, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void openFromSearch(SearchView sv, String url) {
        clearFind();
        load(url);
        sv.clearFocus(); // hides the keyboard
    }

    /** Removes the highlighting of a search on the page. */
    void clearFind() {
        if (lastFind != null) {
            lastFind = null;
            webview.clearMatches();
        }
    }

    /** Index names containing q, those starting with it first. */
    private Cursor suggestions(String q) {
        MatrixCursor c = new MatrixCursor(new String[]{"_id", "name"});
        if (q.isEmpty()) return c;
        String lower = q.toLowerCase(Locale.ROOT);
        List<String> starts = new ArrayList<>(), contains = new ArrayList<>();
        for (String name : index(activity).keySet()) {
            String n = name.toLowerCase(Locale.ROOT);
            if (n.startsWith(lower)) starts.add(name);
            else if (n.contains(lower)) contains.add(name);
        }
        Collections.sort(starts);
        Collections.sort(contains);
        starts.addAll(contains);
        for (int i = 0; i < Math.min(50, starts.size()); i++) c.addRow(new Object[]{i, starts.get(i)});
        return c;
    }
}
