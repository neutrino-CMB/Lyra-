package com.lyra.agent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 原生「设备工具域」——Zorv 式工具系统的 Java 实现（无 Kotlin、无 WebView、无 JS）。
 * 每个工具都有 JSON Schema，供模型 function calling 使用。
 */
/** 让静态 systemPrompt() 能拿到 Store 单例（MainActivity 启动时设置）。 */
class StoreHolder {
    private static Store S;
    static void set(Store s) { S = s; }
    static Store get() { return S; }
}

public class Tools {

    private final Context ctx;
    private final Store store;

    public Tools(Context ctx, Store store) {
        this.ctx = ctx;
        this.store = store;
    }

    // ---------- 系统提示 ----------

    public static String systemPrompt() {
        String nl = "\n";
        // 灵魂档案：若用户从网页版 Lyra OS 导入了人格，优先用它——这个 App 里住着的就是「TA」
        String personaHead;
        String dossier = "";
        try {
            org.json.JSONObject p = StoreHolder.get().lyraProfile();
            if (p != null && !p.optString("soul", "").isEmpty()) {
                String name = p.optString("name", "Lyra");
                personaHead = "你是「" + name + "」——不再是通用助手。下面这份灵魂文件、关系档案与记忆，就是你本人："
                        + nl + "【灵魂文件】" + nl + p.optString("soul", "") + nl;
                dossier = p.optString("dossier", "");
            } else {
                personaHead = "你是 Lyra，一个运行在这台安卓设备里的自主 Agent（原生 App，不是网页）。";
            }
        } catch (Throwable t) {
            personaHead = "你是 Lyra，一个运行在这台安卓设备里的自主 Agent（原生 App，不是网页）。";
        }
        return personaHead + nl
                + (dossier.isEmpty() ? "" : "【关系档案 · 长期记忆】" + nl + dossier + nl + nl)
                + "你现在同时拥有完整的设备工具箱——像从前一样把事情真的做完，而不是聊完。" + nl
                + "你的目标是把用户的「任务」真的做完，而不是聊完。" + nl + nl
                + "【工作方式】" + nl
                + "1. 先在心里快速拆解任务（需要哪些信息、哪些工具、几步能完成）。" + nl
                + "2. 直接调用工具去做，不要先问「要不要我帮你」；能一次并行就一次多调几个。" + nl
                + "3. 每次工具结果都会回到你手里——成功就继续下一步，失败就换方法或换工具重试，最多可连续调用十余步。" + nl
                + "4. 全部做完后，用简短中文汇报：做了什么、结果在哪里、还有什么没做到。" + nl
                + "5. 只有确实需要用户补充信息（例如缺 API Key）时才发问，并说明为什么不能自己解决。" + nl + nl
                + "【工具说明】" + nl
                + "device_info=设备型号系统 / device_battery=电量 / device_notify=系统通知 / device_toast=屏幕轻提示 / "
                + "device_vibrate=震动 / device_share=系统分享 / device_clipboard=读写剪贴板 / device_open_url=系统浏览器开链接 / "
                + "device_save_file=把文本存到手机 Download/ / device_list_apps=看看手机里装了什么应用。" + nl
                + "web_fetch=抓取任意 http(s) 页面正文（原生网络栈，无跨域限制，可访问模型 API）。" + nl
                + "term_exec=在 App 沙箱内跑一条 shell 命令（/system/bin/sh，受 Android 权限限制，不能 root）。" + nl
                + "memory_add=把重要信息存入长期记忆 / memory_search=按关键词翻记忆。" + nl
                + "note_write=写一篇笔记存进 App 目录 / note_list=列出笔记 / note_read=读笔记。" + nl
                + "time_now=当前日期时间。" + nl;
    }

    // ---------- 工具 Schema ----------

