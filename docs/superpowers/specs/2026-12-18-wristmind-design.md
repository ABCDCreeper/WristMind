# WristMind 设计规格说明书

日期：2026-12-18  
状态：待确认（Approved 后进入实现规划）

---

## 1. 项目意图与目标设备 (Intent & Context)

**WristMind** 是一款面向校园安静使用场景的独立智能手表轻 Agent LLM 客户端。无需依赖手机伴侣 App，手表连上 Wi-Fi 即可直接对话并执行轻量工具调用。

### 目标设备矩阵
- **主目标设备：Samsung Galaxy Watch 6**
  - 系统：One UI 8.0 Watch（基于 Wear OS 6 / Android 16，API 36）
  - 屏幕与交互：圆形 AMOLED 屏幕（40mm 为 432×432，44mm 为 480×480，`isScreenRound == true`），支持触控表圈 / 物理旋转表圈
- **兼顾设备：OPPO Watch 4 Pro**
  - 系统：ColorOS Watch 3.0（基于 Android 11，API 30）
  - 屏幕与交互：1.91 英寸曲面矩形屏（378×496，`isScreenRound == false`），支持旋转表冠；无 Google Play Services (GMS)，无 `com.google.android.wearable` 共享库

### 核心使用方式
- **文本输入为核心**：在图书馆、教室等安静环境无需开口；兼容两块手表各自已安装的输入法（拼音、手写、系统语音转文字均可用），搭配顶部快捷提示词芯片降低手表打字负担。
- **独立 Wi-Fi 直连**：全功能本地运行，不依赖蓝牙或手机端桥接服务。
- **纯 OpenAI 兼容协议**：一套协议通吃 DeepSeek、OpenRouter、硅基流动、各类中转站与本地模型。
- **本地轻 Agent 能力**：支持标准 `tools` / `tool_calls` 循环，内置在线搜索、高精度计算、网页正文提取与实时时间工具。

---

## 2. 目标、非目标与反目标 (Goals, Non-Goals, Anti-Goals)

### Goals（目标）
1. 单一通用 APK（`minSdk = 30`、`compileSdk = 35`、`targetSdk = 35`），可通过 ADB 或无线调试直接安装至 Galaxy Watch 6 与 OPPO Watch 4 Pro。
2. 零 GMS / Google Play Services / Wear Data Layer 依赖。
3. 基于 `LocalConfiguration.current.isScreenRound` 自动适配圆屏与矩形屏界面，完整支持旋转表圈 / 旋转表冠硬件滚动。
4. 60fps 丝滑流式输出：45ms SSE 帧合并节流 + 分块增量原生 Markdown 渲染（零 WebView）。
5. 标准 OpenAI `/chat/completions` 流式客户端：支持多 Provider / 多模型一键切换、推理过程折叠（同时兼容 `reasoning_content` 字段与 `<think>...</think>` 标签）、标准 `tools` / `tool_calls` 本地 ReAct 循环（最多 5 轮，支持随时秒停）。
6. 内置 4 个高价值轻 Agent 工具：`calculate`、`web_search`、`fetch_webpage`、`get_current_time`。
7. 内置零依赖 Kotlin `ServerSocket` HTTP/1.1 局域网配置服务（方案 A），带二维码与 4 位会话 PIN 鉴权防校园网同网段误连/窃取；同时支持表端快捷切换与本地 JSON 文件导入兜底。
8. Room 本地多会话历史持久化、Android Keystore AES-GCM 密钥加密存储（含 API 30 厂商兼容降级）、可选全局 HTTP 代理。

### Non-Goals（非目标）
- 不接入 Gemini 原生或 Anthropic 原生接口（仅支持 OpenAI 兼容格式）。
- 不开发手机端伴侣 App 或蓝牙数据同步模块。
- 不做语音优先 / 唤醒词 / TTS 语音播报助手（输入法自带语音转文字仍可正常调用）。
- 不引入 WebView 或完整 LaTeX (KaTeX) 渲染引擎（使用原生 Compose Markdown + 轻量数学符号 Unicode 美化）。
- 不搭建云端后端服务。
- 不提供任何考试作弊或伪装切屏类功能。

