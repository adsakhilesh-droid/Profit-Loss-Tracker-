package com.tradetracker.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Hosts the Trade Tracker web app (index.html, bundled in assets) in a WebView.
 * Everything is stored on the phone in WebView localStorage.
 *
 * The web app was written for a browser, so a few browser features are bridged:
 *  - file pickers (restore backup, CSV import)  -> Android file chooser
 *  - downloads (CSV / JSON backup export)       -> Android "Save to..." dialog
 *  - tax report window + print                  -> Android print dialog (Save as PDF)
 */
public class MainActivity extends Activity {
    private static final String HOME = "file:///android_asset/index.html";
    private static final int REQ_PICK_FILE = 1;
    private static final int REQ_SAVE_FILE = 2;

    private WebView web;
    private ValueCallback<Uri[]> pendingChooser;
    private byte[] pendingSave;
    private WebView printView; // kept alive until printing has started

    // Replaces the browser-only pieces of the web app once the page has loaded.
    private static final String BRIDGE_JS =
            "(function(){if(window.__androidBridged)return;window.__androidBridged=true;" +
            "window.download=function(n,t,x){AndroidApp.saveFile(String(n),String(t||''),String(x))};" +
            "window.open=function(u){" +
            " if(u&&u!=='about:blank'){AndroidApp.openUrl(String(u));return null}" +
            " var buf='';var w={document:{write:function(s){buf+=s},writeln:function(s){buf+=s+'\\n'},close:function(){AndroidApp.printHtml(buf)},open:function(){}}," +
            "  close:function(){},focus:function(){},print:function(){}};return w};" +
            "})();";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);   // all your trades live in localStorage
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);     // needed for file:///android_asset
        s.setAllowContentAccess(true);  // needed to read picked files
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setSaveFormData(false);
        s.setSupportMultipleWindows(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (u != null && u.toString().startsWith("file:///android_asset/")) return false;
                openExternal(u);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(BRIDGE_JS, null);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            // alert / confirm / prompt use WebView's built-in dialogs (not overridden).
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pendingChooser != null) pendingChooser.onReceiveValue(null);
                pendingChooser = callback;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*"); // CSV/JSON mime types vary by phone; the app validates the file itself
                try {
                    startActivityForResult(i, REQ_PICK_FILE);
                } catch (Exception e) {
                    pendingChooser = null;
                    callback.onReceiveValue(null);
                    toast("No file picker available");
                    return false;
                }
                return true;
            }
        });

        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        setContentView(web);
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(HOME);
    }

    /* ---------------- JavaScript bridge ---------------- */
    private class Bridge {
        @JavascriptInterface
        public void saveFile(String name, String mime, String text) {
            runOnUiThread(() -> {
                pendingSave = text.getBytes(StandardCharsets.UTF_8);
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                String m = mime == null ? "" : mime.split(";")[0].trim();
                i.setType(m.isEmpty() ? "application/octet-stream" : m);
                i.putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, REQ_SAVE_FILE);
                } catch (Exception e) {
                    pendingSave = null;
                    toast("Could not open the save dialog");
                }
            });
        }

        @JavascriptInterface
        public void printHtml(String html) {
            runOnUiThread(() -> printDocument(html));
        }

        @JavascriptInterface
        public void openUrl(String url) {
            runOnUiThread(() -> openExternal(Uri.parse(url)));
        }
    }

    private void printDocument(String html) {
        final WebView pv = new WebView(this);
        printView = pv;
        pv.getSettings().setJavaScriptEnabled(false);
        pv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                String job = "Trade Tracker tax report";
                PrintDocumentAdapter adapter = view.createPrintDocumentAdapter(job);
                pm.print(job, adapter, new PrintAttributes.Builder()
                        .setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
            }
        });
        pv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
    }

    private void openExternal(Uri u) {
        if (u == null) return;
        String sch = u.getScheme();
        if (!"https".equals(sch) && !"http".equals(sch) && !"mailto".equals(sch)) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_FILE) {
            if (pendingChooser != null) {
                Uri u = (resultCode == RESULT_OK && data != null) ? data.getData() : null;
                pendingChooser.onReceiveValue(u == null ? null : new Uri[]{u});
                pendingChooser = null;
            }
        } else if (requestCode == REQ_SAVE_FILE) {
            byte[] bytes = pendingSave;
            pendingSave = null;
            if (resultCode != RESULT_OK || data == null || data.getData() == null || bytes == null) return;
            try (OutputStream os = getContentResolver().openOutputStream(data.getData(), "wt")) {
                if (os == null) throw new Exception("no stream");
                os.write(bytes);
                toast("Saved");
            } catch (Exception e) {
                toast("Could not save the file");
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
