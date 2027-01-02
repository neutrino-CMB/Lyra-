package com.lyra.os;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Zorv 式「设备工具域」的安卓侧实现。
 * JS 侧统一入口：window.LyraNative.call(method, argsJson) -> JSON 字符串
 */
public class LyraBridge {

    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private static final String CH_ID = "lyra_default";

    public LyraBridge(Context ctx, android.webkit.WebView web) {
        this.ctx = ctx;
    }

    @JavascriptInterface
    public String call(String method, String argsJson) {
        String m = method == null ? "" : method;
        try {
            JSONObject a;
            if (argsJson == null || argsJson.trim().isEmpty()) a = new JSONObject();
            else a = new JSONObject(argsJson);

            if ("info".equals(m)) return ok(info());
            if ("battery".equals(m)) return ok(battery());
            if ("notify".equals(m)) return notify(a);
            if ("share".equals(m)) return share(a);
            if ("clipboard".equals(m)) return clipboard(a);
            if ("open_url".equals(m)) return openUrl(a);
            if ("save_file".equals(m)) return saveFile(a);
            if ("vibrate".equals(m)) return vibrate(a);
            if ("toast".equals(m)) return toastNow(a);
            if ("http_start".equals(m)) return httpStart(a);
            if ("http_poll".equals(m)) return httpPoll(a);
            if ("http_abort".equals(m)) return httpAbort(a);
            if ("haptic".equals(m)) return vibrate(a);
            if ("list_apps".equals(m)) return listApps();
            if ("term_exec".equals(m)) return err("term disabled by platform");
            if ("note_write".equals(m)) return BridgeAgentExt.noteWrite(ctx,a);
            if ("note_list".equals(m)) return BridgeAgentExt.noteList(ctx,a);
            if ("note_read".equals(m)) return BridgeAgentExt.noteRead(ctx,a);
            if ("note_delete".equals(m)) return BridgeAgentExt.noteDelete(ctx,a);
            if ("browser_open".equals(m)) return BridgeAgentExt.browserOpen(ctx,a);
            if ("browser_eval".equals(m)) return BridgeAgentExt.browserEval(a);
            if ("browser_read".equals(m)) return BridgeAgentExt.browserRead(a);
            if ("browser_close".equals(m)) return BridgeAgentExt.browserClose(a);
            if ("sched_notify".equals(m)) return BridgeAgentExt.schedNotify(ctx,a);
            if ("ota_write".equals(m)) return otaWrite(a);
            if ("ota_clear".equals(m)) return otaClear();
            if ("ota_status".equals(m)) return otaStatus();
            return err("未知设备方法: " + m);
        } catch (Throwable t) {
            return err(String.valueOf(t.getMessage()));
        }
    }

    // ---------- 工具实现 ----------

    private String info() {
        try {
            JSONObject o = new JSONObject();
            o.put("platform", "android");
            o.put("brand", Build.BRAND);
            o.put("model", Build.MODEL);
            o.put("device", Build.DEVICE);
            o.put("sdkInt", Build.VERSION.SDK_INT);
            o.put("release", Build.VERSION.RELEASE);
            o.put("manufacturer", Build.MANUFACTURER);
            o.put("app", "Lyra OS");
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    private String battery() {
        try {
            IntentFilterShim f = new IntentFilterShim();
            Intent it = ctx.registerReceiver(null, f.filter);
            if (it == null) return "\"未知\"";
            int level = it.getIntExtra("level", -1);
            int scale = it.getIntExtra("scale", 100);
            int status = it.getIntExtra("status", -1);
            int pct = (level < 0 || scale <= 0) ? -1 : (int) (level * 100L / scale);
            boolean charging = status == 2 || status == 5;
            return "{\"percent\":" + pct + ",\"charging\":" + charging + "}";
        } catch (Throwable t) {
            return "\"未知\"";
        }
    }

    /** 仅为了拿到 ACTION_BATTERY_CHANGED 的 IntentFilter */
    private static final class IntentFilterShim {
        final android.content.IntentFilter filter =
                new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    }

    private String notify(JSONObject a) {
        final String title = a.optString("title", "Lyra");
        final String body = a.optString("body", "");
        if (body.isEmpty()) return err("body 不能为空");
        final NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return err("系统通知服务不可用");
        ui.post(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 26) {
                        NotificationChannel ch = new NotificationChannel(CH_ID, "Lyra 提醒", NotificationManager.IMPORTANCE_HIGH);
                        nm.createNotificationChannel(ch);
                    }
                    Intent open = new Intent(ctx, MainActivity.class);
                    open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    PendingIntent pi = PendingIntent.getActivity(ctx, 0, open,
                            Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
                    Notification.Builder b;
                    if (Build.VERSION.SDK_INT >= 26) {
                        b = new Notification.Builder(ctx, CH_ID);
                    } else {
                        b = new Notification.Builder(ctx);
                    }
                    b.setSmallIcon(R.drawable.ic_stat_lyra)
                     .setContentTitle(title)
                     .setContentText(body)
                     .setStyle(new Notification.BigTextStyle().bigText(body))
                     .setAutoCancel(true)
                     .setContentIntent(pi);
                    nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
                } catch (Throwable t) {
                    // 静默失败，避免崩溃
                }
        });
        return ok("\"已发送通知\"");
    }