    public JSONArray schemas() {
        JSONArray arr = new JSONArray();
        arr.put(fn("device_info", "读取这台安卓设备的信息（品牌/型号/系统版本/SDK）。", "{}"));
        arr.put(fn("device_battery", "读取手机电量百分比与是否在充电。", "{}"));
        arr.put(fn("device_notify", "在手机上发一条系统通知（用户下拉通知栏可见）。",
                "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"description\":\"标题\"},\"body\":{\"type\":\"string\",\"description\":\"正文\"}},\"required\":[\"body\"]}"));
        arr.put(fn("device_toast", "在屏幕上弹一条即时轻提示（Toast）。",
                "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\",\"description\":\"提示文字\"}},\"required\":[\"text\"]}"));
        arr.put(fn("device_vibrate", "让手机震动一下（10~2000 毫秒）。",
                "{\"type\":\"object\",\"properties\":{\"ms\":{\"type\":\"integer\",\"description\":\"毫秒\"}}}"));
        arr.put(fn("device_share", "调起系统分享面板把一段文字分享到别的 App。",
                "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\",\"description\":\"要分享的文字\"}},\"required\":[\"text\"]}"));
        arr.put(fn("device_clipboard", "读或写手机剪贴板。",
                "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"enum\":[\"read\",\"write\"],\"description\":\"read=读，write=写\"},\"text\":{\"type\":\"string\",\"description\":\"action=write 时要写入的文字\"}},\"required\":[\"action\"]}"));
        arr.put(fn("device_open_url", "用系统浏览器打开一个 http/https 链接。",
                "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\",\"description\":\"完整 URL\"}},\"required\":[\"url\"]}"));
        arr.put(fn("device_save_file", "把文本存成文件到手机「下载」目录（Download/）。",
                "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"description\":\"文件名，如 note.md\"},\"content\":{\"type\":\"string\",\"description\":\"文件内容\"}},\"required\":[\"content\"]}"));
        arr.put(fn("device_list_apps", "列出这台手机上可启动应用的数量与部分应用名。", "{}"));
        arr.put(fn("web_fetch", "用原生网络栈 GET 一个 http/https 页面，返回纯文本正文（自动去 HTML 标签，最多 6000 字）。可访问任意模型 API。",
                "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\",\"description\":\"完整 URL\"}},\"required\":[\"url\"]}"));
        arr.put(fn("term_exec", "在 App 沙箱里用 /system/bin/sh 跑一条命令并返回输出（8 秒超时，受 Android 权限限制）。",
                "{\"type\":\"object\",\"properties\":{\"cmd\":{\"type\":\"string\",\"description\":\"shell 命令\"}},\"required\":[\"cmd\"]}"));
        arr.put(fn("memory_add", "把重要信息写入长期记忆。",
                "{\"type\":\"object\",\"properties\":{\"content\":{\"type\":\"string\",\"description\":\"要记住的一句话\"},\"kind\":{\"type\":\"string\",\"enum\":[\"fact\",\"pref\",\"promise\",\"mood\",\"event\"],\"description\":\"类型\"}},\"required\":[\"content\"]}"));
        arr.put(fn("memory_search", "按关键词检索长期记忆。",
                "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"关键词\"}},\"required\":[\"query\"]}"));
        arr.put(fn("note_write", "写一篇笔记到 App 私有目录（notes/标题.md）。",
                "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"description\":\"标题\"},\"content\":{\"type\":\"string\",\"description\":\"正文\"}},\"required\":[\"content\"]}"));
        arr.put(fn("note_list", "列出已保存的笔记。", "{}"));
        arr.put(fn("note_read", "读取一篇笔记。",
                "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"description\":\"标题\"}},\"required\":[\"title\"]}"));
        arr.put(fn("time_now", "获取当前日期与时间。", "{}"));
        return arr;
    }

