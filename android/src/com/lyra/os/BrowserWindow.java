package com.lyra.os;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Zorv 式「AI 浏览器小窗」：原生 WebView 独立窗口。
 * 由 LyraBridge.browser_open 拉起，供 TA 用 browser_read / browser_eval 操作。
 */
public class BrowserWindow extends Activity {

    private static volatile WebView wv;
    private static volatile BrowserWindow inst;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        inst = this;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0A0F1E);

        TextView bar = new TextView(this);
        bar.setText("◈ TA 的浏览小窗  ·  点右上角 ✕ 关闭");
        bar.setTextColor(0xFF4FD9FF);
        bar.setTextSize(12);
        bar.setPadding(16, 12, 16, 12);
        bar.setBackgroundColor(0xFF101627);
        bar.setOnClickListener(v -> close());
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        wv = new WebView(this);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " LyraBrowser/1.0");
        wv.setWebViewClient(new WebViewClient());
        root.addView(wv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        String u = getIntent() == null ? null : getIntent().getStringExtra("url");
        if (u != null && !u.isEmpty()) wv.loadUrl(u);
    }

    @Override
    protected void onDestroy() {
        if (wv != null) { try { wv.destroy(); } catch (Throwable ignored) {} wv = null; }
        inst = null;
        super.onDestroy();
    }

    /** 供 LyraBridge 同步调用：在 UI 线程 evaluateJavascript，等待结果（最多 wait+2500ms）。 */
    public static String eval(final String js, final int waitMs) {
        final WebView w = wv;
        if (w == null) return "（浏览小窗还没打开，先 browser_open）";
        final String[] res = new String[]{null};
        final Object lock = new Object();
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                w.evaluateJavascript(js, value -> {
                    synchronized (lock) { res[0] = value; lock.notify(); }
                });
            } catch (Throwable t) {
                synchronized (lock) { res[0] = "执行失败：" + t.getMessage(); lock.notify(); }
            }
        });
        try {
            synchronized (lock) { lock.wait(Math.max(500, waitMs) + 2500L); }
        } catch (Throwable ignored) {}
        String raw = res[0];
        if (raw == null) return "（页面还在加载，稍后重试）";
        // evaluateJavascript 返回 JSON 字面量：字符串会带引号，剥掉
        if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            try { return new org.json.JSONObject("{\"v\":" + raw + "}").optString("v"); } catch (Throwable ignored) {}
        }
        return raw;
    }

    public static void close() {
        final BrowserWindow a = inst;
        if (a != null) new Handler(Looper.getMainLooper()).post(() -> { try { a.finish(); } catch (Throwable ignored) {} });
    }
}
