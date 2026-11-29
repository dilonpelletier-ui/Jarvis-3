package com.jarvis.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.HttpAuthHandler;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.FrameLayout;
import android.widget.Toast;

/** Jarvis: opens your Jarvis server (the Cloudflare link) full screen like an app. */
public class MainActivity extends Activity {
    private WebView web;
    private ProgressBar bar;
    private SharedPreferences prefs;
    private ValueCallback<Uri[]> filePicker;
    private boolean dialogOpen = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("jarvis", MODE_PRIVATE);

        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.getProgressDrawable().setColorFilter(0xFFF97316, android.graphics.PorterDuff.Mode.SRC_IN);
        root.addView(bar, new FrameLayout.LayoutParams(-1, 8));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);

        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView v, String url, Bitmap icon) { bar.setVisibility(View.VISIBLE); }
            @Override public void onPageFinished(WebView v, String url) { bar.setVisibility(View.GONE); }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String base = Uri.parse(prefs.getString("url", "")).getHost();
                if (base != null && base.equals(u.getHost())) return false;   // stay inside Jarvis
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;                                                  // other sites open in the phone's browser
            }

            @Override public void onReceivedHttpAuthRequest(WebView v, HttpAuthHandler h, String host, String realm) {
                String pass = prefs.getString("pass", "");
                if (!pass.isEmpty() && !prefs.getBoolean("authTried", false)) {
                    prefs.edit().putBoolean("authTried", true).apply();
                    h.proceed(prefs.getString("name", "guest"), pass);
                } else {
                    prefs.edit().putBoolean("authTried", false).apply();
                    h.cancel();
                    Toast.makeText(MainActivity.this, "Wrong password", Toast.LENGTH_LONG).show();
                    askForLink();
                }
            }

            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, android.webkit.WebResourceResponse e) {
                if (r.isForMainFrame() && e.getStatusCode() >= 500) askForLink();   // tunnel is down or the link changed
            }

            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) {
                    v.loadData("<html><body style='font-family:sans-serif;text-align:center;padding:40px;color:#444'>"
                            + "<h2>Can't reach Jarvis</h2><p>Jarvis may be offline, or the link changed.</p></body></html>", "text/html", "utf-8");
                    askForLink();
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { bar.setProgress(p); }

            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (filePicker != null) filePicker.onReceiveValue(null);
                filePicker = cb;
                try { startActivityForResult(p.createIntent(), 7); }
                catch (Exception e) { filePicker = null; return false; }
                return true;
            }
        });

        web.setDownloadListener((url, ua, disposition, mime, len) -> {
            try {
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                String name = URLUtil.guessFileName(url, disposition, mime);
                r.setMimeType(mime);
                r.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url));
                r.addRequestHeader("User-Agent", ua);
                String pass = prefs.getString("pass", "");
                if (!pass.isEmpty()) {
                    String cred = prefs.getString("name", "guest") + ":" + pass;
                    r.addRequestHeader("Authorization", "Basic " + Base64.encodeToString(cred.getBytes(), Base64.NO_WRAP));
                }
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Could not download the file", Toast.LENGTH_LONG).show();
            }
        });

        if (b != null) web.restoreState(b);
        else start(getIntent());
    }

    private void start(Intent i) {
        boolean change = i != null && false;
        if (change || prefs.getString("url", "").isEmpty()) askForLink();
        else web.loadUrl(prefs.getString("url", ""));
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); start(i); }

    private void askForLink() {
        if (dialogOpen) return;
        dialogOpen = true;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        EditText link = field("Jarvis link (https://...trycloudflare.com)", prefs.getString("url", ""), InputType.TYPE_TEXT_VARIATION_URI);
        EditText name = field("Your name", prefs.getString("name", ""), InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText pass = field("Password", prefs.getString("pass", ""), InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(link); box.addView(name); box.addView(pass);

        new AlertDialog.Builder(this)
                .setTitle("Connect to Jarvis")
                .setMessage("Paste the link from the \"Jarvis is now online\" email.")
                .setView(box)
                .setCancelable(!prefs.getString("url", "").isEmpty())
                .setPositiveButton("Connect", (d, w) -> {
                    String u = link.getText().toString().trim();
                    if (!u.isEmpty() && !u.startsWith("http")) u = "https://" + u;
                    prefs.edit().putString("url", u)
                            .putString("name", name.getText().toString().trim().isEmpty() ? "guest" : name.getText().toString().trim())
                            .putString("pass", pass.getText().toString())
                            .putBoolean("authTried", false).apply();
                    CookieManager.getInstance().removeAllCookies(null);
                    if (!u.isEmpty()) web.loadUrl(u);
                })
                .setOnDismissListener(d -> dialogOpen = false)
                .show();
    }

    private EditText field(String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | type);
        e.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == 7 && filePicker != null) {
            filePicker.onReceiveValue(android.webkit.WebChromeClient.FileChooserParams.parseResult(res, data));
            filePicker = null;
        } else super.onActivityResult(req, res, data);
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
