package com.lyra.agent;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 配置 + 会话历史 + 记忆 的持久化（SharedPreferences）。
 * 原生实现，不依赖任何网络/WebView。
 */
public class Store {

    private static final int MAX_HISTORY = 160;

    private final SharedPreferences sp;

    public Store(Context c) {
        this.sp = c.getSharedPreferences("lyra_agent", Context.MODE_PRIVATE);
    }

    // ---------- 配置 ----------

    public String baseUrl() {
        return sp.getString("baseUrl", "https://open.bigmodel.cn/api/paas/v4");
    }

    public String model() {
        return sp.getString("model", "glm-4.5-flash");
    }

    public String apiKey() {
        return sp.getString("apiKey", "");
    }

    public int maxSteps() {
        return sp.getInt("maxSteps", 12);
    }

    // ---------- Lyra 灵魂档案（从网页版 Lyra OS 导入） ----------

    /** 返回 {name, soul, dossier} 或 null（未导入）。 */
    public JSONObject lyraProfile() {
        try {
            String raw = sp.getString("lyraProfile", null);
            if (raw == null || raw.isEmpty()) return null;
            return new JSONObject(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    public void setLyraProfile(JSONObject p) {
        sp.edit().putString("lyraProfile", p == null ? "" : p.toString()).apply();
    }

    public boolean hasLyraSoul() {
        JSONObject p = lyraProfile();
        return p != null && !p.optString("soul", "").isEmpty();
    }

    public void setCfg(String baseUrl, String model, String apiKey, int maxSteps) {
        sp.edit()
                .putString("baseUrl", baseUrl)
                .putString("model", model)
                .putString("apiKey", apiKey)
                .putInt("maxSteps", Math.max(1, Math.min(40, maxSteps)))
                .apply();
    }

    // ---------- 会话历史 ----------

    public JSONArray history() {
        try {
            String raw = sp.getString("history", "[]");
            return new JSONArray(raw);
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    public void appendHistory(JSONObject msg) {
        JSONArray a = history();
        a.put(msg);
        while (a.length() > MAX_HISTORY) a.remove(0);
        sp.edit().putString("history", a.toString()).apply();
    }

    public void clearHistory() {
        sp.edit().putString("history", "[]").apply();
    }

    // ---------- 记忆 ----------

    public JSONArray memories() {
        try {
            return new JSONArray(sp.getString("memories", "[]"));
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    public void addMemory(String text, String kind) {
        JSONArray a = memories();
        try {
            JSONObject o = new JSONObject();
            o.put("text", text);
            o.put("kind", kind);
            o.put("t", System.currentTimeMillis());
            a.put(o);
            while (a.length() > 400) a.remove(0);
            sp.edit().putString("memories", a.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    public String searchMemories(String query) {
        JSONArray a = memories();
        String q = query == null ? "" : query.trim().toLowerCase();
        if (q.isEmpty()) return "（没有关键词）";
        StringBuilder sb = new StringBuilder();
        int hits = 0;
        for (int i = a.length() - 1; i >= 0 && hits < 12; i--) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String text = o.optString("text", "");
            if (text.toLowerCase().contains(q)) {
                sb.append("- [").append(o.optString("kind", "fact")).append("] ").append(text).append('\n');
                hits++;
            }
        }
        if (hits == 0) return "（记忆库中没有匹配）";
        return sb.toString();
    }
}
