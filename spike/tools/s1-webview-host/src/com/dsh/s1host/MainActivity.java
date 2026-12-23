package com.dsh.s1host;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Message;
import android.util.Log;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Minimal S-1 WebView host: one full-window WebView pointed at a URL passed in
 * the "url" string extra (default http://10.0.2.2:8787/index.html).
 *
 * Every WebView setting below is explicit so the evidence can state the exact
 * host configuration. Console messages, page errors, HTTP errors and title
 * changes are mirrored to logcat with tag "S1HOST". Remote debugging is on so
 * the Chromium DevTools Protocol socket can capture the full console/network.
 */
public class MainActivity extends Activity {
    static final String TAG = "S1HOST";
    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String url = getIntent() != null ? getIntent().getStringExtra("url") : null;
        if (url == null || url.isEmpty()) url = "http://10.0.2.2:8787/index.html";

        WebView.setWebContentsDebuggingEnabled(true);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(false);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        // Default WebView UA is left untouched; evidence reads it back via CDP.

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String u, Bitmap favicon) {
                Log.i(TAG, "onPageStarted " + u);
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                Log.i(TAG, "onPageFinished " + u + " title=" + view.getTitle()
                        + " ua=" + view.getSettings().getUserAgentString());
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                Log.e(TAG, "onReceivedError " + req.getUrl() + " code=" + err.getErrorCode()
                        + " desc=" + err.getDescription() + " mainFrame=" + req.isForMainFrame());
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest req, WebResourceResponse resp) {
                Log.e(TAG, "onReceivedHttpError " + req.getUrl() + " status=" + resp.getStatusCode()
                        + " reason=" + resp.getReasonPhrase() + " mainFrame=" + req.isForMainFrame());
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                Log.e(TAG, "onReceivedSslError " + error.getUrl() + " -> cancel");
                handler.cancel();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return false;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                Log.i(TAG, "CONSOLE level=" + cm.messageLevel() + " source=" + cm.sourceId()
                        + ":" + cm.lineNumber() + " message=" + cm.message());
                return true;
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                Log.i(TAG, "TITLE " + title);
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                return false;
            }
        });

        web.setBackgroundColor(0xFFFFFFFF);
        setContentView(web, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Log.i(TAG, "S1HOST onCreate loadUrl=" + url);
        web.loadUrl(url);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
