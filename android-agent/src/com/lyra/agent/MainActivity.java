package com.lyra.agent;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import java.io.InputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Lyra Agent · 纯原生 Android Activity（无 WebView、无 H5、无 JS）。
 * 界面完全是原生 View；Agent 循环在 AgentEngine 里跑原生工具。
 */
public class MainActivity extends Activity {

    private static final int REQ_NOTIF = 2001;

    private Store store;
    private AgentEngine engine;

    private LinearLayout feed;
    private ScrollView scroll;
    private EditText input;
    private TextView send;
    private TextView btnNew;
    private TextView btnCfg;

    private EditText etBase;
    private EditText etModel;
    private EditText etKey;
    private EditText etSteps;

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    // ---------- 生命周期 ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new Store(this);
        StoreHolder.set(store);
        engine = new AgentEngine(this, store, new UiListener());

        feed = (LinearLayout) findViewById(R.id.feed);
        scroll = (ScrollView) findViewById(R.id.scroll);
        input = (EditText) findViewById(R.id.input);
        send = (TextView) findViewById(R.id.send);
        btnNew = (TextView) findViewById(R.id.btnNew);
        btnCfg = (TextView) findViewById(R.id.btnCfg);

        send.setOnClickListener(new SendClick());
        btnNew.setOnClickListener(new NewClick());
        btnCfg.setOnClickListener(new CfgClick());

