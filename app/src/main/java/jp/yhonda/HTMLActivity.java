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
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Shows a plot (an SVG file made by gnuplot; zoomable, with copy, share and
 * save as PNG) or a local HTML page (the About page).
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
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(isPlot ? R.string.title_plot : R.string.menu_about);
        }

        savePngLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("image/png"), uri -> {
                    if (uri != null && pngToSave != null) ImageExport.writeTo(this, uri, pngToSave);
                    pngToSave = null;
                });

        webview = findViewById(R.id.webViewInHTMLActivity);
        webview.setBackgroundColor(dark ? 0xff121212 : 0xffffffff);
        WebSettings s = webview.getSettings();
        s.setJavaScriptEnabled(true);
        // the About page is an asset; a plot is passed in as data
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(true);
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
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("file".equals(uri.getScheme())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (android.content.ActivityNotFoundException ignored) {
                }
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
        } else {
            String url = getIntent().getStringExtra("url");
            if (url != null) webview.loadUrl(url);
        }
    }

    /** Shows the SVG file as an image filling the width (pinch to zoom). */
    private void showPlot(File svg) {
        byte[] data = null;
        long size = svg.length();
        if (size > 0 && size <= MAX_PLOT) {
            try (FileInputStream in = new FileInputStream(svg)) {
                data = new byte[(int) size];
                int off = 0, n;
                while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            } catch (IOException e) {
                Log.w("MoA", "could not read plot " + svg, e);
                data = null;
            }
        }
        if (data == null) {
            Toast.makeText(this, R.string.toast_plot_gone, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // In the dark theme the plot is shown with dark colours (plot-dark.js,
        // put into the page: it has no file access); images made from it
        // keep the original colours (window.moaOrig).
        boolean darkPlot = dark && data.length <= MAX_DARK_PLOT;
        String darkScript = darkPlot ? asset("plot-dark.js") : null;
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<style>html,body{margin:0;background:" + (darkPlot ? "#121212" : "#fff") + "}"
                + "img{display:block;width:100%;height:auto}</style>"
                + (darkScript != null ? "<script>" + darkScript + "</script>" : "")
                + "</head><body>"
                + "<img id=\"plot\" alt=\"\" src=\"data:image/svg+xml;base64,"
                + Base64.encodeToString(data, Base64.NO_WRAP) + "\">"
                + (darkScript != null
                        ? "<script>(function(){var i=document.getElementById('plot');"
                        + "window.moaOrig=i.src;i.src=moaDarkPlotUrl(i.src);})()</script>"
                        : "")
                + "</body></html>";
        webview.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    /** A text file of the app's assets, or "" if it cannot be read. */
    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (IOException e) {
            Log.w("MoA", "could not read asset " + name, e);
            return "";
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (isPlot) getMenuInflater().inflate(R.menu.plotmenu, menu);
        return true;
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
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    /** Asks the page for the plot as PNG (drawn on white, PNG_SCALE times its size). */
    private void requestImage(String action) {
        pendingAction = action;
        webview.evaluateJavascript(
                "(function(){var p=document.getElementById('plot');"
                        + "if(!p){MOAPLOT.onImage('');return;}"
                        + "var i=new Image();"
                        + "i.onerror=function(){MOAPLOT.onImage('');};"
                        + "i.onload=function(){"
                        + "if(!i.naturalWidth){MOAPLOT.onImage('');return;}"
                        + "var c=document.createElement('canvas');"
                        + "c.width=i.naturalWidth*" + PNG_SCALE + ";c.height=i.naturalHeight*" + PNG_SCALE + ";"
                        + "var g=c.getContext('2d');g.fillStyle='#fff';g.fillRect(0,0,c.width,c.height);"
                        + "g.drawImage(i,0,0,c.width,c.height);"
                        + "try{MOAPLOT.onImage(c.toDataURL('image/png'));}catch(e){MOAPLOT.onImage('');}};"
                        + "i.src=window.moaOrig||p.src;"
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
    }

    @Override
    protected void onDestroy() {
        webview.destroy();
        super.onDestroy();
    }
}
