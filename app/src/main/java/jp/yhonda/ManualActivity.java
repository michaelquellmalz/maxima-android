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
import android.content.SharedPreferences;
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
import java.util.Arrays;

/**
 * The Maxima manual (built for the bundled Maxima version). Tapping an
 * example copies its input lines to Maxima ("Next example" in the menu
 * steps through them).
 */
public class ManualActivity extends AppCompatActivity {
    static final String ONLINE_MANUAL = "https://maxima.sourceforge.io/docs/manual/";
    private static final String DOC_ASSET = "maxima-doc";

    private WebView webview;

    /** URL of the manual in the chosen language, or null if not bundled. */
    static String manualUrl(Context c) {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(c);
        String lang = p.getString("manLang", "en");
        try {
            String[] langs = c.getAssets().list(DOC_ASSET);
            if (langs == null || langs.length == 0) return null;
            if (!Arrays.asList(langs).contains(lang)) lang = "en";
            if (!Arrays.asList(langs).contains(lang)) return null;
        } catch (IOException e) {
            return null;
        }
        String last = p.getString("manLastUrl:" + lang, null);
        if (last != null) return last;
        return "file:///android_asset/" + DOC_ASSET + "/" + lang + "/index.html";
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
                                + "s.src='file:///android_asset/copyExample.js';"
                                + "document.head.appendChild(s);})()", null);
                if (url.startsWith("file:///android_asset/" + DOC_ASSET + "/")) {
                    String lang = PreferenceManager.getDefaultSharedPreferences(ManualActivity.this)
                            .getString("manLang", "en");
                    PreferenceManager.getDefaultSharedPreferences(ManualActivity.this).edit()
                            .putString("manLastUrl:" + lang, url).apply();
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri.toString().startsWith("file:///android_asset/")) return false;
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
            String lang = PreferenceManager.getDefaultSharedPreferences(this).getString("manLang", "en");
            String url = manualUrl(this);
            if (url != null) {
                webview.loadUrl(url.replaceAll("/[^/]*$", "/index.html")
                        .replaceAll("/" + DOC_ASSET + "/[^/]+/", "/" + DOC_ASSET + "/" + lang + "/"));
            }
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
