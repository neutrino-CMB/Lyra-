package com.lyra.agent;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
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
                    "我是 Lyra Agent —— 原生 Android Agent。\n"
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
