package com.lyra.os;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.InputStream;

public class MainActivity extends Activity {

    /** 用虚拟 https 源提供 assets，避免 file:// 的跨域限制，localStorage 也能正常用 */
    private static final String HOST = "lyra.local";
    private static final int REQ_FILE = 1001;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        if (Build.VERSION.SDK_INT >= 21) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }

        web.setWebChromeClient(new LyraChrome());

        web.setWebViewClient(new LyraClient());

        web.addJavascriptInterface(new LyraBridge(this, web), "LyraNative");

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        web.loadUrl("https://" + HOST + "/index.html");
    }

    private static String mimeOf(String p) {
        String q = p.toLowerCase();
        if (q.endsWith(".html") || q.endsWith(".htm")) return "text/html";
        if (q.endsWith(".js") || q.endsWith(".mjs")) return "application/javascript";
        if (q.endsWith(".css")) return "text/css";
        if (q.endsWith(".json")) return "application/json";
        if (q.endsWith(".svg")) return "image/svg+xml";
        if (q.endsWith(".png")) return "image/png";
        if (q.endsWith(".jpg") || q.endsWith(".jpeg")) return "image/jpeg";
        if (q.endsWith(".webp")) return "image/webp";
        if (q.endsWith(".woff2")) return "font/woff2";
        if (q.endsWith(".ttf")) return "font/ttf";
        return "application/octet-stream";
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            Uri[] res = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    res = new Uri[n];
                    for (int k = 0; k < n; k++) res[k] = data.getClipData().getItemAt(k).getUri();
                } else if (data.getData() != null) {
                    res = new Uri[]{data.getData()};
                }
            }
            if (fileCallback != null) fileCallback.onReceiveValue(res);
            fileCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.removeJavascriptInterface("LyraNative");
            web.destroy();
        }
        super.onDestroy();
    }

    /** 命名内部类：匿名类会让 d8 8.2.2 在解析 EnclosingMethod 时崩掉 */
    private class LyraClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (u != null && HOST.equals(u.getHost())) {
                String path = u.getPath();
                if (path == null || path.isEmpty() || "/".equals(path)) path = "/index.html";
                if (path.startsWith("/")) path = path.substring(1);
                /* v18 OTA：私有目录 update/ 优先（App 内自更新，无需重装 APK） */
                try {
                    java.io.File uf = new java.io.File(getFilesDir(), "update/" + path);
                    if (uf.exists() && uf.length() > 0 && path.endsWith(".html")) {
                        java.io.FileInputStream fin = new java.io.FileInputStream(uf);
                        WebResourceResponse rsp = new WebResourceResponse(mimeOf(path), "utf-8", fin);
                        java.util.Map<String, String> hd = new java.util.HashMap<String, String>();
                        hd.put("Cache-Control", "no-store");
                        rsp.setResponseHeaders(hd);
                        return rsp;
                    }
                } catch (Throwable te) { }
                try {
                    InputStream in = getAssets().open(path);
                    return new WebResourceResponse(mimeOf(path), "utf-8", in);
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
                }
            }
            return null;
        }
    }

    /**
     * 没实现 onShowFileChooser 的话，网页里 <input type="file">（换头像 / 换背景 / 上传图片）
     * 点了完全没反应——WebView 默认不会弹选择器。这里把选择器接上。
     */
    private class LyraChrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(null);
                fileCallback = null;
            }
            fileCallback = cb;
            try {
                Intent i = params.createIntent();
                if (i == null) {
                    fileCallback = null;
                    return false;
                }
                startActivityForResult(Intent.createChooser(i, "选择文件"), REQ_FILE);
                return true;
            } catch (Throwable t) {
                fileCallback = null;
                return false;
            }
        }
    }
}
