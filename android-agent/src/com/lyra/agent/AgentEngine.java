package com.lyra.agent;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 原生 Agent 引擎：LLM 调用 + 工具循环（function calling）。
 * Zorv 式 agent 架构的 Java 移植：感知环境 → 决策 → 连续调工具 → 维护任务状态。
 */
public class AgentEngine {

    public interface Listener {
        /** kind: user / assistant / think / step / tool / error / done */
        void onEvent(String kind, String text);
    }

    private final Context ctx;
    private final Store store;
    private final Listener listener;

    private volatile boolean stopFlag = false;
    private volatile boolean running = false;

    public AgentEngine(Context ctx, Store store, Listener listener) {
        this.ctx = ctx;
        this.store = store;
        this.listener = listener;
    }

    public boolean isRunning() {
        return running;
    }

    public void stop() {
        stopFlag = true;
    }

    public void start(final String userText) {
        if (running) return;
        running = true;
        stopFlag = false;
        Thread t = new Thread(() -> runLoop(userText), "lyra-agent");
        t.setDaemon(true);
        t.start();
    }

    private void emit(String kind, String text) {
        try {
            listener.onEvent(kind, text == null ? "" : text);
        } catch (Throwable ignored) {
        }
    }

    // ---------- 主循环 ----------

    private void runLoop(String userText) {
        try {
            Tools tools = new Tools(ctx, store);
            JSONArray toolDefs = tools.schemas();

            List<JSONObject> msgs = new ArrayList<JSONObject>();
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", Tools.systemPrompt());
            msgs.add(sys);

            JSONArray hist = store.history();
            for (int i = 0; i < hist.length(); i++) {
                JSONObject m = hist.optJSONObject(i);
                if (m != null) msgs.add(m);
            }

            JSONObject u = new JSONObject();
            u.put("role", "user");
            u.put("content", userText);
            msgs.add(u);
            store.appendHistory(u);
            emit("user", userText);

            int maxSteps = store.maxSteps();
            int step = 0;

            while (!stopFlag) {
                JSONObject msg = postChat(msgs, toolDefs);
                String content = textOf(msg.opt("content"));
                String reasoning = msg.optString("reasoning_content", "");
                if (reasoning != null && !reasoning.isEmpty()) emit("think", reasoning);
                if (content != null && !content.isEmpty()) emit("assistant", content);

                JSONArray tcs = msg.optJSONArray("tool_calls");
                JSONObject asst = new JSONObject();
                asst.put("role", "assistant");
                if (content != null) asst.put("content", content);
                if (tcs != null && tcs.length() > 0) asst.put("tool_calls", tcs);
                msgs.add(asst);
                store.appendHistory(asst);

                if (tcs == null || tcs.length() == 0) break;
                if (step >= maxSteps) {
                    emit("error", "已到步数上限（" + maxSteps + " 步）。发送「继续」可接着做。");
                    break;
                }

                for (int i = 0; i < tcs.length() && !stopFlag; i++) {
                    JSONObject tc = tcs.getJSONObject(i);
                    String id = tc.optString("id", "call_" + step + "_" + i);
                    JSONObject fn = tc.optJSONObject("function");
                    String name = fn == null ? "?" : fn.optString("name", "?");
                    String args = fn == null ? "{}" : fn.optString("arguments", "{}");

                    emit("step", name + " " + brief(args));
                    long t0 = System.currentTimeMillis();
                    String result;
                    try {
                        result = tools.run(name, args);
                    } catch (Throwable t) {
                        result = "工具执行出错：" + t.getMessage();
                    }
                    long dt = System.currentTimeMillis() - t0;
                    emit("tool", name + " · " + dt + "ms\n" + cut(result, 1500));

                    JSONObject tm = new JSONObject();
                    tm.put("role", "tool");
                    tm.put("tool_call_id", id);
                    tm.put("name", name);
                    tm.put("content", cut(result, 6000));
                    msgs.add(tm);
                    store.appendHistory(tm);
                }
                step++;
            }
            emit("done", "完成");
        } catch (Throwable t) {
            emit("error", String.valueOf(t.getMessage()));
        } finally {
            running = false;
        }
    }

    // ---------- HTTP（原生栈，无 CORS） ----------

    private JSONObject postChat(List<JSONObject> msgs, JSONArray toolDefs) throws Exception {
        String base = store.baseUrl().trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        String url = base + "/chat/completions";

        JSONObject body = new JSONObject();
        body.put("model", store.model());
        JSONArray arr = new JSONArray();
        for (JSONObject m : msgs) arr.put(m);
        body.put("messages", arr);
        body.put("tools", toolDefs);
        body.put("tool_choice", "auto");
        body.put("stream", false);
        body.put("temperature", 0.35);

        byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);

        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(180000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Authorization", "Bearer " + store.apiKey());
            OutputStream os = c.getOutputStream();
            os.write(data);
            os.flush();
            os.close();

            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = readAll(in);

            if (code >= 400) {
                if (code == 401) throw new Exception("401：Key 被拒绝。检查设置里的 API Key 是否完整/未欠费。");
                if (code == 402) throw new Exception("402：账户余额不足。");
                if (code == 404) throw new Exception("404：地址或模型名不对。检查 base（如 https://open.bigmodel.cn/api/paas/v4）与模型名（如 glm-4.5-flash）。");
                if (code == 429) throw new Exception("429：请求太频繁，稍等再试。");
                throw new Exception("HTTP " + code + "：" + cut(text, 300));
            }

            JSONObject root = new JSONObject(text);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                throw new Exception("模型没有返回 choices：" + cut(text, 300));
            }
            JSONObject c0 = choices.getJSONObject(0);
            JSONObject msg = c0.optJSONObject("message");
            if (msg == null) throw new Exception("模型返回里没有 message");
            return msg;
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        br.close();
        return sb.toString();
    }

    // ---------- 小工具 ----------

    private static String textOf(Object o) {
        if (o == null || o == JSONObject.NULL) return null;
        if (o instanceof String) return (String) o;
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                JSONObject p = a.optJSONObject(i);
                if (p != null) sb.append(p.optString("text", ""));
            }
            return sb.toString();
        }
        return String.valueOf(o);
    }

    private static String cut(String s, int n) {
        if (s == null) return "";
        return s.length() > n ? s.substring(0, n) + "…" : s;
    }

    private static String brief(String s) {
        if (s == null) return "";
        String t = s.replace('\n', ' ');
        return t.length() > 90 ? t.substring(0, 90) + "…" : t;
    }
}
