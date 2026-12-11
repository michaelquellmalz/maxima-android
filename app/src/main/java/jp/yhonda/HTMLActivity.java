/*
    Copyright 2012, 2013, Yasuaki Honda (yasuaki.honda@gmail.com)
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

import android.annotation.SuppressLint;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Shows a plot (an SVG file made by gnuplot; zoomable, with copy, share and
 * save as PNG) or a local HTML page (the About page). A 3D plot can be
 * turned and zoomed with the fingers: gnuplot draws it again (PlotTurner,
 * plot-turn.js).
 */
public class HTMLActivity extends AppCompatActivity {
    /** Path of the SVG file to show. */
    public static final String EXTRA_PLOT = "plotFile";
    /** Plots larger than this are not opened. */
    private static final long MAX_PLOT = 32L * 1024 * 1024;
    /** Larger plots are shown with their own (light) colours in the dark theme. */
    private static final int MAX_DARK_PLOT = 8 * 1024 * 1024;
    /** PNG export: pixels per SVG pixel. */
    private static final int PNG_SCALE = 2;

    private WebView webview;
    private boolean isPlot;
    private boolean dark;
    private String pendingAction;
    private byte[] pngToSave;
    private ActivityResultLauncher<String> savePngLauncher;
    /** Turns a 3D plot; null for other plots and pages. */
    private PlotTurner turner;
    /** The plot's own view and the one asked for last (rotX, rotZ, scale). */
    private double[] homeView, lastView;
    private boolean pageLoaded;
    private static final String STATE_VIEW = "plotView";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public void onCreate(Bundle savedInstanceState) {
        Platform.applyTheme(this);
        super.onCreate(savedInstanceState);
        Platform.edgeToEdge(this);
        setContentView(R.layout.htmlactivity);
        Platform.setUpScreen(this);
        String plotPath = getIntent().getStringExtra(EXTRA_PLOT);
        isPlot = plotPath != null;
        dark = Platform.isDark(this);
        File script = isPlot ? PlotTurner.scriptOf(new File(plotPath)) : null;
        if (script != null) {
            turner = new PlotTurner(this, script, new Turning());
            if (savedInstanceState != null) lastView = savedInstanceState.getDoubleArray(STATE_VIEW);
        }
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(isPlot ? R.string.title_plot : R.string.menu_about);
        }

        savePngLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("image/png"), uri -> {
                    if (uri != null) ImageExport.writeTo(this, uri, pngToSave);
                    pngToSave = null;
                });

        webview = findViewById(R.id.webViewInHTMLActivity);
        webview.setBackgroundColor(dark ? 0xff121212 : 0xffffffff);
        WebSettings s = webview.getSettings();
        s.setJavaScriptEnabled(true);
        // the About page is an asset; a plot is served by plotResource
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        // a 3D plot is zoomed by its own page (gnuplot draws it larger)
        s.setBuiltInZoomControls(turner == null);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        if (isPlot) webview.addJavascriptInterface(new Bridge(), "MOAPLOT");
        webview.setWebViewClient(new WebViewClient() {
            /** Android ended the page's renderer (e.g. to free memory). */
            @RequiresApi(26)
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Log.w("MoA", "page renderer gone, crashed: " + detail.didCrash());
                finish();
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (isPlot) {
                    pageLoaded = true;
                    turnReady();
                }
                // the About page and the licence texts it links to: colours
                // of the app's theme (text files have no style of their own)
                if (!isPlot) {
                    view.evaluateJavascript("(function(){var d=document.documentElement;"
                            + "d.classList.toggle('moa-dark'," + dark + ");"
                            + "if(document.contentType==='text/plain'){"
                            + "var s=document.createElement('style');"
                            + "s.textContent='body{margin:8px}pre{white-space:pre-wrap;overflow-wrap:anywhere}"
                            + "html.moa-dark{color-scheme:dark}"
                            + "html.moa-dark,html.moa-dark body{background:#121212;color:#e6e6e6}';"
                            + "(document.head||d).appendChild(s);}})()", null);
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (isPlot && url.toString().startsWith(PLOT_BASE)) return plotResource(url);
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                // The app's own pages (About, licences) open here; web and
                // mail links in another app; anything else not at all.
                if (uri.toString().startsWith("file:///android_asset/")) return false;
                Platform.openLink(HTMLActivity.this, uri);
                return true;
            }
        });
        webview.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                Log.d("MoA", "console: " + cm.message() + " (" + cm.sourceId() + ":" + cm.lineNumber() + ")");
                return true;
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webview.canGoBack()) {
                    webview.goBack();
                } else {
                    finish();
                }
            }
        });

        if (isPlot) {
            showPlot(new File(plotPath));
        } else if (savedInstanceState == null || webview.restoreState(savedInstanceState) == null) {
            String url = getIntent().getStringExtra("url");
            if (url != null) webview.loadUrl(url);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        // the page shown (e.g. a licence opened from About), e.g. for a
        // switch between light and dark
        if (!isPlot) webview.saveState(out);
        // a turned 3D plot stays turned
        if (lastView != null) out.putDoubleArray(STATE_VIEW, lastView);
    }

    /*
     * A plot is shown in a small page whose files the app serves itself
     * (shouldInterceptRequest): the SVG file is streamed to the page, so a
     * large plot is never held in this app's memory.
     */
    private static final String PLOT_BASE = "https://plot.moa.invalid/";
    private File plotFile;

    /** Shows the SVG file as large as fits on the screen, whole (pinch to zoom). */
    private void showPlot(File svg) {
        long size = svg.length();
        if (size <= 0 || size > MAX_PLOT || !svg.canRead()) {
            Toast.makeText(this, R.string.toast_plot_gone, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        plotFile = svg;
        // In the dark theme the plot is shown with dark colours
        // (plot-dark.js); images made from it keep the original colours.
        boolean darkPlot = dark && size <= MAX_DARK_PLOT;
        boolean turn = turner != null;
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1"
                + (turn ? ", user-scalable=no" : "") + "\">"
                + "<style>html,body{margin:0;height:100%;overflow:hidden;background:"
                + (darkPlot ? "#121212" : "#fff") + "}"
                // the whole plot, without scrolling: width or height fills the screen
                + "img{display:block;width:100%;height:100%;object-fit:contain}"
                + (turn ? "body{touch-action:none}"
                        + ".hint{position:fixed;left:50%;bottom:24px;transform:translateX(-50%);"
                        + "max-width:90%;box-sizing:border-box;padding:8px 16px;border-radius:18px;"
                        + "font:14px sans-serif;text-align:center;white-space:pre-line;pointer-events:none;"
                        + "transition:opacity .4s;background:"
                        + (dark ? "#e3e3e3;color:#121212" : "#303030;color:#fff") + "}" : "")
                + "</style>"
                + (darkPlot ? "<script src=\"plot-dark.js\"></script>" : "")
                + (turn ? "<script src=\"plot-turn.js\"></script>" : "")
                + "</head><body><img id=\"plot\" alt=\"\">"
                + "<script>(function(){var i=document.getElementById('plot');"
                + (darkPlot
                        ? "fetch('plot.svg').then(function(r){return r.text();}).then(function(t){"
                        + "i.src=URL.createObjectURL(new Blob([moaDarkSvg(t)],{type:'image/svg+xml'}));"
                        + "}).catch(function(){i.src='plot.svg';});"
                        : "i.src='plot.svg';")
                + "})()</script></body></html>";
        webview.loadDataWithBaseURL(PLOT_BASE, html, "text/html", "utf-8", null);
        if (turn) turner.start();
    }

    /** Events of the PlotTurner (on the UI thread). */
    private final class Turning implements PlotTurner.Listener {
        @Override
        public void onReady(double rotX, double rotZ, double scale) {
            homeView = new double[]{rotX, rotZ, scale};
            turnReady();
        }

        @Override
        public void onFrame(int n, File svg, double scale) {
            if (isFinishing()) return;
            webview.evaluateJavascript(String.format(java.util.Locale.ROOT,
                    "window.moaTurn&&moaTurn.frame(%d,%s)", n, scale), null);
        }

        @Override
        public void onFailed() {
            if (isFinishing() || isDestroyed() || turner == null) return;
            Toast.makeText(HTMLActivity.this, R.string.toast_plot_turn_failed, Toast.LENGTH_LONG).show();
            // shown as other plots are: zoom by the WebView
            turner.stop();
            turner = null;
            lastView = null;
            pageLoaded = false;
            webview.getSettings().setBuiltInZoomControls(true);
            invalidateOptionsMenu();
            showPlot(plotFile);
        }
    }

    /** The page and gnuplot are both ready: the gestures can start. */
    private void turnReady() {
        if (turner == null || homeView == null || !pageLoaded) return;
        double[] v = lastView != null ? lastView : homeView;
        String hint = lastView != null ? "" : getString(R.string.plot_turn_hint);
        webview.evaluateJavascript(String.format(java.util.Locale.ROOT,
                "window.moaTurn&&moaTurn.ready(%s,%s,%s,%s,%s,%s,%s)",
                homeView[0], homeView[1], homeView[2], v[0], v[1], v[2],
                org.json.JSONObject.quote(hint)), null);
    }

    /** The files of the plot page: the plot and plot-dark.js. */
    private WebResourceResponse plotResource(Uri url) {
        String path = url.getPath();
        try {
            if ("/plot.svg".equals(path) && plotFile != null) {
                return new WebResourceResponse("image/svg+xml", "utf-8",
                        new FileInputStream(plotFile));
            }
            if ("/plot-dark.js".equals(path) || "/plot-turn.js".equals(path)) {
                return new WebResourceResponse("text/javascript", "utf-8",
                        getAssets().open(path.substring(1)));
            }
            // the views of a turned 3D plot
            PlotTurner t = turner;
            if (t != null && path != null && path.matches("/view-\\d{1,9}\\.svg")) {
                File f = t.frame(Integer.parseInt(path.substring(6, path.length() - 4)));
                if (f.isFile()) {
                    return new WebResourceResponse("image/svg+xml", "utf-8", new FileInputStream(f));
                }
            }
        } catch (IOException e) {
            Log.w("MoA", "plot page: cannot open " + path, e);
        }
        WebResourceResponse none = new WebResourceResponse("text/plain", "utf-8", null);
        none.setStatusCodeAndReasonPhrase(404, "Not found");
        return none;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (isPlot) getMenuInflater().inflate(R.menu.plotmenu, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem reset = menu.findItem(R.id.plot_reset);
        if (reset != null) reset.setVisible(turner != null);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            finish();
        } else if (id == R.id.plot_copy) {
            requestImage("copy");
        } else if (id == R.id.plot_share) {
            requestImage("share");
        } else if (id == R.id.plot_save) {
            requestImage("save");
        } else if (id == R.id.plot_reset) {
            webview.evaluateJavascript("window.moaTurn&&moaTurn.reset()", null);
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    /**
     * Asks the page for the plot as PNG (drawn on white, PNG_SCALE times its
     * size). A view of a turned plot drawn taller for the screen gives the
     * band across its middle that has the plot's own shape.
     */
    private void requestImage(String action) {
        pendingAction = action;
        PlotTurner t = turner;
        double plotAspect = t != null ? t.plotAspect() : 0;
        webview.evaluateJavascript(
                "(function(){var p=document.getElementById('plot');"
                        + "if(!p){MOAPLOT.onImage('');return;}"
                        + "var i=new Image();"
                        + "i.onerror=function(){MOAPLOT.onImage('');};"
                        + "i.onload=function(){"
                        + "if(!i.naturalWidth){MOAPLOT.onImage('');return;}"
                        + "var w=i.naturalWidth,h=i.naturalHeight,y=0,a="
                        + String.format(java.util.Locale.ROOT, "%.6f", plotAspect) + ";"
                        + "if(window.moaCurrent&&a>0&&h>w*a*1.01){y=(h-w*a)/2;h=w*a;}"
                        + "var c=document.createElement('canvas');"
                        + "c.width=Math.round(w*" + PNG_SCALE + ");c.height=Math.round(h*" + PNG_SCALE + ");"
                        + "var g=c.getContext('2d');g.fillStyle='#fff';g.fillRect(0,0,c.width,c.height);"
                        + "g.drawImage(i,0,y,w,h,0,0,c.width,c.height);"
                        + "try{MOAPLOT.onImage(c.toDataURL('image/png'));}catch(e){MOAPLOT.onImage('');}};"
                        // a turned 3D plot: the view shown
                        + "i.src=window.moaCurrent||'plot.svg';"
                        + "})()", null);
    }

    private void imageReady(String dataUrl) {
        byte[] png = ImageExport.decodeDataUrl(dataUrl);
        if (png == null) {
            Toast.makeText(this, R.string.toast_image_failed, Toast.LENGTH_LONG).show();
            return;
        }
        String name = ImageExport.fileName("maxima-plot");
        if ("copy".equals(pendingAction)) {
            ImageExport.copyImage(this, png, name);
        } else if ("share".equals(pendingAction)) {
            ImageExport.shareImage(this, png, name);
        } else {
            pngToSave = png;
            savePngLauncher.launch(name);
        }
    }

    private final class Bridge {
        @JavascriptInterface
        public void onImage(final String dataUrl) {
            runOnUiThread(() -> imageReady(dataUrl));
        }

        /** A 3D plot is turned: draw it with this view (for a screen of height/width aspect). */
        @JavascriptInterface
        public void view(double rotX, double rotZ, double scale, double aspect) {
            runOnUiThread(() -> {
                if (turner == null) return;
                lastView = new double[]{rotX, rotZ, scale};
                turner.view(rotX, rotZ, scale, aspect);
            });
        }
    }

    @Override
    protected void onDestroy() {
        if (turner != null) turner.stop();
        webview.destroy();
        super.onDestroy();
    }
}
