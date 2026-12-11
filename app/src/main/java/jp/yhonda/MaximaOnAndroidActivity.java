/*
    Copyright 2012, 2013, 2014, 2015, 2016, 2017 Yasuaki Honda (yasuaki.honda@gmail.com)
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
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.util.Log;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.MultiAutoCompleteTextView;
import android.widget.Toast;

import androidx.annotation.RequiresApi;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class MaximaOnAndroidActivity extends AppCompatActivity implements MaximaSession.Listener {
    private static final String TAG = "MoA";
    private static final String PREF_TEMPLATES = "function_templates";
    private static final String PREF_TEMPLATE_NAMES = "template_argument_names";
    private static final String CONSOLE_URL = "file:///android_asset/console.html";
    private static final long SCRIPT_MAX_SIZE = 10_000_000L;
    private static final int MENU_SELECTION_HELP = Menu.FIRST + 100;

    private WebView webview;
    private MultiAutoCompleteTextView editText;
    private Button enterB;
    private Button stopB;
    private MaximaSession session;
    private CommandHistory history;

    private boolean pageReady;
    private final List<String> pendingJs = new ArrayList<>();
    private boolean started;                 // first prompt seen
    private final StringBuilder startupText = new StringBuilder();

    // plots of this session (SVG files in plots/), in the order shown
    private final List<File> plots = new ArrayList<>();
    // an animation has up to 100 (init.lisp, *moa-max-frames*)
    private static final int MAX_PLOT_FILES = 120;

    // the open question whether to load a package (onLoadQuestion)
    private AlertDialog loadDialog;

    // the worksheet's content, saved for the next start (WorksheetLog)
    private WorksheetLog worksheet;
    // the worksheet of the last run, whose commands can be run again
    private WorksheetLog previous;
    private boolean resumeOffered;  // the banner offering it is shown
    private final List<String> resumeQueue = new ArrayList<>();
    private boolean resuming;       // running them: packages are loaded without asking
    private static final java.util.Set<String> RECORDED = new java.util.HashSet<>(
            java.util.Arrays.asList("moa.input", "moa.result", "moa.text", "moa.note",
                    "moa.prompt", "moa.newSession"));

    // the worksheet as a web page, until the file to save it in is chosen
    private String htmlToSave;
    private boolean newWorksheetAfterSave;  // New worksheet, once the .wxm file is written
    private ActivityResultLauncher<String> saveHtmlLauncher;

    // manual pane (wide screens); its WebView is created when first opened
    private ManualView paneManual;
    private ExtraKeys extraKeys;
    private BracketCloser bracketCloser;
    private boolean showImeOnFocus;
    private boolean keyboardShown; // the on-screen keyboard is open

    // manual examples ("Next example")
    private String[] exampleCommands;
    private int exampleIndex;

    // PNG export of results: request id -> action
    private int nextPngRequest = 1;
    private int pendingPngRequest;
    private String pendingPngAction;
    private byte[] pngToSave;

    private ActivityResultLauncher<Intent> installerLauncher;
    private ActivityResultLauncher<String[]> openScriptLauncher;
    private ActivityResultLauncher<String> savePngLauncher;
    private ActivityResultLauncher<String> saveWxmLauncher;

    // the commands sent in this session, for "Export as .wxm"
    private final List<String> sessionInputs = new ArrayList<>();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        Platform.applyTheme(this);
        super.onCreate(savedInstanceState);
        shownDark = isDark();
        PreferenceManager.setDefaultValues(this, R.xml.preference, false);
        Platform.edgeToEdge(this);
        setContentView(R.layout.main);
        Platform.setUpScreen(this, this::onKeyboard);
        updateTitle();

        // plots of earlier sessions, except those of the saved worksheet
        previous = WorksheetLog.previous(getFilesDir());
        worksheet = new WorksheetLog();
        deleteUnusedPlots(worksheet.plotFiles());
        resumeOffered = !previous.inputs().isEmpty();
        history = new CommandHistory(this);

        registerLaunchers();
        setUpWebView();
        setUpInput();
        setUpManualPane();
        setUpResumeBanner();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (isPaneOpen()) {
                    if (!paneManual.goBack()) closeManualPane();
                    return;
                }
                // Keep the Maxima session: just move the app to the background.
                moveTaskToBack(true);
            }
        });

        if (needsInstall()) {
            // After Android ended the app during the installation, the
            // installer is brought back by the system and its result comes
            // to this activity: do not start a second one.
            if (savedInstanceState != null
                    && savedInstanceState.getBoolean(STATE_INSTALLING, false)) {
                installing = true;
                return;
            }
            installing = true;
            Intent intent = new Intent(this, MOAInstallerActivity.class);
            intent.putExtra("version", BuildConfig.MAXIMA_VERSION);
            installerLauncher.launch(intent);
        } else {
            startMaxima();
        }
    }

    private void registerLaunchers() {
        installerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    installing = false;
                    if (result.getResultCode() == RESULT_OK) {
                        getSharedPreferences("maxima", MODE_PRIVATE).edit()
                                .putString("installStamp", installStamp()).apply();
                        startMaxima();
                    } else {
                        new MaterialAlertDialogBuilder(this)
                                .setTitle(R.string.installer_title)
                                .setMessage(R.string.install_failure)
                                .setPositiveButton(R.string.menu_debug_info,
                                        (d, w) -> { copyDebugInfo("install failed"); finish(); })
                                .setNegativeButton(R.string.menu_quit, (d, w) -> finish())
                                .setCancelable(false)
                                .show();
                    }
                });
        openScriptLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), uri -> {
                    if (uri != null) loadScript(uri);
                });
        saveWxmLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/octet-stream"), uri -> {
                    boolean thenNew = newWorksheetAfterSave;
                    newWorksheetAfterSave = false;
                    if (uri != null && writeWxm(uri) && thenNew) startNewWorksheet();
                });
        saveHtmlLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("text/html"), uri -> {
                    if (uri != null) writeHtml(uri);
                    htmlToSave = null;
                });
        savePngLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("image/png"), uri -> {
                    if (uri != null) ImageExport.writeTo(this, uri, pngToSave);
                    pngToSave = null;
                });
    }

    /** Data must be (re)installed after every app update. */
    private boolean needsInstall() {
        String stamp = getSharedPreferences("maxima", MODE_PRIVATE).getString("installStamp", "");
        File filesDir = getFilesDir();
        return !stamp.equals(installStamp())
                || !Platform.eclDir(this).exists()
                || !new File(filesDir, "init.lisp").exists()
                || !new File(filesDir, "maxima-" + BuildConfig.MAXIMA_VERSION).exists();
    }

    private String installStamp() {
        long updated = 0;
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            updated = pi.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return BuildConfig.VERSION_CODE + ":" + updated + ":" + BuildConfig.MAXIMA_VERSION;
    }

    // ------------------------------------------------------------ web view

    @SuppressLint("SetJavaScriptEnabled")
    private void setUpWebView() {
        webview = new WebView(this);
        webview.setBackgroundColor(ContextCompat.getColor(this, R.color.sheet_background));
        attachWorksheet();
        WebSettings s = webview.getSettings();
        s.setJavaScriptEnabled(true);
        // The page and MathJax are assets; nothing else is loaded.
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportZoom(true);
        webview.addJavascriptInterface(new Bridge(), "MOA");
        webview.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (!CONSOLE_URL.equals(url) || pageReady) return;
                pageReady = true;
                applyDisplayPreferences();
                webview.evaluateJavascript("moa.setDark(" + isDark() + ")", null);
                for (String js : pendingJs) webview.evaluateJavascript(js, null);
                pendingJs.clear();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                openExternal(request.getUrl());
                return true;
            }

            /** Android ended the page's renderer (e.g. to free memory). */
            @RequiresApi(26)
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Log.w(TAG, "worksheet renderer gone, crashed: " + detail.didCrash());
                if (view == webview) replaceWebView();
                return true;
            }
        });
        webview.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                Log.d(TAG, "console: " + cm.message() + " (" + cm.sourceId() + ":" + cm.lineNumber() + ")");
                return true;
            }
        });
        webview.loadUrl(CONSOLE_URL);
    }

    /**
     * Puts a new worksheet in place of one whose renderer has ended. Maxima
     * keeps running; only the display of earlier results is lost.
     */
    private void replaceWebView() {
        ((ViewGroup) webview.getParent()).removeView(webview);
        webview.destroy();
        pageReady = false;
        pendingJs.clear();
        setUpWebView();
        js("moa.text", getString(R.string.worksheet_reset) + "\n");
    }

    /** Puts the worksheet's WebView into the layout (also a rebuilt one). */
    private void attachWorksheet() {
        if (webview.getParent() != null) ((ViewGroup) webview.getParent()).removeView(webview);
        ((FrameLayout) findViewById(R.id.worksheet)).addView(webview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------ light / dark

    /** Whether the app is shown dark now (setting, or the system's). */
    private boolean isDark() {
        return Platform.isDark(this);
    }

    private boolean shownDark;

    private static final String STATE_INSTALLING = "installing";
    private boolean installing;  // the installer runs; its result is awaited

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(STATE_INSTALLING, installing);
    }

    /**
     * After a switch between light and dark: builds the views again with the
     * new theme's colours. The worksheet (and the manual next to it) are
     * kept, and so are Maxima and the input.
     */
    private void rebuildForTheme() {
        String input = editText.getText().toString();
        int cursor = editText.getSelectionStart();
        boolean paneOpen = isPaneOpen();
        WebView paneWeb = null;
        if (paneManual != null) {
            FrameLayout c = findViewById(R.id.manualContainer);
            paneWeb = (WebView) c.getChildAt(0);
            c.removeAllViews();
        }
        ((ViewGroup) webview.getParent()).removeView(webview);

        Platform.edgeToEdge(this); // system bar icons for the new background
        setContentView(R.layout.main);
        Platform.setUpScreen(this, this::onKeyboard);
        updateTitle();
        attachWorksheet();
        setUpInput();
        setUpManualPane();
        setUpResumeBanner();
        if (paneWeb != null) {
            ((FrameLayout) findViewById(R.id.manualContainer)).addView(paneWeb,
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            attachPaneSearch();
            paneManual.setDark(isDark());
            if (paneOpen) {
                findViewById(R.id.manualPane).setVisibility(View.VISIBLE);
                findViewById(R.id.manualDivider).setVisibility(View.VISIBLE);
                buildKeys();
            }
        }
        bracketCloser.quietly(() -> editText.setText(input));
        editText.setSelection(Math.max(0, Math.min(cursor, editText.length())));
        applyInputPreferences();
        updateBusy();
        invalidateOptionsMenu();
        webview.setBackgroundColor(ContextCompat.getColor(this, R.color.sheet_background));
        js("moa.setDark", isDark());
    }

    /** Calls a function of the page with string/number arguments. */
    private void js(String function, Object... args) {
        if (worksheet != null) {
            if (RECORDED.contains(function)) {
                Object[] call = new Object[args.length + 1];
                call[0] = function;
                System.arraycopy(args, 0, call, 1, args.length);
                worksheet.add(call);
            } else if (function.equals("moa.clear")) {
                worksheet.clear();
            }
        }
        StringBuilder sb = new StringBuilder(function).append('(');
        for (int i = 0; i < args.length; i++) {
            if (i > 0) sb.append(',');
            Object a = args[i];
            sb.append(a instanceof Number || a instanceof Boolean || a instanceof JSONArray
                    ? a.toString() : JSONObject.quote(String.valueOf(a)));
        }
        sb.append(')');
        String script = sb.toString();
        if (pageReady) {
            webview.evaluateJavascript(script, null);
        } else {
            pendingJs.add(script);
        }
    }

    private void openExternal(Uri uri) {
        if (!Platform.openLink(this, uri)) {
            Toast.makeText(this, uri.toString(), Toast.LENGTH_LONG).show();
        }
    }

    /** Called by console.js (on a WebView thread). */
    private final class Bridge {
        @JavascriptInterface
        public void reuseInput(final String text) {
            runOnUiThread(() -> setInput(text));
        }

        @JavascriptInterface
        public void promptTapped() {
            runOnUiThread(() -> focusInput());
        }

        @JavascriptInterface
        public void resultTapped(final int index) {
            runOnUiThread(() -> showResultMenu(index));
        }

        @JavascriptInterface
        public void plotTapped(final int index) {
            runOnUiThread(() -> showPlot(index));
        }

        @JavascriptInterface
        public void onHtml(final String html) {
            runOnUiThread(() -> {
                htmlToSave = withConsoleCss(html);
                String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.ROOT)
                        .format(new java.util.Date());
                saveHtmlLauncher.launch("maxima-" + stamp + ".html");
            });
        }

        @JavascriptInterface
        public void onPng(final int requestId, final String dataUrl) {
            runOnUiThread(() -> pngReady(requestId, dataUrl));
        }

        @JavascriptInterface
        public void onPngError(final int requestId, final String error) {
            runOnUiThread(() -> {
                Log.w(TAG, "PNG export failed: " + error);
                Toast.makeText(MaximaOnAndroidActivity.this, R.string.toast_image_failed,
                        Toast.LENGTH_LONG).show();
            });
        }
    }

    // ------------------------------------------------------------ input

    private void setUpInput() {
        editText = findViewById(R.id.editText1);
        // Wraps over several lines (newline key), but the keyboard shows a
        // "send" key that runs the command.
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editText.setHorizontallyScrolling(false);
        editText.setMaxLines(6);
        editText.setRawInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_GO
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) submit();
                return true;
            }
            return false;
        });
        // Hardware keyboard: Enter runs the command, Shift+Enter is a newline;
        // ↑ and ↓ in the first or last line step through the command history;
        // Tab goes to the next argument of a template.
        editText.setOnKeyListener((v, keyCode, event) -> {
            if ((keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
                    && !editText.isPopupShowing() && editText.getLayout() != null) {
                boolean up = keyCode == KeyEvent.KEYCODE_DPAD_UP;
                android.text.Layout layout = editText.getLayout();
                int line = layout.getLineForOffset(Math.max(0, editText.getSelectionEnd()));
                if (line != (up ? 0 : layout.getLineCount() - 1)) return false;
                if (event.getAction() == KeyEvent.ACTION_DOWN && extraKeys != null) {
                    extraKeys.showHistory(up);
                }
                return true;
            }
            // Tab (Shift+Tab): the next (previous) argument of a template
            if (keyCode == KeyEvent.KEYCODE_TAB && FunctionTemplates.hasPlaceholders(editText)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    FunctionTemplates.selectPlaceholder(editText, !event.isShiftPressed());
                }
                return true;
            }
            if (keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) {
                return false;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.isShiftPressed()) {
                    int pos = Math.max(0, editText.getSelectionStart());
                    editText.getText().insert(pos, "\n");
                } else {
                    submit();
                }
            }
            return true;
        });
        editText.setTokenizer(new MaximaTokenizer());
        editText.setAdapter(new CompletionAdapter(
                getResources().getStringArray(R.array.MaximaCompletionList)));
        // a function picked from the suggestions: its template, e.g. "(expr, x)"
        editText.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item != null) insertTemplate(item.toString());
        });

        // A function name selected in the input: "Manual" in the selection
        // menu (Cut, Copy, …) opens its entry.
        editText.setCustomSelectionActionModeCallback(new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                menu.add(Menu.NONE, MENU_SELECTION_HELP, 0, R.string.menu_manual);
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                MenuItem help = menu.findItem(MENU_SELECTION_HELP);
                if (help != null) help.setVisible(selectedName() != null);
                return true;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (item.getItemId() != MENU_SELECTION_HELP) return false;
                String name = selectedName();
                mode.finish();
                if (name != null) showHelp(name);
                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
            }
        });

        enterB = findViewById(R.id.enterB);
        enterB.setOnClickListener(v -> submit());
        TooltipCompat.setTooltipText(enterB, getString(R.string.enter));
        stopB = findViewById(R.id.stopB);
        stopB.setOnClickListener(v -> interruptMaxima());

        bracketCloser = new BracketCloser(editText);
        editText.addTextChangedListener(bracketCloser);
        extraKeys = new ExtraKeys(editText, history, bracketCloser);
        buildKeys();
    }

    /** After the completion of a function name: its arguments (setting). */
    private void insertTemplate(String name) {
        SharedPreferences p = prefs();
        if (!p.getBoolean(PREF_TEMPLATES, true)) return;
        int pos = editText.getSelectionEnd();
        Editable text = editText.getText();
        if (pos < 0 || (pos < text.length() && text.charAt(pos) == '(')) return;
        String args = FunctionTemplates.template(name, FunctionTemplates.signatures(this, name));
        if (args == null) return;
        boolean names = p.getBoolean(PREF_TEMPLATE_NAMES, true);
        bracketCloser.quietly(() -> FunctionTemplates.insert(editText, pos, args, names));
    }

    private void setInput(String text) {
        bracketCloser.quietly(() -> editText.setText(text));
        editText.setSelection(text.length());
        focusInput();
    }

    /** Puts the cursor into the input field and shows the keyboard. */
    private void focusInput() {
        editText.requestFocus();
        if (hasWindowFocus()) {
            WindowCompat.getInsetsController(getWindow(), editText).show(WindowInsetsCompat.Type.ime());
        } else {
            // e.g. coming back from the manual: the keyboard can only be
            // shown once this window has the focus again
            showImeOnFocus = true;
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && showImeOnFocus) {
            showImeOnFocus = false;
            editText.post(() -> WindowCompat.getInsetsController(getWindow(), editText)
                    .show(WindowInsetsCompat.Type.ime()));
        }
    }

    /**
     * Completion suggestions, each with a button that opens the manual entry
     * of the function (if the manual has one).
     */
    private final class CompletionAdapter extends ArrayAdapter<String> {
        CompletionAdapter(String[] items) {
            super(MaximaOnAndroidActivity.this, R.layout.completion_item, android.R.id.text1, items);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = super.getView(position, convertView, parent);
            final String name = getItem(position);
            TextView args = v.findViewById(R.id.completionArgs);
            String[] sigs = name == null ? new String[0]
                    : FunctionTemplates.signatures(MaximaOnAndroidActivity.this, name);
            args.setVisibility(sigs.length > 0 ? View.VISIBLE : View.GONE);
            args.setText(String.join("   ", sigs));
            ImageButton help = v.findViewById(R.id.completionHelp);
            boolean has = name != null && ManualView.hasHelp(MaximaOnAndroidActivity.this, name);
            help.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
            // ImageButton makes itself focusable (whatever the layout says);
            // a focusable child stops the list from taking taps on the row.
            help.setFocusable(false);
            help.setOnClickListener(b -> {
                editText.dismissDropDown();
                showHelp(name);
            });
            return v;
        }
    }

    private void submit() {
        String cmd = editText.getText().toString();
        if (cmd.trim().isEmpty()) return;
        if (!send(cmd)) return;
        hideResumeBanner();
        editText.setText("");
        // ready for the next command (some keyboards close after "send")
        focusInput();
    }

    /**
     * Sends a command to Maxima as if it had been typed (history, worksheet,
     * .wxm export), leaving the input field as it is.
     */
    private boolean send(String cmd) {
        return send(cmd, true);
    }

    private boolean send(String cmd, boolean toHistory) {
        if (session == null || !session.isRunning()) {
            Toast.makeText(this, R.string.toast_not_running, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (toHistory) history.add(cmd);
        cmd = addTerminator(cmd);
        sessionInputs.add(cmd);
        js("moa.input", cmd);
        session.send(cmd);
        updateBusy();
        return true;
    }

    /**
     * Adds ";" unless the input already ends with ";" or "$": "$" for a plot
     * or a command that only prints something and returns done or false.
     * Leading spaces (some keyboards add one) are removed too: Maxima takes
     * "? name" as help only at the start of the input.
     */
    static String addTerminator(String cmd) {
        String t = cmd.trim();
        if (t.isEmpty() || t.endsWith(";") || t.endsWith("$") || t.startsWith(":lisp")) {
            return t;
        }
        return t + (quiet(lastStatement(t)) ? "$" : ";");
    }

    /**
     * A plot (show the plot, not its "done", as wxMaxima does), a loop (unless
     * it returns a value), or print, kill, display, tex, … whose value says
     * nothing new (load and batch: a long file name, cut off on a phone).
     */
    static boolean quiet(String s) {
        if (PLOT_CALL.matcher(s).lookingAt()) return true;
        if (LOOP.matcher(s).lookingAt()) return !RETURN.matcher(s).find();
        java.util.regex.Matcher m = DONE_CALL.matcher(s);
        if (!m.lookingAt()) return false;
        // tex(expr, false) returns the TeX as a string
        return !(m.group(2).equals("tex") && s.matches("(?s).*,\\s*false\\s*\\)\\s*"));
    }

    private static final String LEADING_COMMENTS = "(\\s*/\\*.*?\\*/)*\\s*";
    private static final java.util.regex.Pattern LOOP = java.util.regex.Pattern.compile(
            LEADING_COMMENTS + "(for|while|unless|thru|do)\\b", java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern RETURN =
            java.util.regex.Pattern.compile("\\breturn\\s*\\(");
    private static final java.util.regex.Pattern DONE_CALL = java.util.regex.Pattern.compile(
            LEADING_COMMENTS + "(print|kill|display|disp|declare|remove|grind|tex|example|demo"
                    + "|load|batch|batchload"
                    + "|closefile|printf\\s*\\(\\s*true\\b)\\s*[(,]",
            java.util.regex.Pattern.DOTALL);

    private static final java.util.regex.Pattern PLOT_CALL = java.util.regex.Pattern.compile(
            "(\\s*/\\*.*?\\*/)*\\s*(wx)?(plot2d|plot3d|draw|draw2d|draw3d|drawdf"
                    + "|contour_plot|implicit_plot|julia|mandelbrot"
                    + "|with_slider(_draw(3d)?)?|wxanimate(_draw(3d)?)?"
                    + "|(wx)?(histogram|scatterplot|barsplot|piechart|boxplot|starplot))\\s*\\(",
            java.util.regex.Pattern.DOTALL);

    /** The input after its last ";" or "$" (outside strings and comments). */
    static String lastStatement(String t) {
        int from = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '"') {
                for (i++; i < t.length() && t.charAt(i) != '"'; i++) {
                    if (t.charAt(i) == '\\') i++;
                }
            } else if (c == '/' && i + 1 < t.length() && t.charAt(i + 1) == '*') {
                int end = t.indexOf("*/", i + 2);
                if (end < 0) break;
                i = end + 1;
            } else if (c == ';' || c == '$') {
                from = i + 1;
            }
        }
        return t.substring(from).trim();
    }

    private void updateBusy() {
        boolean busy = session != null && session.isRunning() && session.isBusy();
        stopB.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------ Maxima

    private void startMaxima() {
        stopResuming();
        if (!Platform.maximaExecutable(this).exists()) {
            showStartupError(getString(R.string.error_no_engine));
            return;
        }
        if (session != null) session.stop(); // never two Maxima processes
        started = false;
        startupText.setLength(0);
        js("moa.newSession"); // labels of earlier results (%o3) are void now
        session = new MaximaSession(this, this);
        try {
            session.start();
        } catch (IOException e) {
            Log.e(TAG, "Could not start Maxima", e);
            session = null;
            showStartupError(getString(R.string.error_start, e.toString()));
            return;
        }
        updateBusy();
    }

    private void restartMaxima() {
        if (session != null) session.stop();
        session = null;
        js("moa.text", "\n" + getString(R.string.restarting) + "\n");
        startMaxima();
    }

    private void interruptMaxima() {
        stopResuming();
        if (session == null || !session.interrupt()) {
            Toast.makeText(this, R.string.toast_cannot_interrupt, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onText(String text) {
        if (!started) {
            startupText.append(text); // shown at the first prompt
            return;
        }
        js("moa.text", text);
    }

    @Override
    public void onResult(String label, String tex, String text) {
        js("moa.result", label, tex, text);
    }

    /** describe(name) or "? name": open the manual there. */
    @Override
    public void onHelp(String topic) {
        // running the previous worksheet again: its "? name" lines were read then
        if (resuming) return;
        showHelp(topic);
    }

    @Override
    public void onPrompt(String prompt) {
        // a question left open (the computation was interrupted)
        if (loadDialog != null) {
            AlertDialog d = loadDialog;
            loadDialog = null;
            d.dismiss();
        }
        if (!started) {
            started = true;
            writeStartupLog();
            // The start-up message (init.lisp), in small print, without the
            // messages about loading the start-up file and ECL modules. All
            // at once: a line may come in two parts.
            String text = startupText.toString().replaceAll(
                    "(?m)^(;;; Loading .*|loadfile: loading .*init\\.lisp\\.?"
                    + "|read and interpret .*init\\.lisp)\\n?", "");
            if (!text.isEmpty()) js("moa.note", text);
        }
        js("moa.prompt", prompt);
        updateBusy();
        if (resuming) {
            sendNextResumed();
        } else {
            // a command is done: keep the worksheet also if the app is ended
            // without going to the background first (a crash, force stop)
            worksheet.saveAsync(getFilesDir());
        }
    }

    @Override
    public void onExit(Integer exitCode) {
        updateBusy();
        if (session != null && session.quitRequested()) {
            worksheet.saveAsync(getFilesDir());
            finishAndRemoveTask();
            return;
        }
        if (isFinishing() || isDestroyed()) return;
        String msg = started
                ? getString(R.string.error_stopped, String.valueOf(exitCode))
                : getString(R.string.error_startup_exit, String.valueOf(exitCode),
                tail(startupText.toString(), 1500));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.startup_error_title)
                .setMessage(msg)
                .setPositiveButton(R.string.dialog_restart, (d, w) -> restartMaxima())
                .setNeutralButton(R.string.dialog_debug_info, (d, w) -> copyDebugInfo(msg))
                .setNegativeButton(R.string.menu_quit, (d, w) -> finish())
                .show();
    }

    private static String tail(String s, int n) {
        return s.length() > n ? s.substring(s.length() - n) : s;
    }

    private void writeStartupLog() {
        try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), Platform.STARTUP_LOG))) {
            out.write(startupText.toString().getBytes("UTF-8"));
        } catch (IOException e) {
            Log.w(TAG, "could not write start-up log", e);
        }
    }

    private void showStartupError(final String message) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.startup_error_title)
                .setMessage(message)
                .setPositiveButton(R.string.dialog_debug_info, (d, w) -> copyDebugInfo(message))
                .setNegativeButton(R.string.menu_quit, (d, w) -> finish())
                .setCancelable(false)
                .show();
    }

    private void copyDebugInfo(String note) {
        ImageExport.copyText(this, "Maxima debug info", Platform.debugInfo(this, note));
        Toast.makeText(this, R.string.toast_debug_info_copied, Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------ plots

    /** A plot was made: show it in the worksheet. */
    @Override
    public void onPlot(File svg, String dataUrl) {
        worksheet.add("plot", svg.getName());
        plots.add(svg);
        js("moa.plot", plots.size() - 1, dataUrl == null ? "" : dataUrl,
                getString(R.string.plot_too_large), getString(R.string.plot_removed));
        deleteOldPlots(MAX_PLOT_FILES);
    }

    /** An animation (with_slider_draw, ...): its frames with a slider. */
    @Override
    public void onAnimation(String variable, double fps, List<String> values,
                            List<File> svgs, List<String> dataUrls) {
        JSONArray names = new JSONArray();
        for (File f : svgs) names.put(f.getName());
        worksheet.add("animation", variable, fps, new JSONArray(values), names);
        int first = plots.size();
        plots.addAll(svgs);
        JSONArray urls = new JSONArray();
        for (String u : dataUrls) urls.put(u == null ? "" : u);
        js("moa.animation", first, urls, new JSONArray(values), variable, fps,
                getString(R.string.plot_too_large), getString(R.string.plot_removed),
                getString(R.string.anim_play), getString(R.string.anim_pause));
        deleteOldPlots(MAX_PLOT_FILES);
    }

    /**
     * The command calls a function of a package that Maxima has not loaded
     * (init.lisp): load it? Maxima waits for the answer, then runs the
     * command.
     */
    @Override
    public void onLoadQuestion(String function, String pkg) {
        if (session == null) return;
        final MaximaSession asked = session;
        final boolean[] answered = {false};
        java.util.function.Consumer<Boolean> answer = load -> {
            if (answered[0]) return;
            answered[0] = true;
            loadDialog = null;
            if (load) {
                js("moa.note", "load(" + pkg + ")\n");
                // so that the exported .wxm file works in wxMaxima too
                sessionInputs.add(Math.max(0, sessionInputs.size() - 1), "load(" + pkg + ")$");
            }
            asked.answerLoad(load);
        };
        if (resuming) { // it was loaded in the previous run
            answer.accept(true);
            return;
        }
        loadDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.load_package_title, pkg))
                .setMessage(function.equals(pkg)
                        ? getString(R.string.load_package_message_same, pkg)
                        : getString(R.string.load_package_message, function, pkg))
                .setPositiveButton(R.string.load_package_yes, (d, w) -> answer.accept(true))
                .setNegativeButton(R.string.load_package_no, (d, w) -> answer.accept(false))
                .setOnCancelListener(d -> answer.accept(false))
                .show();
    }

    /**
     * Files kept next to a plot (init.lisp): the gnuplot script of a 3D
     * plot, which can be turned, and its data.
     */
    private static final String[] PLOT_COMPANIONS = {".gnuplot", ".data"};

    /** The plot (an SVG file name) that a file in plots/ belongs to. */
    private static String plotOf(String name) {
        for (String ext : PLOT_COMPANIONS) {
            if (name.endsWith(".svg" + ext)) return name.substring(0, name.length() - ext.length());
        }
        return name;
    }

    /** Deletes the plot files except those named (with their companions). */
    private void deleteUnusedPlots(java.util.Set<String> keep) {
        File[] files = new File(getFilesDir(), "plots").listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!keep.contains(plotOf(f.getName()))) f.delete();
        }
    }

    /** The banner offering to continue the previous worksheet. */
    private void setUpResumeBanner() {
        View banner = findViewById(R.id.resumeBanner);
        if (!resumeOffered) {
            banner.setVisibility(View.GONE);
            return;
        }
        int n = previous.inputs().size();
        ((TextView) findViewById(R.id.resumeText)).setText(
                getResources().getQuantityString(R.plurals.resume_text, n, n));
        findViewById(R.id.resumeB).setOnClickListener(v -> resumePrevious());
        findViewById(R.id.resumeClose).setOnClickListener(v -> hideResumeBanner());
        banner.setVisibility(View.VISIBLE);
    }

    private void hideResumeBanner() {
        if (!resumeOffered) return;
        resumeOffered = false;
        findViewById(R.id.resumeBanner).setVisibility(View.GONE);
    }

    /**
     * Runs the commands of the previous worksheet again, one at each prompt,
     * so that its variables and functions are defined again.
     */
    private void resumePrevious() {
        hideResumeBanner();
        resumeQueue.clear();
        resumeQueue.addAll(previous.inputs());
        resuming = true;
        if (started && session != null && session.isRunning() && !session.isBusy()) {
            sendNextResumed();
        } // else at the next prompt
    }

    private void sendNextResumed() {
        if (resumeQueue.isEmpty()) {
            resuming = false;
            return;
        }
        if (!send(resumeQueue.remove(0), false)) stopResuming();
    }

    private void stopResuming() {
        resumeQueue.clear();
        resuming = false;
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Android may end the app while it is in the background
        if (worksheet != null && !isFinishing()) worksheet.saveAsync(getFilesDir());
    }

    /**
     * Keeps the newest {@code keep} plot files (the worksheet has its own
     * copies; only "open the plot" needs the file).
     */
    private void deleteOldPlots(int keep) {
        File[] files = new File(getFilesDir(), "plots").listFiles(
                (dir, name) -> name.endsWith(".svg"));
        if (files == null || files.length <= keep) return;
        java.util.Arrays.sort(files, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
        for (int i = 0; i < files.length - keep; i++) {
            files[i].delete();
            for (String ext : PLOT_COMPANIONS) new File(files[i].getPath() + ext).delete();
        }
    }

    /** Opens plot number n (zoom, copy, share, save). */
    private void showPlot(int n) {
        File svg = n >= 0 && n < plots.size() ? plots.get(n) : null;
        if (svg == null || !svg.exists()) {
            Toast.makeText(this, svg == null ? R.string.toast_no_graph : R.string.toast_plot_gone,
                    Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, HTMLActivity.class);
        intent.putExtra(HTMLActivity.EXTRA_PLOT, svg.getAbsolutePath());
        startActivity(intent);
    }

    // ------------------------------------------------------------ results

    private void showResultMenu(final int index) {
        webview.evaluateJavascript("moa.resultData(" + index + ")", json -> {
            final String tex;
            final String text;
            final String ref;
            try {
                // evaluateJavascript returns a JSON-encoded string
                Object v = new org.json.JSONTokener(json).nextValue();
                if (!(v instanceof String)) return;
                Object data = new org.json.JSONTokener((String) v).nextValue();
                if (!(data instanceof JSONObject)) return;
                JSONObject o = (JSONObject) data;
                tex = o.optString("tex");
                text = o.optString("text");
                // Commands refer to the result by its label (%o3), unless
                // Maxima was restarted since: then by its text.
                String label = o.optString("label");
                ref = !label.isEmpty() && o.optBoolean("current") ? label : text;
            } catch (JSONException e) {
                return;
            }
            if (text.isEmpty()) return;
            js("moa.select", index);
            final String title = text.length() > 80 ? text.substring(0, 77) + "…" : text;
            final boolean[] submenu = {false};
            new MenuList()
                    .submenu(getString(R.string.result_simplify), () -> {
                        submenu[0] = true;
                        showSimplifyMenu(index, title, ref);
                    })
                    .item(getString(R.string.result_plot), null, () -> plotResult(ref, text))
                    .divider()
                    .item(getString(R.string.result_insert), null, () -> insertAtCursor(text))
                    .item(getString(R.string.result_copy_text), null,
                            () -> ImageExport.copyText(this, "Maxima", text))
                    .item(getString(R.string.result_copy_latex), null,
                            () -> ImageExport.copyText(this, "LaTeX", tex))
                    .item(getString(R.string.result_copy_image), null, () -> requestPng(index, "copy"))
                    .item(getString(R.string.result_share_image), null, () -> requestPng(index, "share"))
                    .item(getString(R.string.result_save_image), null, () -> requestPng(index, "save"))
                    .show(this, title, d -> {
                        if (!submenu[0]) js("moa.select", -1);
                    });
        });
    }

    /**
     * Open: a script or .wxm file, run with batch(); or, once Session › Save
     * was used, the saved session (srestore).
     */
    private void showOpenMenu() {
        boolean saved = new File(getFilesDir(), "saveddata").isFile();
        int n = previous.inputs().size();
        if (!saved && n == 0) {
            openScriptLauncher.launch(new String[]{"*/*"});
            return;
        }
        MenuList m = new MenuList().item(getString(R.string.open_file), null,
                () -> openScriptLauncher.launch(new String[]{"*/*"}));
        if (n > 0) {
            m.item(getString(R.string.open_previous), String.valueOf(n), this::resumePrevious);
        }
        if (saved) {
            m.item(getString(R.string.open_saved_session), "srestore()",
                    () -> runCommand("srestore();"));
        }
        m.show(this, getString(R.string.menu_open), null);
    }

    /** The Export button: the worksheet as .wxm, as a web page, or printed. */
    private void showExportMenu() {
        new MenuList()
                .item(getString(R.string.menu_session_export), null, this::exportWxm)
                .item(getString(R.string.menu_session_export_html), null,
                        () -> js("moa.exportHtml", getString(R.string.app_name)))
                .item(getString(R.string.menu_print), null, this::printWorksheet)
                .show(this, getString(R.string.menu_export), null);
    }

    /** Simplifications of a result (ratsimp, factor, …), run at once. */
    private void showSimplifyMenu(int index, String title, String ref) {
        MenuList m = new MenuList();
        for (Object[] s : MathTemplates.SIMPLIFY) {
            String fn = (String) s[1];
            m.item(getString((Integer) s[0]), fn, () -> send(fn + "(" + ref + ")"));
        }
        js("moa.select", index);
        m.show(this, title, d -> js("moa.select", -1));
    }

    /**
     * Plots a result over -5…5: with no or one variable with plot2d, with
     * two with plot3d, made at once. With more variables (or a list, which
     * plot3d would take as a parametric surface) the command goes into the
     * input, where the variables can be chosen. Of an equation a = b, b is
     * plotted.
     */
    private void plotResult(String ref, String text) {
        String expr = ref, plotted = text;
        boolean list = text.startsWith("[") && text.endsWith("]");
        int rhs = MathTemplates.equationRight(text);
        if (rhs >= 0) {
            expr = "rhs(" + ref + ")";
            plotted = text.substring(rhs);
        } else if (list) {
            // e.g. solve's [y = x + 1, y = 2 - x]: plot the right-hand sides
            StringBuilder sides = new StringBuilder();
            boolean equations = true;
            for (String e : FunctionTemplates.arguments("(" + text.substring(1, text.length() - 1) + ")")) {
                int r = MathTemplates.equationRight(e);
                if (r < 0) equations = false;
                else sides.append(e.substring(r)).append(' ');
            }
            if (equations && sides.length() > 0) {
                expr = "map(rhs, " + ref + ")";
                plotted = sides.toString();
            }
        }
        List<String> vars = MathTemplates.variables(plotted);
        String x = vars.isEmpty() ? "x" : vars.get(0);
        if (vars.size() <= 1) {
            send("plot2d(" + expr + ", [" + x + ", -5, 5])");
            return;
        }
        String cmd = "plot3d(" + expr + ", [‹" + x + "›, ‹-5›, ‹5›], [‹" + vars.get(1) + "›, ‹-5›, ‹5›])";
        if (vars.size() == 2 && !list) send(unmark(cmd)); else editCommand(cmd);
    }

    private static String unmark(String template) {
        return template.replace("‹", "").replace("›", "");
    }

    /**
     * Puts a command into the input for changes before sending. What was
     * typed there goes into the history (a keyboard's ↑ brings it back).
     */
    private void editCommand(String template) {
        String old = editText.getText().toString();
        if (!old.trim().isEmpty()) history.add(old);
        bracketCloser.quietly(() -> FunctionTemplates.insertMarked(
                editText, 0, editText.length(), template, null));
        focusInput();
        Toast.makeText(this, R.string.result_plot_edit, Toast.LENGTH_LONG).show();
    }

    /** The app bar's Σ button: templates for plots, calculus, equations. */
    private void showTemplates() {
        MenuList m = new MenuList();
        for (MathTemplates.Section s : MathTemplates.TEMPLATES) {
            m.header(getString(s.title));
            for (MathTemplates.Entry e : s.entries) {
                m.item(getString(e.title), e.hint(), () -> insertMathTemplate(e.template));
            }
        }
        m.show(this, null, null);
    }

    /** Inserts a template at the cursor; selected text becomes its "expr". */
    private void insertMathTemplate(String template) {
        int a = editText.getSelectionStart(), b = editText.getSelectionEnd();
        int start = Math.max(0, Math.min(a, b)), end = Math.max(0, Math.max(a, b));
        String fill = editText.getText().subSequence(start, end).toString();
        bracketCloser.quietly(() -> FunctionTemplates.insertMarked(editText, start, end, template, fill));
        focusInput();
    }

    private void insertAtCursor(String text) {
        int start = Math.max(0, Math.min(editText.getSelectionStart(), editText.getSelectionEnd()));
        int end = Math.max(0, Math.max(editText.getSelectionStart(), editText.getSelectionEnd()));
        bracketCloser.quietly(() -> editText.getText().replace(start, end, text));
        editText.setSelection(start + text.length());
        editText.requestFocus();
    }

    private void requestPng(int index, String action) {
        pendingPngRequest = nextPngRequest++;
        pendingPngAction = action;
        js("moa.renderPng", index, pendingPngRequest, 3);
    }

    private void pngReady(int requestId, String dataUrl) {
        if (requestId != pendingPngRequest) return;
        byte[] png = ImageExport.decodeDataUrl(dataUrl);
        if (png == null) {
            Toast.makeText(this, R.string.toast_image_failed, Toast.LENGTH_LONG).show();
            return;
        }
        String name = ImageExport.fileName("maxima-formula");
        switch (pendingPngAction) {
            case "copy":
                ImageExport.copyImage(this, png, name);
                break;
            case "share":
                ImageExport.shareImage(this, png, name);
                break;
            default:
                pngToSave = png;
                savePngLauncher.launch(name);
                break;
        }
    }

    // ------------------------------------------------------------ examples

    /** Takes the "(%i1) cmd ... (%o1) ..." text of a manual example. */
    private void copyExample(String example) {
        List<String> cmds = new ArrayList<>();
        for (String part : example.split("\\(%i\\d+\\)")) {
            String cmd = part;
            int o = cmd.indexOf("(%o");
            if (o >= 0) cmd = cmd.substring(0, o);
            cmd = cmd.trim().replaceAll("\\s*\\n\\s*", " ");
            int semi = Math.max(cmd.lastIndexOf(';'), cmd.lastIndexOf('$'));
            if (semi > 0) cmd = cmd.substring(0, semi + 1);
            if (!cmd.isEmpty()) cmds.add(cmd);
        }
        if (cmds.isEmpty()) return;
        exampleCommands = cmds.toArray(new String[0]);
        exampleIndex = 0;
        nextExample();
    }

    private void nextExample() {
        if (exampleCommands == null) {
            Toast.makeText(this, R.string.toast_no_example, Toast.LENGTH_SHORT).show();
            return;
        }
        setInput(exampleCommands[exampleIndex]);
        exampleIndex++;
        if (exampleIndex == exampleCommands.length) {
            exampleCommands = null;
            Toast.makeText(this, R.string.toast_last_example, Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------ scripts

    private void loadScript(Uri uri) {
        String name = displayName(uri);
        if (name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(".wxmx")) {
            new MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.wxmx_not_supported)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        // a plain name in maxima-user/ (no "..", no hidden files)
        if (name == null || !name.matches("[A-Za-z0-9_-][A-Za-z0-9._-]*")) name = "script.mac";
        File dir = new File(getFilesDir(), "maxima-user");
        dir.mkdirs();
        File target = new File(dir, name);
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(target)) {
            if (in == null) throw new IOException("cannot open " + uri);
            byte[] buf = new byte[64 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > SCRIPT_MAX_SIZE) {
                    Toast.makeText(this, R.string.script_file_too_large, Toast.LENGTH_LONG).show();
                    target.delete();
                    return;
                }
                out.write(buf, 0, n);
            }
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "loading script failed", e);
            Toast.makeText(this, R.string.error_loading_script_file, Toast.LENGTH_LONG).show();
            return;
        }
        setInput("batch(\"" + target.getAbsolutePath() + "\")$");
    }

    /**
     * The commands of this session as a wxMaxima document (.wxm): one input
     * cell per command. wxMaxima opens it, and batch() (Open) runs it.
     */
    static String wxm(List<String> inputs) {
        String created = "Created with Maxima on Android " + BuildConfig.VERSION_NAME;
        StringBuilder sb = new StringBuilder();
        sb.append("/* [wxMaxima batch file version 1] [ DO NOT EDIT BY HAND! ]*/\n");
        sb.append("/* [ ").append(created).append(" ] */\n");
        for (String in : inputs) {
            sb.append("\n/* [wxMaxima: input   start ] */\n");
            sb.append(in.replace("\r", "")).append('\n');
            sb.append("/* [wxMaxima: input   end   ] */\n\n");
        }
        sb.append("\n/* Old versions of Maxima abort on loading files that end in a comment. */\n");
        sb.append('"').append(created).append("\"$\n");
        return sb.toString();
    }

    private void exportWxm() {
        if (sessionInputs.isEmpty()) {
            Toast.makeText(this, R.string.toast_nothing_to_export, Toast.LENGTH_SHORT).show();
            return;
        }
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.ROOT)
                .format(new java.util.Date());
        saveWxmLauncher.launch("maxima-" + stamp + ".wxm");
    }

    /**
     * The exported page with the worksheet's style sheet (console.css) in
     * place of the marker moa.exportHtml leaves: the page cannot read it.
     */
    private String withConsoleCss(String html) {
        String marker = "/*@CONSOLE_CSS@*/";
        int at = html.indexOf(marker);
        if (at < 0) return html;
        try (java.io.InputStream in = getAssets().open("console.css")) {
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
            String css = buf.toString("UTF-8").replace("</", "<\\/");
            return html.substring(0, at) + css + html.substring(at + marker.length());
        } catch (IOException e) {
            Log.w(TAG, "console.css", e);
            return html;
        }
    }

    private void writeHtml(Uri uri) {
        if (htmlToSave == null) {
            // e.g. Android ended the app while the file picker was open
            ImageExport.deleteDocument(this, uri);
            Toast.makeText(this, R.string.toast_export_failed, Toast.LENGTH_LONG).show();
            return;
        }
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("cannot open " + uri);
            out.write(htmlToSave.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this, R.string.toast_exported, Toast.LENGTH_SHORT).show();
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "export failed", e);
            Toast.makeText(this, R.string.toast_export_failed, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Prints the worksheet, or saves it as PDF (Android's print dialog). It
     * is printed in the light colours, as images are exported.
     */
    private void printWorksheet() {
        android.print.PrintManager pm = (android.print.PrintManager) getSystemService(PRINT_SERVICE);
        if (pm == null) return;
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.ROOT)
                .format(new java.util.Date());
        String name = "maxima-" + stamp;
        final android.print.PrintDocumentAdapter inner = webview.createPrintDocumentAdapter(name);
        final boolean dark = isDark();
        if (dark) js("moa.setDark", false);
        android.print.PrintDocumentAdapter adapter = new android.print.PrintDocumentAdapter() {
            @Override
            public void onStart() {
                inner.onStart();
            }

            @Override
            public void onLayout(android.print.PrintAttributes oldAttributes,
                                 android.print.PrintAttributes newAttributes,
                                 android.os.CancellationSignal cancellationSignal,
                                 LayoutResultCallback callback, Bundle extras) {
                inner.onLayout(oldAttributes, withPageMargins(newAttributes),
                        cancellationSignal, callback, extras);
            }

            @Override
            public void onWrite(android.print.PageRange[] pages,
                                android.os.ParcelFileDescriptor destination,
                                android.os.CancellationSignal cancellationSignal,
                                WriteResultCallback callback) {
                inner.onWrite(pages, destination, cancellationSignal, callback);
            }

            @Override
            public void onFinish() {
                inner.onFinish();
                if (dark) js("moa.setDark", isDark());
            }
        };
        pm.print(name, adapter, new android.print.PrintAttributes.Builder().build());
    }

    /** Smallest page margin when printing or saving as PDF: 400 mils, about 1 cm. */
    private static final int PRINT_MARGIN_MILS = 400;

    /**
     * The print attributes with page margins of at least about 1 cm, so that
     * the pages print on most printers ("Save as PDF" asks for none). The
     * WebView lays out its pages within these margins; a printer that needs
     * larger margins keeps them.
     */
    private static android.print.PrintAttributes withPageMargins(android.print.PrintAttributes a) {
        android.print.PrintAttributes.Builder b = new android.print.PrintAttributes.Builder();
        if (a.getMediaSize() != null) b.setMediaSize(a.getMediaSize());
        if (a.getResolution() != null) b.setResolution(a.getResolution());
        if (a.getColorMode() != 0) b.setColorMode(a.getColorMode());
        if (a.getDuplexMode() != 0) b.setDuplexMode(a.getDuplexMode());
        android.print.PrintAttributes.Margins m = a.getMinMargins();
        if (m == null) m = android.print.PrintAttributes.Margins.NO_MARGINS;
        b.setMinMargins(new android.print.PrintAttributes.Margins(
                Math.max(m.getLeftMils(), PRINT_MARGIN_MILS),
                Math.max(m.getTopMils(), PRINT_MARGIN_MILS),
                Math.max(m.getRightMils(), PRINT_MARGIN_MILS),
                Math.max(m.getBottomMils(), PRINT_MARGIN_MILS)));
        return b.build();
    }

    /** Writes the session's commands as a .wxm file; false if that failed. */
    private boolean writeWxm(Uri uri) {
        if (sessionInputs.isEmpty()) {
            // e.g. Android ended the app while the file picker was open
            ImageExport.deleteDocument(this, uri);
            Toast.makeText(this, R.string.toast_nothing_to_export, Toast.LENGTH_LONG).show();
            return false;
        }
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("cannot open " + uri);
            out.write(wxm(sessionInputs).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this, R.string.toast_exported, Toast.LENGTH_SHORT).show();
            return true;
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "export failed", e);
            Toast.makeText(this, R.string.toast_export_failed, Toast.LENGTH_LONG).show();
            return false;
        }
    }

    /**
     * New worksheet: offers to save the commands of this one first (as a
     * .wxm file), then clears the worksheet and starts Maxima afresh.
     */
    private void newWorksheet() {
        if (sessionInputs.isEmpty()) {
            startNewWorksheet();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.menu_new_worksheet)
                .setMessage(R.string.new_worksheet_message)
                .setPositiveButton(R.string.new_worksheet_save, (d, w) -> {
                    newWorksheetAfterSave = true;
                    exportWxm();
                })
                .setNegativeButton(R.string.new_worksheet_discard, (d, w) -> startNewWorksheet())
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }

    private void startNewWorksheet() {
        js("moa.clear");
        sessionInputs.clear();
        plots.clear();
        deleteOldPlots(0);
        if (session != null) session.stop();
        session = null;
        startMaxima();
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    // ------------------------------------------------------------ settings

    @Override
    protected void onResume() {
        super.onResume();
        applyInputPreferences();
        if (pageReady) applyDisplayPreferences();
    }

    private SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(this);
    }

    private static int intPref(SharedPreferences p, String key, int def) {
        try {
            return Integer.parseInt(p.getString(key, String.valueOf(def)));
        } catch (NumberFormatException | ClassCastException e) {
            return def;
        }
    }

    private void applyInputPreferences() {
        SharedPreferences p = prefs();
        editText.setTextSize(intPref(p, "fontSize1", 18));
        editText.setThreshold(p.getBoolean("auto_completion_check_box_pref", true) ? 2 : 1000);
        bracketCloser.setEnabled(p.getBoolean("auto_close_brackets", true));
        updateExtraKeys();
        // the manual pane is closed if the setting no longer puts it here
        if (isPaneOpen() && !isWide()) closeManualPane();
    }

    /** Called when the on-screen keyboard opens or closes. */
    private void onKeyboard(boolean shown) {
        keyboardShown = shown;
        updateExtraKeys();
        // On screens of little height (phones in landscape) the keyboard
        // leaves no room for the worksheet: no app bar while it is open.
        View toolbar = findViewById(R.id.toolbar);
        int visibility = shown && getResources().getConfiguration().screenHeightDp < 480
                ? View.GONE : View.VISIBLE;
        if (toolbar != null && toolbar.getVisibility() != visibility) {
            toolbar.setVisibility(visibility);
            // status bar icons: light on the app bar, dark on a light worksheet
            new androidx.core.view.WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView())
                    .setAppearanceLightStatusBars(visibility == View.GONE && !isDark());
        }
    }

    /**
     * The extra keys are shown while typing: when the on-screen keyboard is
     * open, or always with a hardware keyboard (which never opens it).
     */
    private void updateExtraKeys() {
        View keys = findViewById(R.id.extraKeys);
        if (keys == null) return;
        boolean hardware = getResources().getConfiguration().hardKeyboardHidden
                == Configuration.HARDKEYBOARDHIDDEN_NO;
        boolean show = prefs().getBoolean("extra_keys", true) && (keyboardShown || hardware);
        int visibility = show ? View.VISIBLE : View.GONE;
        if (keys.getVisibility() != visibility) keys.setVisibility(visibility);
    }

    private void applyDisplayPreferences() {
        SharedPreferences p = prefs();
        int size = intPref(p, "fontSize2", 18);
        // Formulas look larger than plain text of the same size (TeX fonts),
        // so they get a smaller size than the setting's number.
        js("moa.setMathSize", Math.max(10, Math.round(size * 0.85f)));
        js("moa.setTextSize", Math.max(10, Math.round(size * 0.85f)));
        js("moa.setPlotWidth", intPref(p, "plot_size", 640));
    }

    // ------------------------------------------------------------ menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu, menu);
        // New worksheet, Export, Templates, Manual and Settings: icon with a small
        // label underneath (the short title if there is one), not on narrow
        // screens nor in the low app bar of phones in landscape
        Configuration conf = getResources().getConfiguration();
        boolean labels = conf.screenWidthDp >= 340 && conf.screenHeightDp >= 480;
        for (int id : new int[]{R.id.new_worksheet, R.id.export, R.id.templates, R.id.man, R.id.preference}) {
            final MenuItem item = menu.findItem(id);
            View v = item.getActionView();
            if (v == null) continue;
            ((ImageView) v.findViewById(R.id.actionIcon)).setImageDrawable(item.getIcon());
            TextView label = v.findViewById(R.id.actionLabel);
            label.setText(item.getTitleCondensed() != null ? item.getTitleCondensed() : item.getTitle());
            label.setVisibility(labels ? View.VISIBLE : View.GONE);
            v.setContentDescription(item.getTitle());
            TooltipCompat.setTooltipText(v, item.getTitle());
            v.setOnClickListener(x -> onOptionsItemSelected(item));
        }
        return true;
    }

    /**
     * The logo at the start of the app bar, which leaves room for the
     * buttons; the longer title beside it when the app bar has room for it.
     */
    private void updateTitle() {
        ActionBar bar = getSupportActionBar();
        if (bar == null) return;
        bar.setLogo(R.drawable.ic_logo);
        bar.setDisplayShowHomeEnabled(true);
        bar.setDisplayUseLogoEnabled(true);
        Toolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) {
            toolbar.setLogoDescription(R.string.title_main);
            toolbar.setTitleMarginStart(Math.round(12 * getResources().getDisplayMetrics().density));
        }
        bar.setTitle(R.string.title_main_long);
        bar.setDisplayShowTitleEnabled(getResources().getConfiguration().screenWidthDp >= 600);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem interrupt = menu.findItem(R.id.interrupt);
        if (interrupt != null) interrupt.setEnabled(session != null && session.isBusy());
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.about) {
            Intent intent = new Intent(this, HTMLActivity.class);
            intent.putExtra("url", "file:///android_asset/About_MoA/index.html");
            startActivity(intent);
        } else if (id == R.id.preference) {
            startActivity(new Intent(this, MoAPreferenceActivity.class));
        } else if (id == R.id.templates) {
            showTemplates();
        } else if (id == R.id.graph) {
            showPlot(plots.size() - 1);
        } else if (id == R.id.quit) {
            quit();
        } else if (id == R.id.nextexample) {
            nextExample();
        } else if (id == R.id.man) {
            if (isPaneOpen()) {
                closeManualPane();
            } else {
                showManual(null);
            }
        } else if (id == R.id.save) {
            runCommand("ssave();");
        } else if (id == R.id.playback) {
            runCommand("playback();");
        } else if (id == R.id.new_worksheet) {
            newWorksheet();
        } else if (id == R.id.export) {
            showExportMenu();
        } else if (id == R.id.open) {
            showOpenMenu();
        } else if (id == R.id.clear) {
            js("moa.clear");
        } else if (id == R.id.interrupt) {
            interruptMaxima();
        } else if (id == R.id.restart) {
            new MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.confirm_restart)
                    .setPositiveButton(R.string.dialog_restart, (d, w) -> restartMaxima())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else if (id == R.id.debuginfo) {
            copyDebugInfo(null);
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    private void runCommand(String cmd) {
        setInput(cmd);
        submit();
    }

    // ------------------------------------------------------------ manual

    /**
     * The manual is shown next to the worksheet, or else in ManualActivity.
     * Setting "manual_beside": auto (default) when the window is large enough
     * (tablets, large foldables, desktop windows; not phones in landscape,
     * which are too low); wide when it is at least 600 dp wide (also phones
     * in landscape); never.
     */
    private boolean isWide() {
        Configuration c = getResources().getConfiguration();
        switch (prefs().getString("manual_beside", "auto")) {
            case "never":
                return false;
            case "wide":
                return c.screenWidthDp >= 600;
            default:
                return c.screenWidthDp >= 840 && c.screenHeightDp >= 480;
        }
    }

    /** (Re)builds the extra keys for the width of the worksheet column. */
    private void buildKeys() {
        int width = getResources().getConfiguration().screenWidthDp;
        if (isPaneOpen()) width /= 2;
        extraKeys.build(findViewById(R.id.mainKeys), findViewById(R.id.moreKeys),
                findViewById(R.id.moreKeysRow), width);
    }

    private boolean isPaneOpen() {
        return findViewById(R.id.manualPane).getVisibility() == View.VISIBLE;
    }

    private void setUpManualPane() {
        findViewById(R.id.paneContents).setOnClickListener(v -> paneManual.contents());
        findViewById(R.id.paneSmaller).setOnClickListener(v -> paneManual.zoom(false));
        findViewById(R.id.paneBigger).setOnClickListener(v -> paneManual.zoom(true));
        findViewById(R.id.paneClose).setOnClickListener(v -> closeManualPane());
        for (int id : new int[]{R.id.paneContents, R.id.paneSmaller, R.id.paneBigger, R.id.paneClose}) {
            View v = findViewById(id);
            TooltipCompat.setTooltipText(v, v.getContentDescription());
        }
    }

    /** Shows the manual: the given page, or (url null) the last page read. */
    private void showManual(String url) {
        if (ManualView.manualUrl(this) == null) {
            // this build has no bundled manual
            openExternal(Uri.parse(ManualView.ONLINE_MANUAL));
            return;
        }
        if (isWide()) {
            if (paneManual == null) {
                WebView w = new WebView(this);
                ((FrameLayout) findViewById(R.id.manualContainer)).addView(w,
                        new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT));
                paneManual = new ManualView(this, w, this::copyExample);
                paneManual.setOnRendererGone(() -> {
                    closeManualPane();
                    ((FrameLayout) findViewById(R.id.manualContainer)).removeAllViews();
                    paneManual.destroy();
                    paneManual = null;
                });
                paneManual.setDark(isDark());
                attachPaneSearch();
            }
            findViewById(R.id.manualPane).setVisibility(View.VISIBLE);
            findViewById(R.id.manualDivider).setVisibility(View.VISIBLE);
            buildKeys();
            paneManual.startVisit(url);
        } else {
            // ManualActivity stays alive behind the worksheet, so switching
            // back and forth keeps the place in the manual.
            Intent intent = new Intent(this, ManualActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            if (url != null) intent.putExtra("url", url);
            startActivity(intent);
        }
    }

    /** The search field in the manual pane's header. */
    private void attachPaneSearch() {
        final SearchView search = findViewById(R.id.paneSearch);
        final View title = findViewById(R.id.paneTitle);
        paneManual.attachSearch(search);
        search.setOnSearchClickListener(v -> title.setVisibility(View.GONE));
        search.setOnCloseListener(() -> {
            title.setVisibility(View.VISIBLE);
            if (paneManual != null) paneManual.clearFind();
            return false;
        });
    }

    private void closeManualPane() {
        findViewById(R.id.manualPane).setVisibility(View.GONE);
        findViewById(R.id.manualDivider).setVisibility(View.GONE);
        buildKeys();
        focusInput();
    }

    /** The name selected in the input if the manual has an entry for it, else null. */
    private String selectedName() {
        int start = Math.min(editText.getSelectionStart(), editText.getSelectionEnd());
        int end = Math.max(editText.getSelectionStart(), editText.getSelectionEnd());
        if (start < 0 || end <= start) return null;
        String name = editText.getText().subSequence(start, end).toString().trim();
        if (!name.matches("[%A-Za-z_][%A-Za-z_0-9]*")) return null;
        return ManualView.hasHelp(this, name) ? name : null;
    }

    /** Opens the manual at a function or variable. */
    private void showHelp(String name) {
        if (ManualView.manualUrl(this) == null) {
            openExternal(Uri.parse(ManualView.ONLINE_MANUAL));
            return;
        }
        String url = ManualView.helpUrl(this, name);
        if (url == null) {
            Toast.makeText(this, getString(R.string.toast_no_help, name), Toast.LENGTH_SHORT).show();
            return;
        }
        showManual(url);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (isDark() != shownDark) {
            // light/dark switched (setting or system): new colours, same session
            shownDark = isDark();
            rebuildForTheme();
        }
        // e.g. a foldable was folded or the window made narrow
        if (isPaneOpen() && !isWide()) closeManualPane();
        updateTitle();
        invalidateOptionsMenu(); // labels under the app bar icons
        buildKeys();             // more keys fit in the first row when wide
        updateExtraKeys();       // a hardware keyboard attached or removed
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // an example tapped in ManualActivity
        String example = intent.getStringExtra(ManualActivity.EXTRA_EXAMPLE);
        if (example != null) copyExample(example);
    }

    private void quit() {
        worksheet.saveAsync(getFilesDir());
        if (session != null && session.isRunning()) {
            session.send("quit();");
            // in case Maxima does not react
            webview.postDelayed(() -> {
                if (!isFinishing()) finishAndRemoveTask();
            }, 1500);
        } else {
            finishAndRemoveTask();
        }
    }

    @Override
    protected void onDestroy() {
        // Do not leave a Maxima process behind.
        if (session != null) session.stop();
        if (paneManual != null) paneManual.destroy();
        webview.removeJavascriptInterface("MOA");
        webview.destroy();
        super.onDestroy();
    }
}