### Anti-Goals（反目标）
- 流式输出或表圈滚动时出现卡顿、掉帧，或自动滚屏与用户手动上滑翻阅打架。
- 在 OPPO Watch 4 Pro 上因缺少 GMS、`com.google.android.wearable` 或强依赖 `RemoteInput` 而闪退或无法安装。
- 在 Galaxy Watch 6 圆屏边缘被裁切文字，或在 OPPO Watch 4 Pro 矩形屏上套用圆形留白浪费大量可视空间。
- 迫使用户在手表小屏幕上逐字手敲几十位 `sk-...` API Key。
- 局域网配置服务在后台残留常驻，或在校园公共 Wi-Fi 上无鉴权暴露密钥。

---

## 3. 方案对比与选型 (Approaches)

| 方案 | 架构描述 | 优缺点与取舍 | 结论 |
|---|---|---|---|
| **方案 1：纯原生 Wear Compose M3 独立 APK + 本地轻 Agent** | 全部 UI、SSE 流解析、ReAct 工具调度及 `ServerSocket` 局域网配置均在手表端完成 | 零服务端部署运维、冷启动快、表圈跟手、省电且双表通用；局限是不做超复杂嵌套公式渲染，工具聚焦轻量化本地/HTTP 能力 | **已选定** |
| **方案 2：手表前端 + 自托管云端轻 Agent 网关** | 手表只负责输入和展示，搜索/清洗/计算由自建 Cloudflare Worker 或服务器完成 | 云端工具上限高，但必须部署维护后端，破坏“装一个 APK 即可独立使用”的轻量体验 | 未采用 |
| **方案 3：原生壳 + WebView/KaTeX 富公式渲染** | 用内嵌 WebView + KaTeX 渲染回答与复杂公式 | 复杂公式最完整，但在手表上 WebView 内存占用高、冷启动慢，且与表圈惯性滚动及圆屏边缘裁切冲突 | 未采用 |

---

## 4. 核心架构与决策细节 (Architecture & Decisions)

### 4.1 Manifest、SDK 与双表兼容
- **SDK 版本**：`minSdk = 30`、`compileSdk = 35`、`targetSdk = 35`。
- **UI 工具链**：使用 `androidx.wear.compose:compose-material3:1.5.0`、`compose-foundation:1.5.0`、`compose-navigation:1.5.0`（严格不混用手机端 `androidx.compose.material3` 或旧版 `compose-material`）。
- **Manifest 关键声明**：
  - `<uses-feature android:name="android.hardware.type.watch" android:required="false" />`
  - `<uses-library android:name="com.google.android.wearable" android:required="false" />`
  - `<meta-data android:name="com.google.android.wearable.standalone" android:value="true" />`
- **最小权限集**：仅声明 `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE`（不申请后台服务、唤醒锁或通知权限）。
- **网络安全配置 (Network Security Config)**：允许本地局域网/自定义 HTTP 端点（如 Ollama、局域网中转或 HTTP 代理），远端服务默认走 HTTPS。
- **核心依赖**：Wear Compose M3 1.5.0、OkHttp 4.12、`kotlinx.serialization-json`、Room (KSP)、`com.google.zxing:core`（仅用于生成二维码，Release 启用 R8 代码裁剪与资源压缩）。

### 4.2 熄屏与生成生命周期（用户拍板：选项 B）
- **生成期间保持屏幕常亮**：在模型流式输出或轻 Agent 执行工具调用期间，Activity 窗口动态开启 `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`；一旦生成完成、用户点击`停止`或发生错误，立即清除该标记恢复系统正常熄屏。
- **设计收益与边界**：无前台服务复杂性、零额外权限、ColorOS Watch 与 Wear OS 6 行为 100% 一致；若用户主动按表冠退出应用或手动覆盖熄屏，优雅中止当前请求并保留已生成并落盘的部分回答。

### 4.3 圆屏 / 方屏自适应与 5 屏导航结构

系统通过 `LocalConfiguration.current.isScreenRound` 自动选择外框与安全边距策略：
- **Galaxy Watch 6（`isScreenRound == true`）**：采用 Wear M3 `ScreenScaffold`、顶部轻量化弧形 `TimeText`（滚动时自动隐退）、圆形安全内边距、弧形 `ScrollIndicator`、底部 `EdgeButton` 一键触发输入/停止。
- **OPPO Watch 4 Pro（`isScreenRound == false`，378×496）**：紧凑平直顶部状态栏（模型胶囊 + Agent 状态点 + 时钟）、左右 8dp 安全边距充分利用横向宽度、右侧直条滚动指示器、底部贴边平底胶囊操作按钮。
- **硬件旋转支持**：所有可滚动列表均绑定硬件旋转事件（`onRotaryScrollEvent` / Wear Rotary Scrollable Behavior），确保表圈与表冠顺滑跟手。

