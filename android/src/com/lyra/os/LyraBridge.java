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

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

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
            if ("toast".equals(m)) return ok("\"已显示提示\"");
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

    // ---------- 返回封装 ----------

    private static String ok(String dataJson) {
        return "{\"ok\":true,\"data\":" + dataJson + "}";
    }

    private static String err(String msg) {
        return "{\"ok\":false,\"error\":" + JSONObject.quote(msg == null ? "unknown" : msg) + "}";
    }
}
