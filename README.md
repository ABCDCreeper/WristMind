# WristMind

WristMind 是一款面向智能手表的独立端侧 AI 助手与轻量 Agent（Zero-GMS），同时适配 **Samsung Galaxy Watch 6（One UI 8 / Wear OS 6，圆形屏幕）** 与 **OPPO Watch 4 Pro（ColorOS Watch 3.0，矩形屏幕）**。

核心特性：
- 零 Google Play Services（GMS）依赖，支持独立运行
- 支持 OpenAI 兼容接口（SSE 流式输出、Markdown 渲染、思考过程折叠）
- 内置轻量 Agent 工具调用（联网搜索、网页抓取、本地数学计算、时间查询）
- 局域网网页配置（扫码直连 / 4 位 PIN 验证）及校园网 AP 隔离下的 ADB JSON 导入兜底

---

## 1. 构建与测试

在项目根目录执行以下命令运行全部单元测试并构建 Debug / Release APK：

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

构建产物路径：
- Debug APK（已内置测试签名，可直接 ADB 安装）：`app/build/outputs/apk/debug/app-debug.apk`
- Release APK（已启用 R8 混淆与资源压缩，未签名）：`app/build/outputs/apk/release/app-release-unsigned.apk`

> 如需安装 Release APK，请先使用 `apksigner` 或在 `app/build.gradle.kts` 中配置正式签名后再执行 `adb install`。日常侧载测试可直接使用 `app-debug.apk`。

---

## 2. 安装指南

### 2.1 Samsung Galaxy Watch 6（One UI 8 / Wear OS 6）无线 ADB 安装

1. 在手表上打开 **设置 → 关于手表 → 软件信息**，连续点击 **软件版本** 直到开启 **开发者模式**。
2. 返回 **设置 → 开发者选项**，开启 **ADB 调试** 与 **无线调试**（确保手表与电脑连接同一 Wi-Fi）。
3. 若首次连接，进入 **无线调试 → 配对新设备**，查看配对 IP、端口和配对码，在电脑终端执行：
   ```bash
   adb pair <手表IP>:<配对端口>
   # 按提示输入 6 位配对码
   ```
4. 使用无线调试主界面显示的端口连接手表并安装：
   ```bash
   adb connect <手表IP>:<连接端口>
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

### 2.2 OPPO Watch 4 Pro（ColorOS Watch 3.0）ADB 侧载安装

1. 在手表上打开 **设置 → 关于手表**，连续点击 **版本号** 开启 **开发者模式**。
2. 进入 **设置 → 系统 → 开发者选项**（或 **更多设置 → 开发者选项**），开启 **ADB 调试**（有线充电底座连接电脑）或 **无线调试 / 网络 ADB 调试**。
3. 通过磁吸充电底座 USB 连接电脑，或使用 `adb connect <手表IP>:<端口>` 连接后确认设备在线并安装：
   ```bash
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

> 若出现 `INSTALL_FAILED_USER_RESTRICTED` 或类似权限提示，请在手表屏幕或系统安全设置中确认允许 USB / ADB 安装应用。

---

## 3. 配置模型与 Agent

### 3.1 局域网网页配置（推荐）

1. 确保手表与手机 / 电脑处于同一可互通的 Wi-Fi 局域网。
2. 在手表上进入 **设置 → 局域网配置**，应用会启动本地配置服务（默认端口 `8765`）并在表盘展示 **二维码**、**4 位 PIN 码** 及访问地址（如 `http://192.168.1.23:8765`）。
3. 使用手机扫码（携带一次性 Token 自动登录），或在浏览器打开页面并输入手表上的 **4 位 PIN 码**。
4. 在网页端配置 OpenAI 兼容服务商（Base URL、API Key、模型列表）、系统提示词、快捷指令、搜索服务及代理后，可先点击测试连接，再保存并实时同步回手表（密钥将通过 Android Keystore 加密存储）。

### 3.2 校园网 / 企业网 AP 隔离兜底（ADB 推送 JSON）

当所处网络开启了客户端隔离（AP Isolation），手机或电脑无法直连手表 IP 时，可直接通过 ADB 推送配置文件并在手表端导入：

1. 在电脑上准备配置文件 `wristmind-config.json`（示例见下文），执行推送命令：
   ```bash
   adb push wristmind-config.json /sdcard/Android/data/com.wristmind.app/files/wristmind-config.json
   ```
2. 在手表上进入 **设置**，滑到底部点击 **导入本地 JSON**，应用会读取该路径下的 `wristmind-config.json`（上限 1 MB）并加密保存。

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
  "globalSystemPrompt": "你是一个运行在智能手表上的 AI 助手。请用简洁清晰的中文回答，控制篇幅，重点突出，适合小屏幕快速阅读。",
  "quickPrompts": [
    {
      "id": "concise",
      "label": "精简解释",
      "prompt": "请用简明扼要的话解释以下内容，适合手表屏幕阅读：",
      "autoSend": false
    }
  ],
  "agentEnabled": true,
  "toolToggles": {
    "webSearch": true,
    "calculate": true,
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
  "fontScale": "MEDIUM"
}
```