#### 极简 5 屏结构
1. **对话主页（Chat Home）**
   - 启动即进入当前会话（或空白新对话），减少额外跳转。
   - 顶部轻量入口区：当前模型切换胶囊、历史、新对话、设置。
   - 中部消息列表（`LazyColumn`）：用户气泡、可折叠 `<think>` 推理卡片、紧凑 `ToolCallCard` 胶囊（工具图标 + 摘要参数 + 加载/完成状态 + 点击展开完整工具返回）、分块 Markdown 助手回答。
   - 底部常驻操作区：`输入`按钮（流式生成期间切换为`停止`按钮）。
   - 智能跟滚：默认跟随流式输出滚动到底部；一旦检测到用户手动向上滑动，立即暂停自动滚动并在右下/底部弹出小巧的 `↓` 回底按钮。
2. **文本输入页（Compose Input）**
   - 避开 `RemoteInput` 在 ColorOS Watch 上的兼容陷阱，采用全屏原生 Compose 页面。
   - 顶部横向可滚动**快捷提示词芯片**（如`精简解释`、`翻译`、`核对步骤`等，支持在配置页自定义）。
   - 高对比度纯黑底 `BasicTextField`（进入自动获取焦点并尝试唤起系统软键盘，支持键盘 `ImeAction.Send`）。
   - 本轮 Agent 开关胶囊 + 始终可触达的独立`发送`按钮。
3. **历史会话页（History）**
   - 按更新时间倒序展示本地会话列表（首条提问摘要 + 相对时间），顶部提供 `+ 新对话`，支持点击恢复续聊与二次确认删除。
4. **设置与模型切换页（Settings）**
   - 1 步切换当前生效的模型、Agent 总开关、4 个工具独立开关（`web_search`、`calculate`、`fetch_webpage`、`get_current_time`）、字号调节（`小 / 中 / 大`）、启动**局域网配置页**、**从本地 JSON 导入配置**（ADB 离线兜底）、清空全部历史。
5. **局域网配置页（LAN Config Server）**
   - 仅在停留本页时启动 `ServerSocket` 监听手表 Wi-Fi IPv4 地址（默认端口 `8765`，被占用时自动回退可用端口）。
   - 每次进入生成随机 6 位 URL Token 与 4 位手工 PIN。
   - 使用 Compose `Canvas` 原生绘制二维码（点击可全屏放大方便手机/电脑扫码），编码 `http://<ip>:<port>/?token=<token>`，同屏展示明文访问地址与 4 位 PIN。
   - 停留本页期间保持屏幕常亮（`FLAG_KEEP_SCREEN_ON`）；离开本页或空闲超过 10 分钟自动关闭服务端释放端口。

### 4.4 60fps 流畅度与增量渲染机制
- **SSE 45ms 合并节流**：
  - 在 `Dispatchers.IO` 协程中读取 OkHttp SSE 字节流，累计 `content`、`reasoning_content`、跨分片 `<think>...</think>` 状态机状态以及按 `index` 聚合的 `tool_calls` 增量片段。
  - 每隔最多 **45ms** 向 UI `StateFlow` 发射一次不可变状态快照（约 22Hz 状态刷新率，留足主线程渲染余量），遇到工具调用完成、流结束或报错则立即刷新。
- **分块增量 Markdown 渲染**：
  - 将正在生成的助手文本按块切分为带有稳定 Key 的不可变 `RenderBlock`（`Heading`、`Paragraph`、`CodeBlock`、`BulletList`、`ThinkingBlock`、`ToolCallCard`），每个 Block 作为 `LazyColumn` 的独立 Item。
  - 流式输出时只有末尾正在增长的 Block 会发生重组，前面已闭合的段落保持 Key 稳定、实现零重组。
  - 行内样式支持 `**粗体**`、`*斜体*`、`` `行内代码` ``、链接文本高亮，以及轻量数学符号 Unicode 美化（如 `\times→×`、`\div→÷`、`\le→≤`、`\ge→≥`、`\ne→≠`、`\pm→±`、`\pi→π`、`\sqrt{x}→√(x)`、`\frac{a}{b}→(a)/(b)`、`^2→²`、`^3→³`）。