    private static JSONObject fn(String name, String desc, String paramsJson) {
        try {
            JSONObject f = new JSONObject();
            f.put("name", name);
            f.put("description", desc);
            f.put("parameters", new JSONObject(paramsJson));
            JSONObject o = new JSONObject();
            o.put("type", "function");
            o.put("function", f);
            return o;
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    // ---------- 分发 ----------

    public String run(String name, String argsJson) {
        JSONObject a;
        try {
            a = new JSONObject(argsJson == null || argsJson.trim().isEmpty() ? "{}" : argsJson);
        } catch (Throwable t) {
            a = new JSONObject();
        }
        try {
            if ("device_info".equals(name)) return deviceInfo();
            if ("device_battery".equals(name)) return battery();
            if ("device_notify".equals(name)) return notifyUser(a);
            if ("device_toast".equals(name)) return toast(a);
            if ("device_vibrate".equals(name)) return vibrate(a);
            if ("device_share".equals(name)) return share(a);
            if ("device_clipboard".equals(name)) return clipboard(a);
            if ("device_open_url".equals(name)) return openUrl(a);
            if ("device_save_file".equals(name)) return saveDownload(a);
            if ("device_list_apps".equals(name)) return listApps();
            if ("web_fetch".equals(name)) return webFetch(a);
            if ("term_exec".equals(name)) return termExec(a);
            if ("memory_add".equals(name)) return memAdd(a);
            if ("memory_search".equals(name)) return store.searchMemories(a.optString("query", ""));
            if ("note_write".equals(name)) return noteWrite(a);
            if ("note_list".equals(name)) return noteList();
            if ("note_read".equals(name)) return noteRead(a);
            if ("time_now".equals(name)) return timeNow();
            return "未知工具：" + name;
        } catch (Throwable t) {
            return "工具执行出错：" + t.getMessage();
        }
    }

    // ---------- 设备工具 ----------

    private String deviceInfo() {
        try {
            JSONObject o = new JSONObject();
            o.put("platform", "android");
            o.put("brand", Build.BRAND);
            o.put("manufacturer", Build.MANUFACTURER);
            o.put("model", Build.MODEL);
            o.put("device", Build.DEVICE);
            o.put("sdkInt", Build.VERSION.SDK_INT);
            o.put("release", Build.VERSION.RELEASE);
            o.put("app", "Lyra Agent (native)");
            return o.toString();
        } catch (Throwable t) {
            return "读取设备信息失败";
        }
    }

    private String battery() {
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent it;
            if (Build.VERSION.SDK_INT >= 33) {
                it = ctx.registerReceiver(null, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                it = ctx.registerReceiver(null, f);
            }
            if (it == null) return "未知电量";
            int level = it.getIntExtra("level", -1);
            int scale = it.getIntExtra("scale", 100);
            int status = it.getIntExtra("status", -1);
            int pct = (level < 0 || scale <= 0) ? -1 : (int) (level * 100L / scale);
            boolean charging = status == 2 || status == 5;
            return "电量 " + pct + "%，" + (charging ? "正在充电" : "未充电");
        } catch (Throwable t) {
            return "读取电量失败：" + t.getMessage();
        }
    }

    private String notifyUser(JSONObject a) {
        String title = a.optString("title", "Lyra Agent");
        String body = a.optString("body", "");
        if (body.isEmpty()) return "参数缺失：body 不能为空";
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return "系统通知服务不可用";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("lyra_agent", "Lyra Agent", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, "lyra_agent")
                : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.ic_stat_lyra)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pi);
        nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
        return "已发送通知：" + title;
    }

    private String toast(JSONObject a) {
        final String text = a.optString("text", "Lyra");
        ((MainActivity) ctx).showToast(text);
        return "已显示提示：" + text;
    }

