# Lyra Agent · 原生 Android Agent App

`com.lyra.agent` —— **纯原生 Android Agent**（Java + 原生 View + 原生后台线程）。
**不含 WebView、不含 H5、不含 JSBridge、不含 JS**；系统层只调用 Android SDK，不依赖 Gradle。

> 与仓库里 `android/`（`com.lyra.os`，WebView 壳）是**两个独立 App**，可同时安装，互不影响。

## 为什么是原生

WebView 壳只能"网页里假装有 agent"。这里把 Zorv 的 agent 架构落到 Java 里：

| Zorv 的架构 | 本工程的原生实现 |
|---|---|
| Agent 主循环（perceive → decide → act → observe） | `AgentEngine.runLoop()`：原生线程 + `while` 循环，最多 12 步（可调 1–40） |
| 工具系统（JSON Schema + function calling） | `Tools.schemas()` 18 个工具 JSON Schema + `Tools.run(name,args)` 分发 |
| 设备工具域（真的动手做事） | 通知 / Toast / 震动 / 分享 / 剪贴板 / 开链接 / 存文件 / 列应用 |
| 联网能力 | 原生 `HttpURLConnection`（`web_fetch`、模型 API）——**没有浏览器，所以没有 CORS** |
| 终端 | `term_exec`：`/system/bin/sh -c`，8s 超时，回传 exit + stdout + stderr |
| 记忆 / 笔记 | `memory_add` / `memory_search` / `note_write` / `note_list` / `note_read`（SharedPreferences + 应用私有目录） |
| 人格 / 系统提示 | `Tools.systemPrompt()` |
| 会话持久化 | `Store`：SharedPreferences（历史 160 条、记忆 400 条） |

## 18 个原生工具

`device_info` `device_battery` `device_notify` `device_toast` `device_vibrate` `device_share`
`device_clipboard` `device_open_url` `device_save_file` `device_list_apps`
`web_fetch` `term_exec`
`memory_add` `memory_search`
`note_write` `note_list` `note_read`
`time_now`

## 关键设计

- **无 CORS**：模型调用走 `HttpURLConnection`（`AgentEngine.postChat`），base 形如 `https://open.bigmodel.cn/api/paas/v4`，原生直连任何 OpenAI 兼容接口（GLM / DeepSeek / Kimi / 星辰…）。
- **连续调工具**：模型返回 `tool_calls` → 逐个执行 → 把 `role:"tool"` 结果回填 → 再问一次模型，直到不再调用工具或到步数上限；上限时提示"发送「继续」"。
- **失败不静默**：工具抛异常会被捕获成文本回喂模型，由它自己纠偏。
- **可中断**：`stop()` 设 `stopFlag`，循环每一轮都会检查；按钮在执行时变成「停止」。
- **线程安全 UI**：引擎在后台线程 emit 事件，`MainActivity` 用 `runOnUiThread` + 命名内部类（不用匿名内部类，d8 老版本会崩）投递到原生 View。

## 界面（原生 View）

`LinearLayout + ScrollView + TextView 气泡`，无任何 Web 组件：

- 顶部：`LYRA · AGENT` 标题 + 「新任务」「设置」
- 中部：气泡流（用户蓝底、助手深蓝描边、思考斜体暗色、工具调用等宽绿、错误暗红）
- 底部：输入框 + 「执行 / 停止」
- 设置弹窗（原生 AlertDialog）：base URL / 模型名 / API Key / 最大步数 + 「测试连接」（直接发一次模型调用看是不是通的）

## 灵魂导入（Lyra OS 网页版 → 这里）

网页版 Lyra OS（`index.html`）「我的 → 备份导出」会生成一份 JSON 档案。在原生 App 里：
「设置」→「⤓ 导入 Lyra 档案」→ 选那份 JSON。会导入：

| 导入项 | 落到哪 |
|---|---|
| 灵魂文件（soul） | `Store.lyraProfile` → 注入 `Tools.systemPrompt()` 的人格段 |
| 关系档案（dossier） | 同上，作为长期记忆段 |
| 全部记忆（mems + 各窗口 memsBy） | 并入本 App 的 `memory_add` 记忆库（`memory_search` 可翻） |
| 主窗口 aiName | 成为这个 Agent 的名字 |

导入后，这个原生 Agent 就「是」那个 TA——设备工具箱照旧，但口吻、记忆、关系全是网页版的。

## 构建

```bash
ANDROID_HOME=/path/to/sdk bash android-agent/build.sh
# → dist/LyraAgent-1.0.apk
```

需要：JDK 17+、`platforms;android-34`、`build-tools;36.0.0`（d8 需 35+）。

CI：`.github/workflows/android-apk.yml` 同时构建 `LyraOS`（WebView 壳）与 `LyraAgent`（原生 Agent）两个 APK。

## 使用

1. 装 `LyraAgent-1.0.apk`（需允许"安装未知来源应用"）
2. 打开 → 「设置」→ 填 base URL（如 `https://open.bigmodel.cn/api/paas/v4`）、模型名（如 `glm-4.5-flash`）、API Key → 「测试连接」
3. 回到主界面，把任务丢给输入框 → 「执行」
4. 通知权限在首次启动时申请（Android 13+ 需要）

## 还没做的（诚实清单）

- Zorv 的 Kotlin + Compose UI、端侧 LLM（llama.cpp）、MCP / 插件 / ACI / Skills 市场、子智能体调度 —— **未移植**。本工程移植的是 agent 的**执行内核**（循环 + 工具 + 记忆 + 持久化），不是它 423MB 的全家桶。
- 没有真机/模拟器验证过 UI 与运行时行为（只做了构建产物级验证：aapt2 badging、dex 类表、dex 字符串、apksigner）。
- 不读取其它 App 的通知、不做无障碍自动化（Android 侧需单独申请，且风险高）。
- 未接入"星辰"：没有拿到它的 base URL / 模型名 / key，设置里手动填即可。