### 4.5 OpenAI 轻 Agent 引擎与上下文策略
- **Endpoint 规范化**：根据 `baseUrl` 智能拼接——若已包含 `/chat/completions` 后缀则直接使用，否则自动补齐 `/chat/completions`（兼容带或不带 `/v1` 的常见中转站）。
- **ReAct 工具循环**：
  - 每次用户提问最多执行 **5 轮** 工具调用。
  - 当开启 Agent 模式且当前模型配置 `supportsTools == true` 时，在请求体附带已启用工具的 OpenAI `tools` JSON Schema。
  - 同一轮模型返回多个 `tool_calls` 时，通过 `async`/`awaitAll` 并发执行并实时更新对应 `ToolCallCard` 状态，随后将 `role: "tool"` 结果回传继续推理。
  - **优雅降级**：若接口返回 HTTP 400 且错误信息提示不支持 `tools` / `function`，自动剥离 `tools` 参数重试一次，并在界面给出非阻断轻提示。
  - 点击`停止`时立即取消 OkHttp `Call` 与所属协程 `Job`，保留已输出的文本与工具卡片。
- **【工程决策 · 上下文窗口与历史组装】**：
  - 多轮对话默认保留最近 **12 条消息** 且受约 **16,000 字符**软预算限制（具体条数/预算可在配置页调整），防止长会话撑爆模型上下文或拖慢响应。
  - 对于已经完成的历史轮次，仅回传 `user` 提问与最终 `assistant` 回复，自动过滤早先轮次中冗长的 `tool_calls` 载荷与网页正文抓取结果（当前活跃轮次内保留完整工具轨迹），兼顾多轮连贯性与 Token/带宽成本。
  - 允许在同一会话中途自由切换模型，不强制新建会话。

#### 内置 4 个轻 Agent 工具
1. **`calculate(expression: String, precision: Int? = 12)`**
   - 纯 Kotlin 实现的递归下降表达式解析求值器，设定 1 秒硬执行上限。
   - 支持高精度 `BigDecimal` 精确四则、幂与取模运算（避免 IEEE-754 浮点误差），以及常用科学函数（`sin/cos/tan/asin/acos/atan/sqrt/cbrt/abs/ln/log10/log2/exp/floor/ceil/round`、角度弧度转换 `deg/rad`）、整数阶乘 `fact`、`gcd/lcm`、`nCr/nPr`、数学常量 `pi/e`、进制转换 `toHex/toBin/toOct`、常用物理/单位换算 `convert(value, from, to)`（长度/质量/温度/时间/速度/数据存储/面积/角度）。
2. **`web_search(query: String, max_results: Int? = 4)`**
   - 可插拔搜索后端（在局域网配置页选择）：支持 **Bocha 博查**、**Tavily**、**Serper**、**Brave**、**自定义 SearXNG**，以及免 Key 兜底引擎（DuckDuckGo Lite HTML + Wikipedia API）。
   - 12 秒超时控制，返回精简的 Top N `{title, url, snippet}` JSON。
3. **`fetch_webpage(url: String)`**
   - HTTP GET 请求（10 秒超时、256KB 最大响应体截断保护），本地剥离 `<script>`/`<style>`/HTML 标签并折叠多余空白，提取最多 3,000 字符正文返回给模型。
   - **SSRF 安全防护**：解析目标主机地址并拦截 `localhost`、`127.0.0.0/8`、RFC1918 内网地址段（`10.0.0.0/8`、`172.16.0.0/12`、`192.168.0.0/16`）与链路本地地址（`169.254.0.0/16`），防止网页提示词注入探测手表自身局域网或配置服务。
4. **`get_current_time()`**
   - 获取手表当前本地 ISO-8601 日期时间、星期与时区信息。

### 4.6 配置数据模型、局域网网页与密钥安全
- **【工程决策 · `Provider → Models` 层级数据模型】**：
  - 采用 `Provider`（`id`、`name`、`baseUrl`、`apiKey`、`models: List<ModelConfig>`）层级结构，其中每个 `ModelConfig` 包含 `id`、`displayName`、`modelId`、`supportsTools`、`temperature`、`maxTokens`、`systemPromptOverride`。
  - 配合全局默认 `systemPrompt`（若某模型未设置覆盖值则回落至全局提示词）。同一中转站或官方平台只需填写一次 Base URL 与 Key，即可挂载多个模型；手表端切换列表以扁平化形式直接展示，一触即切。
- **【工程决策 · 校园网 AP 隔离兜底】**：
  - 手表端严格保持极简 5 屏，不在表盘上强行塞入繁琐的 Key 编辑表单。
  - 若遇校园网开启 AP / 客户端隔离导致手机电脑连不上手表配置页，除可用手机开 30 秒热点临时配好外，设置页额外提供**从本地 JSON 导入配置**功能：读取应用专属外部目录（如 `Android/data/<pkg>/files/wristmind-config.json`）通过 `adb push` 放入的配置，实现零网络限制配置与两块手表间快速同步。
