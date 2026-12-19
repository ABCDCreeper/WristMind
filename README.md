# WristMind

WristMind 是一款面向智能手表的独立端侧 AI 助手与轻量 Agent（Zero-GMS），同时适配 **Samsung Galaxy Watch 6（One UI 8 / Wear OS 6，圆形屏幕）** 与 **OPPO Watch 4 Pro（ColorOS Watch 3.0，矩形屏幕）**。

## 下载安装

- **微思应用商店（推荐手表直接下载）**：https://apk.wysteam.cn/app/?id=3143
- **GitHub Releases（自动测试构建的签名 Release APK）**：https://github.com/ABCDCreeper/WristMind/releases/latest

## 核心特性

- **零 GMS 依赖，独立 Wi-Fi 运行**：兼容 Wear OS 与 ColorOS Watch 双端自适应布局（圆屏 / 方屏 + 表冠旋转滚动 + 原生震动反馈）。
- **OpenAI 兼容接口 + 一键拉取模型列表**：
  - 支持 SSE 流式输出、Incremental Markdown 渲染、思考过程折叠。
  - 支持通过局域网网页端（多选搜索筛选 + 批量导入）或手表端设置页直接请求 `GET /v1/models` 拉取并启用远端模型。
- **轻量 ReAct Agent 工具调用**：
  - **国内直连免 Key 联网搜索**（`web_search`）：内置四级有序回退链（`360 搜索` → `必应中文 RSS` → `DuckDuckGo Lite` → `维基百科`），也支持配置博查 / Tavily / Serper / Brave / 自建 SearXNG。
  - **网页正文抓取**（`fetch_webpage`）：带 SSRF 防护与响应体大小上限。
  - **精确计算与单位换算**（`calculate`）：基于确定性 `BigDecimal` 引擎。
  - **中英作文字数/词数统计**（`count_text`）：按考场稿纸口径统计中文字符或英文单词，配合段落明细与目标容差提示模型先核验再输出终稿。
  - **当前时间查询**（`get_current_time`）。
- **长文沉浸阅读与同会话树状分支**：
  - **沉浸阅读页**：无气泡全屏正文阅读，自动防息屏（退出立即恢复省电），实时显示 `第 X/N 段` 与中英字/词数统计，支持 `A- / 回顶 / A+`。
  - **树状分支回滚（Room v2）**：任意助手回复下方支持 **阅读 / 重试 / 分支**，点击历史提问气泡支持 **改问**，多版本节点显示 `‹ 1/2 ›` 自由切换，完整保留所有历史版本。
- **校园学习与快捷体验**：
  - **高中理化生公式美化**：支持分数、根号、上标、Unicode 下标（`H₂O`、`Ca(OH)₂`、`aₙ₊₁`）、化学/几何符号（`⇌`、`↑`、`↓`、`∵`、`∴`、`△`、`∠`、`⊥`、`∥`、`≅`、`°`）及 `\text` / `\ce` / `\left` / `\right` 清理（不误伤 `snake_case`）。
  - **一键追问胶囊**：最新一条回复底部提供 `精简点` / `换个例子` / `查字数`。
  - **场景预设切换**：手表设置页、空对话页与网页端可一键切换 `通用 / 语文 / 英语 / 理科`。
  - **Wear OS 快捷入口卡片（Tile）**：右滑表盘一步进入 `提问 / 语文作文 / 英语作文 / 继续对话`（无 GMS 手表自动安全忽略）。
- **局域网网页配置与 AP 隔离兜底**：扫码直连 / 4 位 PIN 验证，支持密钥脱敏保存、代理配置、JSON 导入/导出与 Android Keystore 加密存储。

---

## 1. 构建与测试

在项目根目录执行以下命令运行全部单元测试并构建 Debug / Release APK（`versionName` 与 `versionCode` 自动按编译时间生成）：

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

构建产物路径：
- Debug APK（已内置测试签名，可直接 ADB 安装）：`app/build/outputs/apk/debug/app-debug.apk`
- Release APK（已启用 R8 混淆与资源压缩）：
  - 若根目录配置了 `keystore.properties`（字段：`storeFile`、`storePassword`、`keyAlias`、`keyPassword`），自动输出已签名 `app/build/outputs/apk/release/app-release.apk`。
  - 否则输出未签名 `app/build/outputs/apk/release/app-release-unsigned.apk`。

### GitHub Actions 自动测试与发布

- 推送到 `main` 分支（或手动触发 `workflow_dispatch`）时，会先运行 `./gradlew testDebugUnitTest`；测试通过后自动构建 Release APK 并发布以 `v<versionName>` 命名的 GitHub Release。
- 面向 `main` 的 Pull Request 会自动运行单元测试。
- 在仓库 Secrets 中配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 后会自动签名 Release APK（Fork 仓库未配置时会回退为构建未签名 APK）。

