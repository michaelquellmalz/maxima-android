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

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.webkit.WebView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.TooltipCompat;

/**
 * The Maxima manual, full screen (on wide screens it is shown as a pane in
 * the main activity instead). "Maxima" brings the worksheet to the front and
 * keeps this activity, so switching back shows the same place in the manual.
 * Tapping an example sends its input lines to the worksheet ("Next example"
 * in its menu steps through them).
 *
 * Intent extra "url": page to show; without it the last page read is shown.
 */
public class ManualActivity extends AppCompatActivity {
    /** Extra of the intent to MaximaOnAndroidActivity: a tapped example. */
    static final String EXTRA_EXAMPLE = "maxima command";

    private ManualView manual;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Platform.applyTheme(this);
        super.onCreate(savedInstanceState);
        Platform.edgeToEdge(this);
        setContentView(R.layout.htmlactivity);
        Platform.setUpScreen(this);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(getString(R.string.title_manual, BuildConfig.MAXIMA_VERSION));
        }
        WebView webview = findViewById(R.id.webViewInHTMLActivity);
        manual = new ManualView(this, webview, this::sendExample);
        manual.setDark(Platform.isDark(this));
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // like the arrow at the top left once this visit's pages are done
                if (!manual.goBack()) toWorksheet(null);
            }
        });
        if (!manual.restoreState(savedInstanceState)) {
            manual.startVisit(getIntent().getStringExtra("url"));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        manual.saveState(out);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        manual.startVisit(intent.getStringExtra("url"));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.manmenu, menu);
        // smaller and larger text: two buttons side by side (also in the menu)
        android.view.View zoom = menu.findItem(R.id.man_zoom).getActionView();
        if (zoom != null) {
            for (int id : new int[]{R.id.zoomSmaller, R.id.zoomBigger}) {
                android.view.View b = zoom.findViewById(id);
                TooltipCompat.setTooltipText(b, b.getContentDescription());
                b.setOnClickListener(v -> manual.zoom(id == R.id.zoomBigger));
            }
        }
        MenuItem search = menu.findItem(R.id.man_search);
        manual.attachSearch((SearchView) search.getActionView());
        search.setOnActionExpandListener(new MenuItem.OnActionExpandListener() {
            @Override
            public boolean onMenuItemActionExpand(MenuItem item) {
                return true;
            }

            @Override
            public boolean onMenuItemActionCollapse(MenuItem item) {
                manual.clearFind();
                return true;
            }
        });
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home || id == R.id.gomaxima) {
            toWorksheet(null);
        } else if (id == R.id.man_contents) {
            manual.contents();
        } else if (id == R.id.man_bigger || id == R.id.man_smaller) {
            manual.zoom(id == R.id.man_bigger);
        } else if (id == R.id.man_online) {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ManualView.ONLINE_MANUAL)));
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    private void sendExample(String text) {
        toWorksheet(text);
    }

    /** Brings the worksheet to the front, keeping this activity behind it. */
    private void toWorksheet(String example) {
        Intent intent = new Intent(this, MaximaOnAndroidActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (example != null) intent.putExtra(EXTRA_EXAMPLE, example);
        startActivity(intent);
    }

    @Override
    protected void onDestroy() {
        manual.destroy();
        super.onDestroy();
    }
}
