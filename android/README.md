# Lyra OS · 安卓壳（WebView + 设备工具桥）

把根目录的 `index.html` 装进一个安卓 WebView 壳，并通过 JS Bridge 给它加上「设备工具域」——
思路取自 Zorv AI 的 agent 架构（能力域 → 工具注册 → 分发执行 → 结果回喂），
但只搬"工具分类 + 设备工具域"这套设计，没有搬它 423MB 的 Kotlin/Compose 原生工程。

## 结构

| 文件 | 作用 |
|---|---|
| `src/com/lyra/os/MainActivity.java` | WebView 壳：开 JS/DOM 存储、把 `https://lyra.local/*` 映射到 assets、挂 Bridge、处理返回键；实现 `onShowFileChooser`（换头像/换背景/上传图片的选图器） |
| `src/com/lyra/os/LyraBridge.java` | 设备工具域：统一入口 `@JavascriptInterface call(method, argsJson)` |
| `res/` | 应用名、通知小图标、桌面图标（全矢量，无二进制资源） |
| `AndroidManifest.xml` | minSdk 26 / targetSdk 34，权限：INTERNET、POST_NOTIFICATIONS、VIBRATE… |
| `build.sh` | 不依赖 Gradle 的构建脚本（aapt2 → javac → d8 → zipalign → apksigner） |

## 设备工具域

网页侧调用约定（`index.html` 里已接好）：

```js
window.LyraNative.call('method', JSON.stringify(args))  // 返回 {"ok":true,"data":...} 或 {"ok":false,"error":"..."}
```

| 工具名（给模型看的） | Bridge method | 参数 | 说明 |
|---|---|---|---|
| `device_info` | `info` | – | 品牌、型号、Android 版本、SDK |
| `device_battery` | `battery` | – | 电量百分比与是否充电 |
| `device_notify` | `notify` | `title`, `body` | 发系统通知（点开回到 App） |
| `device_share` | `share` | `text` | 调起系统分享面板 |
| `device_clipboard` | `clipboard` | `action`(read/write), `text` | 读/写系统剪贴板 |
| `device_save_file` | `save_file` | `name`, `content` | 把文本写入 `Download/` |
| `device_open_url` | `open_url` | `url` | 用外部浏览器打开链接 |
| `device_vibrate` | `vibrate` | `ms` | 震动 10–2000ms |

**降级**：在普通浏览器里 `window.LyraNative` 不存在，`index.html` 里三处接线
（系统提示的工具说明、`buildBody` 的 tools 数组、`doTool` 的分派分支）都按
`typeof window.LyraNative !== "undefined"` 判断，网页版行为与原来完全一致，
模型也不会在网页上误以为能操作设备。

## 构建

```bash
# 需要 JDK 17+、Android SDK 的 platforms;android-34 与 build-tools;36.0.0
export ANDROID_HOME=$HOME/Android/Sdk
bash android/build.sh          # 产物：dist/LyraOS-6.2.apk
```

签名密钥默认在 `~/.lyra/lyra-release.keystore`，可用 `LYRA_KEYSTORE` / `LYRA_KEYSTORE_PASS` 覆盖。
**不要把密钥提交进仓库。**

### v6.1 修复

- **换头像 / 换背景点了没反应**：WebView 的 `WebChromeClient` 默认没有实现 `onShowFileChooser`，
  网页里 `<input type="file">`（v6.0 有 8 处：头像、背景、会话背景、群头像…）点了不会弹选择器。
  现在 `LyraChrome.onShowFileChooser` 会拉起系统选图器并把结果回填给当前这次选择（`onActivityResult` + `ValueCallback<Uri[]>`）。
- `index.html` 换成了用户手上的 **v6.0** 单文件基座，并重新接线设备工具域 + agent 循环保护。

### 踩过的坑

- build-tools **34** 的 d8 在解析 JDK 生成的内含匿名类条目时会 NPE 崩溃，
  所以脚本自动选最新的 build-tools（36 已验证），Java 侧也统一只用 lambda / 命名内部类。
- 不用 Gradle：沙箱磁盘只有 1.1G，Gradle 发行包 + 缓存太占地方，aapt2/javac/d8 直连更省。
- 页面用 `https://lyra.local/`（由 `shouldInterceptRequest` 从 assets 返回）而不是 `file://`，
  这样 localStorage 正常、也没有 file:// 的跨域限制。

### v6.2（当前版本）

- **记忆银河报「CDN 不可达」→ 已修**：`three.js`（0.147.0，8 个文件）已内置到仓库 `three/` 并打进
  `assets/three/`，`build.sh` 第 1 步会自动拷贝。`galEnsureThree()` 改为 **本地优先**，失败再依次回退
  jsdelivr → fastly → unpkg，四处都失败才报错。
- **模型 API 直连（绕开 WebView 的 CORS）**：`LyraBridge` 新增原生 HTTP 通道
  `http_start / http_poll / http_abort`（`HttpURLConnection` + 后台线程 + 分块缓冲），
  网页侧的 `fetch` 对跨域 http(s) 请求自动改走 `LyraNative`，同源请求仍走浏览器 fetch。
  这样 GLM / DeepSeek / Kimi / 星辰等任何 OpenAI 兼容端点都能在 APK 里直连，
  **不需要额外后端**（`netlify/edge-functions/chat.ts` 只是网页部署时用的可选代理）。
  响应对象兼容 `text() / json() / body.getReader()`，流式 SSE 照常解析。
- **设备工具域扩到 10 个**：新增 `device_toast`（屏幕轻提示）与 `device_list_apps`（可启动应用数量与示例；
  `AndroidManifest.xml` 加了 `<queries>` 让 Android 11+ 能看见应用列表）。
- **新图标**：`res/drawable/ic_launcher.xml` 重画为「深空 + 倾斜轨道环 + 渐变行星 + 一点星」，
  `ic_stat_lyra.xml` 同步改成月牙 + 星。矢量渐变（`aapt:attr`）。
- **Liquid Glass 立体化**：`index.html` 末尾追加 `v6.2 · Liquid Glass` 覆盖样式——
  `.bub` / `.msg.me .bub` 改为更不透明的深色玻璃渐变 + 多层 inset 高光 + 斜向反光，
  `.card .sheet .mem-panel .gcard .seccard .daycard .narrcard .actcard .setlist .preset`、
  `input/textarea/select/.fi/.fa`、`.btn/.tab/.ibtn/.chip`、`.tabbar` 统一加玻璃层与景深阴影。
- 产物：`dist/LyraOS-6.2.apk`（versionCode 3 / versionName 6.2）。