- **【工程决策 · 局域网网页鉴权与密钥脱敏/导出】**：
  - **零外链单页应用**：`GET /` 返回内嵌的纯暗色 HTML/CSS/JS 单页，不引用任何外部 CDN，即使处于离线局域网或校园内网也可完整加载；所有 `/api/*` 接口强校验 Session Token 或 4 位 PIN（未授权一律返回 `401`）。
  - **主要接口**：
    - `GET /`：局域网配置 SPA 页面
    - `POST /api/auth`：校验 4 位 PIN 并颁发会话 Token
    - `GET /api/config`：返回当前配置；已有 API Key 以脱敏形式返回（如 `sk-****abcd` + `hasApiKey: true`），避免局域网明文回传
    - `POST /api/config`：保存 Provider/模型列表、默认激活模型、搜索源与 Key、快捷提示词、全局系统提示词、历史预算与可选 HTTP 代理；若前端提交脱敏占位符则保留本地原有密钥不覆盖
    - `POST /api/test-model`：由手表端根据 `providerId` 读取本地真实密钥，向目标模型发送一次极简非流式测试请求（`max_tokens: 5`），将真实延迟与通断报错回传浏览器
    - `GET /api/export` & `POST /api/import`：导出默认返回**脱敏 JSON**；网页界面提供显式勾选开关“包含明文 API Key（用于迁移到另一块手表）”，方便在 Galaxy Watch 6 与 OPPO Watch 4 Pro 之间一键克隆配置
  - **本地加密与代理**：API Key 与搜索 Key 在本地使用 Android Keystore AES-GCM 加密存储（针对部分 API 30 手表固件可能抛出的 `KeyStoreException` 提供安全降级混淆兜底）；可选配置全局 HTTP 代理（`host:port` 及可选用户名/密码），仅注入用于请求大模型与搜索的 `OkHttpClient`，不影响局域网配置服务。

### 4.7 界面语言与本地化
- **【工程决策 · 简体中文为一等体验】**：手表全套界面文案、默认快捷提示词芯片、工具状态提示、错误信息与内置局域网配置网页均以**简体中文**作为一等体验（针对 378×496 与 432×432 小屏精心控制 2–4 字短标签，确保圆屏和方屏均不截断），同时在 Android 端规范使用 `strings.xml` 资源结构，方便未来扩展英文界面。

---

## 5. 留给实现阶段决定的细节 (What's Left to the Builder)

- 具体应用包名（如 `com.wristmind.app`）
- OLED 纯黑主题（`#000000` 背景）的强调色板与排版字号精确数值
- 矢量图标（Vector Drawables）与启动器图标设计
- Gradle Version Catalog (`libs.versions.toml`) 模块与依赖组织方式
- Room 具体 Entity / DAO 建表索引细节与单元测试 Fixture 数据

---

## 6. 验证方案 (Verification Plan)

1. **JVM 单元测试**：
   - `MathEngineTest`：覆盖精确 `BigDecimal` 算术、科学函数、进制与单位换算、异常/超时保护。
   - `SseParserTest`：覆盖分片 SSE、`reasoning_content`、跨分片 `<think>...</think>` 状态机、`tool_calls` 增量拼接。
   - `AgentLoopTest`：基于 OkHttp `MockWebServer` 验证多轮 ReAct、并发工具调用、HTTP 400 自动降级重试、历史消息截断与旧轮次工具结果清理。
   - `MarkdownParserTest`：覆盖分块切分稳定性、行内样式与轻量数学符号美化。
   - `LanConfigServerTest`：覆盖 Token/PIN 401 鉴权、配置脱敏回传/保留合并、导出明文开关与生命周期关闭。
2. **构建与产物检查**：
   - 执行 `./gradlew testDebugUnitTest assembleDebug assembleRelease`。
   - 检查合并后的 `AndroidManifest.xml` 与 Release APK（R8 混淆压缩后），确认 `minSdk=30`、`com.google.android.wearable` 为 `required="false"`、`android.hardware.type.watch` 为 `required="false"`、且产物中无任何 GMS 相关类。
3. **真机安装验证（可选）**：
   - 若用户连接 Galaxy Watch 6 或 OPPO Watch 4 Pro，通过 `adb install` 实装并验证局域网配置扫码、表圈/表冠滚动与独立 Wi-Fi 轻 Agent 对话。
