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
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import java.io.IOException;
import java.io.InputStream;

/**
 * The Maxima manual (built for the bundled Maxima version). Tapping an
 * example copies its input lines to Maxima ("Next example" in the menu
 * steps through them).
 */
public class ManualActivity extends AppCompatActivity {
    static final String ONLINE_MANUAL = "https://maxima.sourceforge.io/docs/manual/";
    private static final String DOC_ASSET = "maxima-doc";

    private WebView webview;

    private static final String ASSET_URL = "file:///android_asset/";
    private static final String INDEX_URL = ASSET_URL + DOC_ASSET + "/index.html";

    /**
     * URL of the page of the bundled manual read last (or its contents page),
     * or null if this build has no manual.
     */
    static String manualUrl(Context c) {
        if (!assetExists(c, DOC_ASSET + "/index.html")) return null;
        String last = PreferenceManager.getDefaultSharedPreferences(c).getString(LAST_PAGE, null);
        // the page may be gone after an update to a newer manual
        if (last != null && last.startsWith(ASSET_URL)
                && assetExists(c, last.substring(ASSET_URL.length()).replaceAll("#.*$", ""))) {
            return last;
        }
        return INDEX_URL;
    }

    private static final String LAST_PAGE = "manLastUrl";

    private static boolean assetExists(Context c, String path) {
        try (InputStream in = c.getAssets().open(path)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.htmlactivity);
        Platform.applyWindowInsets(this);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(getString(R.string.title_manual, BuildConfig.MAXIMA_VERSION));
        }
        webview = findViewById(R.id.webViewInHTMLActivity);
        WebSettings s = webview.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false); // assets only
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(PreferenceManager.getDefaultSharedPreferences(this).getInt("manTextZoom", 100));
        webview.addJavascriptInterface(new Bridge(), "MOAMAN");
        webview.setWebViewClient(new WebViewClient() {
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
                if (url.startsWith(ASSET_URL + DOC_ASSET + "/")) {
                    PreferenceManager.getDefaultSharedPreferences(ManualActivity.this).edit()
                            .putString(LAST_PAGE, url).apply();
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri.toString().startsWith(ASSET_URL)) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (android.content.ActivityNotFoundException ignored) {
                }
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
        getMenuInflater().inflate(R.menu.manmenu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home || id == R.id.gomaxima) {
            finish();
        } else if (id == R.id.man_contents) {
            webview.loadUrl(INDEX_URL);
        } else if (id == R.id.man_bigger || id == R.id.man_smaller) {
            int zoom = webview.getSettings().getTextZoom() + (id == R.id.man_bigger ? 15 : -15);
            zoom = Math.max(50, Math.min(250, zoom));
            webview.getSettings().setTextZoom(zoom);
            PreferenceManager.getDefaultSharedPreferences(this).edit().putInt("manTextZoom", zoom).apply();
        } else if (id == R.id.man_online) {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ONLINE_MANUAL)));
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    private void exampleTapped(String text) {
        if (!text.trim().startsWith("(%i")) {
            Toast.makeText(this, R.string.toast_not_example, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent data = new Intent();
        data.putExtra("maxima command", text);
        setResult(RESULT_OK, data);
        finish();
    }

    private final class Bridge {
        @JavascriptInterface
        public void copyExample(final String text) {
            Log.v("MoAMan", "example tapped");
            runOnUiThread(() -> exampleTapped(text));
        }
    }

    @Override
    protected void onDestroy() {
        webview.destroy();
        super.onDestroy();
    }
}
