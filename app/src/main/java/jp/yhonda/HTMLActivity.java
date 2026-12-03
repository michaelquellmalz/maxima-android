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
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Shows a local HTML page: a plot (gnuplot canvas output, with copy, share
 * and save as image) or the About page.
 */
public class HTMLActivity extends AppCompatActivity {
    private WebView webview;
    private boolean isPlot;
    private String pendingAction;
    private byte[] pngToSave;
    private ActivityResultLauncher<String> savePngLauncher;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Platform.edgeToEdge(this);
        setContentView(R.layout.htmlactivity);
        Platform.setUpScreen(this);
        isPlot = getIntent().getBooleanExtra("plot", false);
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
        WebSettings s = webview.getSettings();
        s.setJavaScriptEnabled(true);
        // plots are files in the app's internal storage
        s.setAllowFileAccess(isPlot);
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        if (isPlot) webview.addJavascriptInterface(new Bridge(), "MOAPLOT");
        webview.setWebViewClient(new WebViewClient() {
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

        String url = getIntent().getStringExtra("url");
        if (url != null) webview.loadUrl(url);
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

    /** Asks the page for the plot as PNG (the canvas, on white). */
    private void requestImage(String action) {
        pendingAction = action;
        webview.evaluateJavascript(
                "(function(){var c=document.querySelector('canvas');"
                        + "if(!c){MOAPLOT.onImage('');return;}"
                        + "var o=document.createElement('canvas');o.width=c.width;o.height=c.height;"
                        + "var g=o.getContext('2d');g.fillStyle='#fff';g.fillRect(0,0,o.width,o.height);"
                        + "g.drawImage(c,0,0);"
                        + "try{MOAPLOT.onImage(o.toDataURL('image/png'));}catch(e){MOAPLOT.onImage('');}"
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