---

## 2. 安装指南

### 2.1 Samsung Galaxy Watch 6（One UI 8 / Wear OS 6）无线 ADB 安装

1. 在手表上打开 **设置 → 关于手表 → 软件信息**，连续点击 **软件版本** 开启 **开发者模式**。
2. 返回 **设置 → 开发者选项**，开启 **ADB 调试** 与 **无线调试**（确保手表与电脑在同一 Wi-Fi）。
3. 首次连接时进入 **无线调试 → 配对新设备**，执行：
   ```bash
   adb pair <手表IP>:<配对端口>
   # 按提示输入 6 位配对码
   ```
4. 连接手表并安装：
   ```bash
   adb connect <手表IP>:<连接端口>
   adb install -r app/build/outputs/apk/release/app-release.apk
   # 可选：切换至固定 TCP 端口 5555（重启手表前有效）
   adb tcpip 5555
   ```
5. （可选）在表盘向左滑到最右侧 **添加卡片**，添加 **WristMind 快捷入口**。

### 2.2 OPPO Watch 4 Pro（ColorOS Watch 3.0）ADB 侧载安装

1. 在手表上打开 **设置 → 关于手表**，连续点击 **版本号** 开启 **开发者模式**。
2. 进入 **设置 → 系统 → 开发者选项**（或 **更多设置 → 开发者选项**），开启 **ADB 调试** 或 **无线调试**。
3. 通过磁吸充电底座 USB 或 `adb connect <手表IP>:<端口>` 连接后安装：
   ```bash
   adb devices
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

> 若出现 `INSTALL_FAILED_USER_RESTRICTED` 或类似提示，请在手表屏幕或系统安全设置中允许 ADB 安装应用。

---

## 3. 配置模型与 Agent

### 3.1 局域网网页配置（推荐）

1. 确保手表与手机 / 电脑处于同一可互通的 Wi-Fi 局域网。
2. 在手表上进入 **设置 → 局域网配置**，应用会在本地端口 `8765` 启动配置服务并显示 **二维码**、**4 位 PIN 码** 及访问地址。
3. 使用手机扫码（自动携带会话 Token）或在浏览器打开地址并输入 **4 位 PIN 码**。
4. 添加 OpenAI 兼容服务商后，可点击 **获取模型列表** 搜索并批量勾选远端模型，测试连接后保存到手表。

### 3.2 校园网 AP 隔离兜底（ADB 推送 JSON）

当 Wi-Fi 开启客户端隔离时，可直接推送配置文件并在手表 **设置 → 导入本地 JSON** 读取：

```bash
adb push wristmind-config.json /sdcard/Android/data/com.wristmind.app/files/wristmind-config.json
```

#### `wristmind-config.json` 示例

```json
{
  "providers": [
    {
      "id": "openai-default",
      "name": "OpenAI Compatible",
      "baseUrl": "https://api.openai.com/v1",
      "apiKey": "sk-your-api-key",
      "models": [
        {
          "id": "gpt-4o-mini",
          "displayName": "GPT-4o mini",
          "modelId": "gpt-4o-mini",
          "supportsTools": true,
          "temperature": 0.7,
          "maxTokens": 2048
        }
      ]
    }
  ],
  "activeProviderId": "openai-default",
  "activeModelId": "gpt-4o-mini",
  "globalSystemPrompt": "你是一个运行在智能手表上的 AI 助手。平时请用简洁清晰的中文回答，重点突出，适合小屏幕阅读。",
  "quickPrompts": [
    {
      "id": "zh_essay",
      "label": "语文作文",
      "prompt": "请写一篇约850字的语文议论文，观点与结构清晰、合理分段，输出终稿前先调用 count_text 核对字数。题目/材料：",
      "autoSend": false
    },
    {
      "id": "en_essay",
      "label": "英语作文",
      "prompt": "请写一篇约180词的英语作文，结构清晰、合理分段，输出终稿前先调用 count_text 核对词数。题目/要求：",
      "autoSend": false
    }
  ],
  "agentEnabled": true,
  "toolToggles": {
    "webSearch": true,
    "calculate": true,
    "countText": true,
    "fetchWebpage": true,
    "getCurrentTime": true
  },
  "searchConfig": {
    "provider": "FREE_FALLBACK",
    "apiKey": "",
    "searxngUrl": ""
  },
  "proxyConfig": {
    "enabled": false,
    "host": "",
    "port": 0,
    "username": "",
    "password": ""
  },
  "fontScale": "MEDIUM",
  "activePromptPreset": "GENERAL"
}
```