    private String share(JSONObject a) {
        final String text = a.optString("text", "");
        if (text.isEmpty()) return err("text 不能为空");
        ui.post(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(Intent.createChooser(i, "分享到").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable ignored) {
                }
        });
        return ok("\"已打开分享面板\"");
    }

    private String clipboard(JSONObject a) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return err("剪贴板服务不可用");
            String action = a.optString("action", "read");
            if ("write".equals(action)) {
                final String text = a.optString("text", "");
                ui.post(() -> {
                    try {
                        cm.setPrimaryClip(ClipData.newPlainText("lyra", text));
                    } catch (Throwable ignored) { }
                });
                return ok("\"已写入剪贴板\"");
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return ok("\"\"");
            CharSequence cs = clip.getItemAt(0).coerceToText(ctx);
            return ok(JSONObject.quote(cs == null ? "" : cs.toString()));
        } catch (Throwable t) {
            return err("读剪贴板失败: " + t.getMessage());
        }
    }

    private String openUrl(JSONObject a) {
        final String url = a.optString("url", "").trim();
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return err("只支持 http/https 链接");
        ui.post(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                } catch (Throwable ignored) {
                }
        });
        return ok("\"已用浏览器打开\"");
    }

    private String saveFile(JSONObject a) {
        try {
            String name = a.optString("name", "lyra-" + System.currentTimeMillis() + ".txt");
            name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            if (name.isEmpty()) name = "lyra.txt";
            String content = a.optString("content", "");
            byte[] data = content.getBytes(StandardCharsets.UTF_8);

            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) return err("无法在下载目录创建文件");
                OutputStream os = ctx.getContentResolver().openOutputStream(uri);
                if (os == null) return err("无法写入下载目录");
                os.write(data);
                os.flush();
                os.close();
                cv.clear();
                cv.put(MediaStore.Downloads.IS_PENDING, 0);
                ctx.getContentResolver().update(uri, cv, null, null);
                return ok(JSONObject.quote("Download/" + name));
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, name);
                FileOutputStream fos = new FileOutputStream(f);
                fos.write(data);
                fos.flush();
                fos.close();
                return ok(JSONObject.quote(f.getAbsolutePath()));
            }
        } catch (Throwable t) {
            return err("保存失败: " + t.getMessage());
        }
    }

    private String vibrate(JSONObject a) {
        final long ms = Math.max(10, Math.min(2000, a.optLong("ms", 120)));
        ui.post(() -> {
                try {
                    Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
                    if (v == null) return;
                    if (Build.VERSION.SDK_INT >= 26) {
                        v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
                    } else {
                        v.vibrate(ms);
                    }
                } catch (Throwable ignored) {
                }
        });
        return ok("\"已震动\"");
    }

    // ---------- v6.2 · 原生 HTTP 通道（绕过 WebView CORS，模型 API 直连的关键） ----------

    private static final class HttpJob {
        volatile int status = 0;
        volatile boolean done = false;
        volatile String error = null;
        final StringBuffer buf = new StringBuffer();
        volatile HttpURLConnection conn = null;
        volatile boolean aborted = false;
    }

    private final ConcurrentHashMap<String, HttpJob> jobs = new ConcurrentHashMap<String, HttpJob>();

    private String httpStart(JSONObject a) {
        try {
            final String id = a.optString("id", "");
            if (id.isEmpty()) return err("id 不能为空");
            final String method = a.optString("method", "GET").toUpperCase();
            final String url = a.optString("url", "");
            if (url.isEmpty()) return err("url 不能为空");
            final String headersJson = a.optString("headers", "{}");
            final String body = a.isNull("body") ? null : a.optString("body", null);
            final HttpJob job = new HttpJob();
            jobs.put(id, job);
            Thread t = new Thread(() -> runHttp(job, method, url, headersJson, body), "lyra-http-" + id);
            t.setDaemon(true);
            t.start();
            return ok("true");
        } catch (Throwable t) {
            return err("http_start 失败: " + t.getMessage());
        }
    }

    private void runHttp(HttpJob job, String method, String url, String headersJson, String body) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(url);
            c = (HttpURLConnection) u.openConnection();
            job.conn = c;
            c.setRequestMethod(method);
            c.setConnectTimeout(20000);
            c.setReadTimeout(180000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept-Charset", "utf-8");
            try {
                JSONObject h = new JSONObject(headersJson == null ? "{}" : headersJson);
                java.util.Iterator<String> it = h.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    String v = h.optString(k, "");
                    if (k == null || k.isEmpty()) continue;
                    if ("content-length".equalsIgnoreCase(k)) continue;
                    c.setRequestProperty(k, v);
                }
            } catch (Throwable ignored) { }
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                c.setDoOutput(true);
                byte[] data = (body == null ? "" : body).getBytes(StandardCharsets.UTF_8);
                if (c.getRequestProperty("Content-Type") == null) {
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                }
                OutputStream os = c.getOutputStream();
                os.write(data);
                os.flush();
                os.close();
            }
            int code = c.getResponseCode();
            job.status = code;
            InputStream in = null;
            try {
                in = (code >= 400) ? c.getErrorStream() : c.getInputStream();
            } catch (Throwable e) {
                in = c.getErrorStream();
            }
            if (in != null) {
                BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                char[] chunk = new char[2048];
                int n;
                while ((n = br.read(chunk)) > 0) {
                    if (job.aborted) break;
                    synchronized (job.buf) { job.buf.append(chunk, 0, n); }
                }
                br.close();
            }
        } catch (Throwable t) {
            if (!job.aborted) job.error = String.valueOf(t.getMessage());
        } finally {
            job.done = true;
            try { if (c != null) c.disconnect(); } catch (Throwable ignored) { }
        }
    }

    private String httpPoll(JSONObject a) {
        try {
            String id = a.optString("id", "");
            HttpJob job = jobs.get(id);
            if (job == null) return err("会话不存在: " + id);
            String chunk;
            synchronized (job.buf) {
                chunk = job.buf.toString();
                job.buf.setLength(0);
            }
            JSONObject o = new JSONObject();
            o.put("done", job.done);
            o.put("status", job.status);
            o.put("chunk", chunk);
            if (job.error != null) o.put("error", job.error);
            if (job.done) jobs.remove(id);
            return ok(o.toString());
        } catch (Throwable t) {
            return err("http_poll 失败: " + t.getMessage());
        }
    }

    private String httpAbort(JSONObject a) {
        try {
            String id = a.optString("id", "");
            HttpJob job = jobs.remove(id);
            if (job == null) return ok("\"already\"");
            job.aborted = true;
            job.done = true;
            try { if (job.conn != null) job.conn.disconnect(); } catch (Throwable ignored) { }
            return ok("\"aborted\"");
        } catch (Throwable t) {
            return err("http_abort 失败: " + t.getMessage());
        }
    }

    // ---------- v6.2 · 额外环境工具 ----------

    private String toastNow(JSONObject a) {
        final String text = a.optString("text", "Lyra");
        ui.post(() -> {
                try { android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) { }
        });
        return ok("\"已显示提示\"");
    }

    private String listApps() {
        try {
            // 仅返回系统能解析到的「可启动应用」数量与少量示例，不读隐私数据
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            java.util.List<android.content.pm.ResolveInfo> list = pm.queryIntentActivities(main, 0);
            JSONObject o = new JSONObject();
            o.put("count", list == null ? 0 : list.size());
            org.json.JSONArray arr = new org.json.JSONArray();
            if (list != null) {
                int n = Math.min(list.size(), 30);
                for (int i = 0; i < n; i++) {
                    arr.put(list.get(i).loadLabel(pm).toString());
                }
            }
            o.put("sample", arr);
            return ok(o.toString());
        } catch (Throwable t) {
            return err("list_apps 失败: " + t.getMessage());
        }
    }

    // ---------- 返回封装 ----------

    private static String ok(String dataJson) {
        return "{\"ok\":true,\"data\":" + dataJson + "}";
    }

    private static String err(String msg) {
        return "{\"ok\":false,\"error\":" + JSONObject.quote(msg == null ? "unknown" : msg) + "}";
    }

    // ---------- v18 OTA：App 内自更新 ----------

    private String otaWrite(org.json.JSONObject a) {
        try {
            String html = a.optString("html", "");
            if (html.trim().isEmpty() || html.indexOf("</html>") < 0) return err("内容无效，拒绝写入");
            java.io.File dir = new java.io.File(ctx.getFilesDir(), "update");
            if (!dir.exists()) dir.mkdirs();
            java.io.File f = new java.io.File(dir, "index.html");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
            fo.write(html.getBytes("UTF-8"));
            fo.close();
            return ok("{"written":" + f.length() + "}");
        } catch (Throwable t) { return err(String.valueOf(t.getMessage())); }
    }

    private String otaClear() {
        try {
            java.io.File dir = new java.io.File(ctx.getFilesDir(), "update");
            java.io.File[] fs = dir.listFiles();
            if (fs != null) for (java.io.File f : fs) f.delete();
            return ok("{"cleared":true}");
        } catch (Throwable t) { return err(String.valueOf(t.getMessage())); }
    }

    private String otaStatus() {
        try {
            java.io.File f = new java.io.File(ctx.getFilesDir(), "update/index.html");
            return ok("{\"ota\":" + f.exists() + ",\"size\":" + f.length() + "}");
        } catch (Throwable t) { return err(String.valueOf(t.getMessage())); }
    }
}