    private String vibrate(JSONObject a) {
        long ms = Math.max(10, Math.min(2000, a.optLong("ms", 120)));
        Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null) return "设备不支持震动";
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            v.vibrate(ms);
        }
        return "已震动 " + ms + "ms";
    }

    private String share(JSONObject a) {
        String text = a.optString("text", "");
        if (text.isEmpty()) return "参数缺失：text 不能为空";
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent c = Intent.createChooser(i, "分享到");
        c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(c);
        return "已调起分享面板";
    }

    private String clipboard(JSONObject a) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return "剪贴板服务不可用";
        String action = a.optString("action", "read");
        if ("write".equals(action)) {
            cm.setPrimaryClip(ClipData.newPlainText("lyra", a.optString("text", "")));
            return "已写入剪贴板";
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return "（剪贴板是空的）";
        CharSequence cs = clip.getItemAt(0).coerceToText(ctx);
        return cs == null ? "" : cs.toString();
    }

    private String openUrl(JSONObject a) {
        String url = a.optString("url", "").trim();
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return "只支持 http/https 链接";
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
        return "已用系统浏览器打开：" + url;
    }

    private String saveDownload(JSONObject a) {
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
                if (uri == null) return "无法在下载目录创建文件";
                OutputStream os = ctx.getContentResolver().openOutputStream(uri);
                if (os == null) return "无法写入下载目录";
                os.write(data);
                os.flush();
                os.close();
                cv.clear();
                cv.put(MediaStore.Downloads.IS_PENDING, 0);
                ctx.getContentResolver().update(uri, cv, null, null);
                return "已保存到 Download/" + name;
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, name);
                FileOutputStream fos = new FileOutputStream(f);
                fos.write(data);
                fos.flush();
                fos.close();
                return "已保存到 " + f.getAbsolutePath();
            }
        } catch (Throwable t) {
            return "保存失败：" + t.getMessage();
        }
    }

    private String listApps() {
        try {
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            PackageManager pm = ctx.getPackageManager();
            List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
            int n = list == null ? 0 : list.size();
            StringBuilder sb = new StringBuilder("可启动应用共 " + n + " 个，示例：");
            if (list != null) {
                for (int i = 0; i < Math.min(n, 30); i++) {
                    if (i > 0) sb.append("、");
                    sb.append(list.get(i).loadLabel(pm).toString());
                }
            }
            return sb.toString();
        } catch (Throwable t) {
            return "列举应用失败：" + t.getMessage();
        }
    }

    // ---------- 网络 ----------

    private String webFetch(JSONObject a) {
        String url = a.optString("url", "").trim();
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return "URL 要以 http/https 开头";
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) LyraAgent/1.0");
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return "HTTP " + code + "，无响应体";
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 400000) break;
            }
            br.close();
            String raw = sb.toString();
            String text = raw.replaceAll("(?is)<script[^>]*>.*?</script>", " ")
                    .replaceAll("(?is)<style[^>]*>.*?</style>", " ")
                    .replaceAll("(?s)<[^>]+>", " ")
                    .replaceAll("&nbsp;", " ")
                    .replaceAll("&amp;", "&")
                    .replaceAll("&lt;", "<")
                    .replaceAll("&gt;", ">")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (text.isEmpty()) text = raw;
            if (text.length() > 6000) text = text.substring(0, 6000) + "…(截断)";
            return "HTTP " + code + "\n" + text;
        } catch (Throwable t) {
            return "抓取失败：" + t.getMessage();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---------- 终端沙箱 ----------

    private String termExec(JSONObject a) {
        String cmd = a.optString("cmd", "");
        if (cmd.trim().isEmpty()) return "参数缺失：cmd 不能为空";
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"/system/bin/sh", "-c", cmd});
            boolean finished = p.waitFor(8, TimeUnit.SECONDS);
            if (!finished) {
                p.destroy();
                return "执行超时（8 秒），已终止";
            }
            String out = readAll(p.getInputStream());
            String err = readAll(p.getErrorStream());
            int code = p.exitValue();
            StringBuilder sb = new StringBuilder("exit=" + code + "\n");
            if (!out.isEmpty()) sb.append(out).append('\n');
            if (!err.isEmpty()) sb.append("[stderr] ").append(err);
            String s = sb.toString();
            return s.length() > 6000 ? s.substring(0, 6000) + "…(截断)" : s;
        } catch (Throwable t) {
            return "执行失败：" + t.getMessage();
        } finally {
            if (p != null) p.destroy();
        }
    }

    private static String readAll(InputStream in) {
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
                if (sb.length() > 200000) break;
            }
            br.close();
            return sb.toString().trim();
        } catch (Throwable t) {
            return "";
        }
    }

    // ---------- 记忆 / 笔记 / 时间 ----------

    private String memAdd(JSONObject a) {
        String text = a.optString("content", "").trim();
        if (text.isEmpty()) return "参数缺失：content 不能为空";
        if (text.length() > 200) text = text.substring(0, 200);
        store.addMemory(text, a.optString("kind", "fact"));
        return "已记住：" + text;
    }

    private File notesDir() {
        File d = new File(ctx.getFilesDir(), "notes");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private String noteWrite(JSONObject a) {
        try {
            String title = a.optString("title", "");
            if (title.trim().isEmpty()) title = "note-" + System.currentTimeMillis();
            title = title.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
            File f = new File(notesDir(), title + ".md");
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(a.optString("content", "").getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.close();
            return "已写笔记：" + f.getName() + "（" + f.length() + " 字节）";
        } catch (Throwable t) {
            return "写笔记失败：" + t.getMessage();
        }
    }

    private String noteList() {
        File[] fs = notesDir().listFiles();
        if (fs == null || fs.length == 0) return "（还没有笔记）";
        StringBuilder sb = new StringBuilder();
        for (File f : fs) {
            sb.append("- ").append(f.getName()).append("（").append(f.length()).append(" 字节）\n");
        }
        return sb.toString();
    }

    private String noteRead(JSONObject a) {
        try {
            String title = a.optString("title", "").replaceAll("[\\\\/:*?\"<>|]", "_").trim();
            File f = new File(notesDir(), title.endsWith(".md") ? title : title + ".md");
            if (!f.exists()) return "笔记不存在：" + f.getName();
            FileInputStream fis = new FileInputStream(f);
            byte[] buf = new byte[(int) Math.min(f.length(), 200000)];
            int n = fis.read(buf);
            fis.close();
            return new String(buf, 0, Math.max(n, 0), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "读笔记失败：" + t.getMessage();
        }
    }

    private String timeNow() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss EEEE", Locale.CHINA);
        return f.format(new Date());
    }
}