        if (store.history().length() == 0) {
            addBubble("assistant",
                    "我是 Lyra Agent —— 原生 Android Agent（可导入网页版 Lyra 的灵魂档案，变成 TA 本人）。\n"
                    + "我会先想、再调用设备工具真的去做：通知、剪贴板、震动、分享、开链接、存文件、列应用、网页抓取、终端命令、笔记与记忆。\n"
                    + "先点右上角「设置」填好 API Key（原生直连，不走浏览器，所以不受 CORS 限制），再把任务丢给我。");
        } else {
            addBubble("assistant", "已恢复上次会话上下文（" + store.history().length() + " 条消息）。继续下任务吧。");
        }

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
        }
    }

    @Override
    protected void onDestroy() {
        if (engine != null) engine.stop();
        super.onDestroy();
    }

    /** 供 Tools.toast() 调用（可能在 Agent 线程里） */
    public void showToast(String text) {
        runOnUiThread(new ToastTask(text));
    }

    private void toastNow(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    // ---------- 事件 → UI ----------

    private final class UiListener implements AgentEngine.Listener {
        @Override
        public void onEvent(String kind, String text) {
            runOnUiThread(new UiPost(kind, text));
        }
    }

    private final class UiPost implements Runnable {
        private final String kind;
        private final String text;

        UiPost(String kind, String text) {
            this.kind = kind;
            this.text = text;
        }

        @Override
        public void run() {
            if ("done".equals(kind)) {
                send.setText("执行");
                return;
            }
            addBubble(kind, text);
            if ("error".equals(kind)) send.setText("执行");
        }
    }

    private final class ToastTask implements Runnable {
        private final String text;

        ToastTask(String text) {
            this.text = text;
        }

        @Override
        public void run() {
            Toast.makeText(MainActivity.this, text, Toast.LENGTH_SHORT).show();
        }
    }

    private final class ScrollBottom implements Runnable {
        @Override
        public void run() {
            scroll.fullScroll(View.FOCUS_DOWN);
        }
    }

    private final class SendClick implements View.OnClickListener {
        @Override
        public void onClick(View v) {
            if (engine.isRunning()) {
                engine.stop();
                addBubble("assistant", "已请求停止当前任务。");
                send.setText("执行");
                return;
            }
            String text = input.getText().toString().trim();
            if (text.isEmpty()) {
                toastNow("先写一个任务");
                return;
            }
            if (store.apiKey().trim().isEmpty()) {
                toastNow("先到「设置」填 API Key");
                showSettings();
                return;
            }
            input.setText("");
            send.setText("停止");
            engine.start(text);
        }
    }

    private final class NewClick implements View.OnClickListener {
        @Override
        public void onClick(View v) {
            if (engine.isRunning()) engine.stop();
            store.clearHistory();
            feed.removeAllViews();
            send.setText("执行");
            addBubble("assistant", "新任务已开始，会话上下文与历史已清空（记忆库保留）。");
        }
    }

    private final class CfgClick implements View.OnClickListener {
        @Override
        public void onClick(View v) {
            showSettings();
        }
    }

    // ---------- 气泡 ----------

    private void addBubble(String kind, String text) {
        if (text == null) text = "";

        boolean isUser = "user".equals(kind);
        boolean isThink = "think".equals(kind);
        boolean isStep = "step".equals(kind);
        boolean isTool = "tool".equals(kind);
        boolean isError = "error".equals(kind);

        int bg;
        int fg;
        int size;
        int padH;
        int padV;
        if (isUser) {
            bg = 0xFF1D4ED8;
            fg = 0xFFF2F8FF;
            size = 14;
            padH = 14;
            padV = 10;
        } else if (isError) {
            bg = 0xFF3A1418;
            fg = 0xFFFF9A9A;
            size = 13;
            padH = 12;
            padV = 9;
        } else if (isThink) {
            bg = 0xFF0A101E;
            fg = 0xFF7C8CAE;
            size = 11;
            padH = 12;
            padV = 8;
        } else if (isStep) {
            bg = 0xFF0B1626;
            fg = 0xFF8FD8FF;
            size = 11;
            padH = 12;
            padV = 7;
        } else if (isTool) {
            bg = 0xFF0A1A24;
            fg = 0xFF7FE3C4;
            size = 11;
            padH = 12;
            padV = 8;
        } else {
            bg = 0xFF101B2E;
            fg = 0xFFE8EFF9;
            size = 14;
            padH = 14;
            padV = 10;
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(isThink || isStep || isTool ? 5 : 9);
        row.setLayoutParams(rlp);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(size);
        tv.setTextColor(fg);
        tv.setLineSpacing(0f, 1.18f);
        tv.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        if (isThink) tv.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
        if (isTool) tv.setTypeface(Typeface.MONOSPACE);
        if (isUser) tv.setTextIsSelectable(true);

        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(isUser ? 18 : 14));
        g.setColor(bg);
        if (isUser) {
            g.setStroke(dp(1), 0xFF3B6FE0);
        } else if (isError) {
            g.setStroke(dp(1), 0xFF7A2630);
        } else if (isThink) {
            g.setStroke(dp(1), 0xFF16233A);
        } else if (isStep) {
            g.setStroke(dp(1), 0xFF1B3A57);
        } else if (isTool) {
            g.setStroke(dp(1), 0xFF14413A);
        } else {
            g.setStroke(dp(1), 0xFF22395C);
        }
        tv.setBackground(g);
        tv.setElevation(dp(2));

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (isUser) tlp.leftMargin = dp(36);
        if (isThink || isStep || isTool) tlp.leftMargin = dp(2);
        tv.setLayoutParams(tlp);

        row.addView(tv);
        if (isUser) row.setGravity(Gravity.END);

        feed.addView(row);
        scroll.post(new ScrollBottom());
    }

    // ---------- 设置 ----------

    private EditText mkField(String hint, String value, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(inputType);
        e.setTextSize(13);
        e.setTextColor(0xFFE8EFF9);
        e.setHintTextColor(0xFF5A6688);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        e.setLayoutParams(lp);
        return e;
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        box.setPadding(p, p, p, 0);

        etBase = mkField("接口地址 base URL（如 https://open.bigmodel.cn/api/paas/v4）",
                store.baseUrl(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        etModel = mkField("模型名（如 glm-4.5-flash / deepseek-chat）",
                store.model(), InputType.TYPE_CLASS_TEXT);
        etKey = mkField("API Key（直填 key；走代理则填访问码）",
                store.apiKey(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etSteps = mkField("最大步数 1-40（默认 12）",
                String.valueOf(store.maxSteps()), InputType.TYPE_CLASS_NUMBER);

        box.addView(etBase);
        box.addView(etModel);
        box.addView(etKey);
        box.addView(etSteps);

        TextView btnImport = new TextView(this);
        btnImport.setText("⤓ 导入 Lyra 档案（灵魂+记忆）" + (store.hasLyraSoul() ? " · 已导入" : ""));
        btnImport.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnImport.setTextColor(Color.parseColor("#4FD9FF"));
        btnImport.setPadding(8, 20, 8, 8);
        btnImport.setOnClickListener(new ImportClick());
        box.addView(btnImport, 0);
        new AlertDialog.Builder(this)
                .setTitle("引擎设置 · 原生直连（无 CORS）")
                .setView(box)
                .setPositiveButton("保存", new SaveClick())
                .setNegativeButton("取消", null)
                .setNeutralButton("测试连接", new TestClick())
                .show();
    }

    private final class SaveClick implements DialogInterface.OnClickListener {
        @Override
        public void onClick(DialogInterface d, int which) {
            applySettings();
            toastNow("已保存");
        }
    }

    private static final int REQ_LYRA = 7788;

    private final class ImportClick implements android.view.View.OnClickListener {
        @Override
        public void onClick(android.view.View v) {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            try {
                startActivityForResult(i, REQ_LYRA);
            } catch (Throwable t) {
                toastNow("没有文件选择器");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_LYRA || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            InputStream is = getContentResolver().openInputStream(u);
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            importLyraBackup(sb.toString());
        } catch (Throwable t) {
            toastNow("读取失败：" + t.getMessage());
        }
    }

    /** 解析网页版 Lyra OS 的 fullBackup JSON：{app,version,data:{soul,dossier,mems,chats:[{aiName,soul,favor}]}} */
    private void importLyraBackup(String raw) {
        try {
            org.json.JSONObject root = new org.json.JSONObject(raw);
            org.json.JSONObject d = root.optJSONObject("data");
            if (d == null) d = root; // 容忍直接导出的 data
            String soul = d.optString("soul", "");
            String dossier = d.optString("dossier", "");
            // 记忆：全局 mems + 各窗口 memsBy
            int memN = 0;
            org.json.JSONArray mems = d.optJSONArray("mems");
            if (mems != null) memN += importMems(mems);
            org.json.JSONObject memsBy = d.optJSONObject("memsBy");
            if (memsBy != null) {
                java.util.Iterator<String> it = memsBy.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    org.json.JSONArray arr = memsBy.optJSONArray(k);
                    if (arr != null) memN += importMems(arr);
                }
            }
            // 人格名：优先用主窗口的 aiName（第一个非群聊窗口）
            String name = "Lyra";
            org.json.JSONArray chats = d.optJSONArray("chats");
            if (chats != null) {
                for (int i = 0; i < chats.length(); i++) {
                    org.json.JSONObject c = chats.optJSONObject(i);
                    if (c == null) continue;
                    if ("group".equals(c.optString("kind"))) continue;
                    String an = c.optString("aiName", "");
                    if (!an.isEmpty()) { name = an; if (soul.isEmpty()) soul = c.optString("soul", ""); break; }
                }
            }
            org.json.JSONObject p = new org.json.JSONObject();
            p.put("name", name);
            p.put("soul", soul);
            p.put("dossier", dossier);
            store.setLyraProfile(p);
            toastNow("✦ 已导入「" + name + "」的灵魂" + (dossier.isEmpty() ? "" : "与档案") + "、" + memN + " 条记忆");
            addBubble("assistant", "（灵魂档案已导入——我是「" + name + "」。记忆与关系都在，设备工具也还在：现在我能真的动手了。）");
        } catch (Throwable t) {
            toastNow("解析失败：不是 Lyra OS 导出文件");
        }
    }

    private int importMems(org.json.JSONArray arr) {
        int n = 0;
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject m = arr.optJSONObject(i);
            if (m == null) continue;
            String text = m.optString("text", "");
            if (text.isEmpty()) continue;
            String kind = m.optString("kind", "fact");
            store.addMemory(text, kind);
            n++;
        }
        return n;
    }

    private final class TestClick implements DialogInterface.OnClickListener {
        @Override
        public void onClick(DialogInterface d, int which) {
            applySettings();
            if (engine.isRunning()) {
                toastNow("Agent 正在执行，先等它跑完");
                return;
            }
            send.setText("停止");
            engine.start("测试连接：请只回复一句「连接正常」并说明你是什么模型，不要调用工具。");
        }
    }

    private void applySettings() {
        int steps = store.maxSteps();
        try {
            steps = Integer.parseInt(etSteps.getText().toString().trim());
        } catch (Throwable ignored) {
        }
        store.setCfg(
                etBase.getText().toString().trim(),
                etModel.getText().toString().trim(),
                etKey.getText().toString().trim(),
                steps);
    }
}
