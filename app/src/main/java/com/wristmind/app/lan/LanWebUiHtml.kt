package com.wristmind.app.lan

object LanWebUiHtml {
    const val HTML: String = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0">
<title>WristMind 腕智 · 局域网配置</title>
<style>
:root {
  --bg: #0b0e14;
  --surface: #141923;
  --surface-2: #1b2230;
  --border: #283246;
  --text: #eef2f7;
  --muted: #94a3b8;
  --accent: #38bdf8;
  --accent-strong: #0ea5e9;
  --ok: #22c55e;
  --err: #ef4444;
  --warn: #f59e0b;
  --radius: 12px;
}
* { box-sizing: border-box; }
html, body {
  margin: 0;
  padding: 0;
  background: var(--bg);
  color: var(--text);
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif;
  line-height: 1.5;
  -webkit-font-smoothing: antialiased;
}
.hidden { display: none !important; }
.container {
  max-width: 920px;
  margin: 0 auto;
  padding: 16px 16px 88px;
}
.header {
  position: sticky;
  top: 0;
  z-index: 20;
  background: rgba(11, 14, 20, 0.92);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--border);
  padding: 12px 16px;
}
.header-inner {
  max-width: 920px;
  margin: 0 auto;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
}
.brand-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--ok);
  box-shadow: 0 0 8px var(--ok);
}
.brand-title {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.2px;
}
.brand-sub {
  font-size: 12px;
  color: var(--muted);
}
.tabs {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding: 12px 0 6px;
  scrollbar-width: none;
}
.tabs::-webkit-scrollbar { display: none; }
.tab-btn {
  flex: 0 0 auto;
  padding: 9px 14px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--muted);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.tab-btn.active {
  background: rgba(56, 189, 248, 0.16);
  border-color: var(--accent);
  color: var(--accent);
}
.card {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 16px;
  margin-top: 14px;
}
.subcard {
  background: var(--surface-2);
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 12px;
  margin-top: 10px;
}
.card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 12px;
}
.card-title {
  font-size: 15px;
  font-weight: 700;
}
.muted {
  color: var(--muted);
  font-size: 12px;
}
.grid-2 {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 12px;
}
.grid-3 {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 10px;
}
.field {
  display: flex;
  flex-direction: column;
  gap: 5px;
  margin-top: 8px;
}
.field label {
  font-size: 12px;
  color: var(--muted);
  font-weight: 600;
}
input[type="text"],
input[type="password"],
input[type="number"],
input[type="url"],
select,
textarea {
  width: 100%;
  background: #0d121b;
  color: var(--text);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 9px 11px;
  font-size: 14px;
  outline: none;
}
input:focus, select:focus, textarea:focus {
  border-color: var(--accent);
}
textarea {
  min-height: 82px;
  resize: vertical;
  font-family: inherit;
}
.row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.row-between {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 8px 13px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--surface-2);
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  min-height: 36px;
}
.btn:hover { border-color: #3b4963; }
.btn:disabled { opacity: 0.55; cursor: not-allowed; }
.btn-primary {
  background: var(--accent-strong);
  border-color: var(--accent-strong);
  color: #04131f;
}
.btn-primary:hover { background: var(--accent); border-color: var(--accent); }
.btn-danger {
  background: rgba(239, 68, 68, 0.14);
  border-color: rgba(239, 68, 68, 0.4);
  color: #fca5a5;
}
.btn-ok {
  background: rgba(34, 197, 94, 0.15);
  border-color: rgba(34, 197, 94, 0.45);
  color: #86efac;
}
.btn-sm {
  padding: 5px 10px;
  font-size: 12px;
  min-height: 30px;
}
.check-row {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  cursor: pointer;
  user-select: none;
}
.check-row input[type="checkbox"],
.check-row input[type="radio"] {
  width: 16px;
  height: 16px;
  accent-color: var(--accent);
}
.badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}
.badge-active {
  background: rgba(56, 189, 248, 0.18);
  color: var(--accent);
  border: 1px solid rgba(56, 189, 248, 0.45);
}
.test-msg {
  font-size: 12px;
  padding: 4px 8px;
  border-radius: 6px;
}
.test-ok {
  background: rgba(34, 197, 94, 0.14);
  color: #86efac;
}
.test-err {
  background: rgba(239, 68, 68, 0.14);
  color: #fca5a5;
}
.auth-wrap {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}
.auth-card {
  width: 100%;
  max-width: 380px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 16px;
  padding: 24px;
}
.pin-input {
  text-align: center;
  font-size: 24px;
  letter-spacing: 8px;
  font-weight: 700;
}
.toast {
  position: fixed;
  left: 50%;
  bottom: 20px;
  transform: translateX(-50%);
  z-index: 50;
  padding: 10px 16px;
  border-radius: 999px;
  background: #1e293b;
  border: 1px solid var(--border);
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.45);
}
.toast.ok { border-color: var(--ok); color: #bbf7d0; }
.toast.err { border-color: var(--err); color: #fecaca; }
.preset-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.code-box {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.model-picker {
  background: var(--surface-2);
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 12px;
  margin-top: 10px;
}
.model-picker-list {
  max-height: 240px;
  overflow-y: auto;
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.model-picker-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 8px;
  border-radius: 8px;
  background: #0d121b;
  border: 1px solid var(--border);
  font-size: 13px;
}
.model-picker-item code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}
</style>
</head>
<body>

<div id="auth-view" class="auth-wrap">
  <div class="auth-card">
    <h2 style="margin:0 0 6px;font-size:20px;">WristMind 腕智配网</h2>
    <p class="muted" style="margin:0 0 16px;">请输入手表屏幕上显示的 4 位配对 PIN 码以解锁配置管理。</p>
    <form id="auth-form">
      <div class="field">
        <label for="pin-input">4 位 PIN 码</label>
        <input id="pin-input" class="pin-input" type="text" inputmode="numeric" maxlength="4" autocomplete="one-time-code" placeholder="0000" required>
      </div>
      <div id="auth-error" class="test-msg test-err hidden" style="margin-top:10px;"></div>
      <button type="submit" class="btn btn-primary" style="width:100%;margin-top:14px;min-height:42px;">解锁配置</button>
    </form>
  </div>
</div>

<div id="app-view" class="hidden">
  <header class="header">
    <div class="header-inner">
      <div class="brand">
        <span class="brand-dot"></span>
        <div>
          <div class="brand-title">WristMind 腕智 · 局域网配置</div>
          <div class="brand-sub" id="active-summary">未选择默认模型</div>
        </div>
      </div>
      <div class="row">
        <button type="button" class="btn" id="btn-reload">重新读取</button>
        <button type="button" class="btn btn-primary" id="btn-save-all">保存配置到手表</button>
      </div>
    </div>
  </header>

  <main class="container">
    <nav class="tabs" role="tablist">
      <button type="button" class="tab-btn active" data-tab="providers">模型服务商</button>
      <button type="button" class="tab-btn" data-tab="search">搜索与工具</button>
      <button type="button" class="tab-btn" data-tab="prompts">提示词与参数</button>
      <button type="button" class="tab-btn" data-tab="network">代理与导入导出</button>
    </nav>

    <section id="tab-providers" class="tab-panel">
      <div class="card">
        <div class="card-head">
          <div>
            <div class="card-title">OpenAI 兼容服务商与模型</div>
            <div class="muted">支持配置多个服务商与模型；API Key 已脱敏显示，留空或保持 **** 将保留手表中的原密钥。</div>
          </div>
          <button type="button" class="btn btn-primary" id="btn-add-provider">+ 添加服务商</button>
        </div>
        <div class="preset-row">
          <span class="muted" style="line-height:30px;">快速预设：</span>
          <button type="button" class="btn btn-sm preset-btn" data-name="OpenAI" data-url="https://api.openai.com/v1" data-model="gpt-4o-mini">OpenAI</button>
          <button type="button" class="btn btn-sm preset-btn" data-name="DeepSeek" data-url="https://api.deepseek.com/v1" data-model="deepseek-chat">DeepSeek</button>
          <button type="button" class="btn btn-sm preset-btn" data-name="通义千问" data-url="https://dashscope.aliyuncs.com/compatible-mode/v1" data-model="qwen-plus">通义千问</button>
          <button type="button" class="btn btn-sm preset-btn" data-name="OpenRouter" data-url="https://openrouter.ai/api/v1" data-model="openai/gpt-4o-mini">OpenRouter</button>
          <button type="button" class="btn btn-sm preset-btn" data-name="本地 Ollama" data-url="http://192.168.1.100:11434/v1" data-model="qwen2.5:7b">Ollama</button>
        </div>
      </div>
      <div id="providers-list"></div>
    </section>

    <section id="tab-search" class="tab-panel hidden">
      <div class="card">
        <div class="card-head">
          <div>
            <div class="card-title">Agent 工具调用开关</div>
            <div class="muted">控制大模型是否可在回答过程中调用本地或联网工具。</div>
          </div>
        </div>
        <div class="row" style="margin-bottom:10px;">
          <label class="check-row"><input type="checkbox" id="cfg-agent-enabled"> 启用 Agent 多轮工具调用</label>
        </div>
        <div class="grid-2">
          <label class="check-row"><input type="checkbox" id="tool-web-search"> 联网搜索 (web_search)</label>
          <label class="check-row"><input type="checkbox" id="tool-fetch-webpage"> 网页正文抓取 (fetch_webpage)</label>
          <label class="check-row"><input type="checkbox" id="tool-calculate"> 本地精确计算 (calculate)</label>
          <label class="check-row"><input type="checkbox" id="tool-count-text"> 统计字数/词数 (count_text)</label>
          <label class="check-row"><input type="checkbox" id="tool-current-time"> 获取当前时间 (get_current_time)</label>
        </div>
      </div>

      <div class="card">
        <div class="card-head">
          <div>
            <div class="card-title">联网搜索引擎配置</div>
            <div class="muted">默认使用国内直连免 Key 搜索（360 搜索 / 必应中文）；如需更稳定检索可填写 Bocha、Tavily、Serper、Brave 或自建 SearXNG。</div>
          </div>
        </div>
        <div class="field">
          <label for="search-provider">搜索提供方</label>
          <select id="search-provider">
            <option value="FREE_FALLBACK">内置免费搜索（国内直连：360 / 必应，免 Key）</option>
            <option value="BOCHA">博查搜索 (Bocha)</option>
            <option value="TAVILY">Tavily Search</option>
            <option value="SERPER">Serper (Google)</option>
            <option value="BRAVE">Brave Search</option>
            <option value="SEARXNG">自建 SearXNG 实例</option>
          </select>
        </div>
        <div class="field" id="search-key-wrap">
          <label for="search-api-key">搜索 API Key</label>
          <div class="row">
            <input type="text" id="search-api-key" placeholder="输入新 Key，留空或 **** 保持原密钥" style="flex:1;">
            <button type="button" class="btn btn-sm btn-danger" id="btn-clear-search-key">清空</button>
          </div>
        </div>
        <div class="field" id="search-searxng-wrap">
          <label for="search-searxng-url">SearXNG 服务地址</label>
          <input type="url" id="search-searxng-url" placeholder="例如 http://192.168.1.20:8080">
        </div>
      </div>
    </section>

    <section id="tab-prompts" class="tab-panel hidden">
      <div class="card">
        <div class="card-head">
          <div class="card-title">全局系统提示词与上下文预算</div>
        </div>
        <div class="field">
          <label for="global-system-prompt">全局 System Prompt（模型未单独覆盖时生效）</label>
          <textarea id="global-system-prompt" rows="4"></textarea>
        </div>
        <div class="grid-3" style="margin-top:8px;">
          <div class="field">
            <label for="max-history-messages">历史消息条数上限</label>
            <input type="number" id="max-history-messages" min="1" max="100">
          </div>
          <div class="field">
            <label for="max-history-chars">历史字符数预算</label>
            <input type="number" id="max-history-chars" min="500" max="200000" step="500">
          </div>
          <div class="field">
            <label for="max-agent-rounds">Agent 最大工具轮次</label>
            <input type="number" id="max-agent-rounds" min="1" max="15">
          </div>
        </div>
        <div class="grid-2" style="margin-top:8px;">
          <div class="field">
            <label for="prompt-preset">场景预设</label>
            <select id="prompt-preset">
              <option value="GENERAL">通用</option>
              <option value="CHINESE_ESSAY">语文议论文（850字）</option>
              <option value="ENGLISH_ESSAY">英语作文（180词）</option>
              <option value="STEM_SOLVER">理科解题</option>
            </select>
          </div>
          <div class="field">
            <label for="font-scale">手表正文显示字号</label>
            <select id="font-scale">
              <option value="SMALL">小 (Compact)</option>
              <option value="MEDIUM">中 (默认)</option>
              <option value="LARGE">大 (易读)</option>
            </select>
          </div>
        </div>
      </div>

      <div class="card">
        <div class="card-head">
          <div>
            <div class="card-title">快捷指令模板 (Quick Prompts)</div>
            <div class="muted">显示在手表对话首页，支持一键填入或直接发送。</div>
          </div>
          <button type="button" class="btn btn-primary btn-sm" id="btn-add-prompt">+ 添加快捷指令</button>
        </div>
        <div id="quick-prompts-list"></div>
      </div>
    </section>

    <section id="tab-network" class="tab-panel hidden">
      <div class="card">
        <div class="card-head">
          <div>
            <div class="card-title">HTTP 代理配置</div>
            <div class="muted">用于手表端发起模型请求与联网工具请求（例如局域网代理端口）。</div>
          </div>
        </div>
        <label class="check-row"><input type="checkbox" id="proxy-enabled"> 启用 HTTP 代理</label>
        <div class="grid-2" style="margin-top:8px;">
          <div class="field">
            <label for="proxy-host">代理主机 IP / 域名</label>
            <input type="text" id="proxy-host" placeholder="192.168.1.10">
          </div>
          <div class="field">
            <label for="proxy-port">端口 (1-65535)</label>
            <input type="number" id="proxy-port" min="0" max="65535" placeholder="7890">
          </div>
          <div class="field">
            <label for="proxy-username">用户名（可选）</label>
            <input type="text" id="proxy-username" placeholder="留空表示无认证">
          </div>
          <div class="field">
            <label for="proxy-password">密码（可选）</label>
            <div class="row">
              <input type="text" id="proxy-password" placeholder="留空或 **** 保持原密码" style="flex:1;">
              <button type="button" class="btn btn-sm btn-danger" id="btn-clear-proxy-pass">清空</button>
            </div>
          </div>
        </div>
      </div>

      <div class="card">
        <div class="card-head">
          <div>
            <div class="card-title">配置导出（备份 / 迁移）</div>
            <div class="muted">默认导出会自动脱敏清除所有密钥；仅在迁移到另一块手表时按需勾选明文密钥。</div>
          </div>
        </div>
        <div class="row-between" style="margin-top:6px;">
          <label class="check-row">
            <input type="checkbox" id="export-include-secrets">
            <span>包含明文 API Key（用于双表迁移）</span>
          </label>
          <button type="button" class="btn btn-primary" id="btn-export">导出配置 JSON</button>
        </div>
        <textarea id="export-preview" class="code-box hidden" rows="5" readonly style="margin-top:10px;"></textarea>
      </div>

      <div class="card">
        <div class="card-head">
          <div>
            <div class="card-title">配置导入（恢复 JSON）</div>
            <div class="muted">选择导出的 JSON 文件或直接粘贴 JSON 内容，校验通过后将覆盖手表当前配置。</div>
          </div>
        </div>
        <div class="row" style="margin-bottom:8px;">
          <input type="file" id="import-file" accept=".json,application/json" style="max-width:280px;">
        </div>
        <textarea id="import-json-text" class="code-box" rows="6" placeholder="粘贴 WristMind 配置 JSON..."></textarea>
        <div class="row" style="margin-top:10px;justify-content:flex-end;">
          <button type="button" class="btn btn-ok" id="btn-import">导入并应用配置</button>
        </div>
      </div>
    </section>
  </main>
</div>

<div id="toast" class="toast hidden"></div>

<script>
(function () {
  var CLEAR_SENTINEL = "__CLEAR__";
  var authToken = "";
  var configState = null;
  var testResults = {};
  var fetchedModelsByProvider = {};

  function byId(id) { return document.getElementById(id); }

  function showToast(msg, kind) {
    var el = byId("toast");
    el.textContent = msg;
    el.className = "toast " + (kind === "err" ? "err" : "ok");
    clearTimeout(showToast._timer);
    showToast._timer = setTimeout(function () {
      el.className = "toast hidden";
    }, 3200);
  }

  function makeId(prefix) {
    return prefix + "_" + Date.now().toString(36) + "_" + Math.random().toString(36).slice(2, 6);
  }

  function clone(obj) {
    return JSON.parse(JSON.stringify(obj));
  }

  function apiFetch(path, options) {
    var opts = options || {};
    var headers = Object.assign({}, opts.headers || {});
    if (authToken) {
      headers["X-Auth-Token"] = authToken;
    }
    return fetch(path, Object.assign({}, opts, {
      headers: headers,
      credentials: "same-origin"
    }));
  }

  function switchAuthMode(authenticated) {
    if (authenticated) {
      byId("auth-view").classList.add("hidden");
      byId("app-view").classList.remove("hidden");
    } else {
      byId("app-view").classList.add("hidden");
      byId("auth-view").classList.remove("hidden");
      byId("pin-input").focus();
    }
  }

  function handleUnauthorized() {
    authToken = "";
    sessionStorage.removeItem("wm_token");
    switchAuthMode(false);
  }

  function readErrorMessage(resp) {
    return resp.text().then(function (raw) {
      if (raw) {
        try {
          var body = JSON.parse(raw);
          if (body && (body.message || body.error)) {
            return body.message || body.error;
          }
        } catch (_) {}
        return raw;
      }
      return "HTTP " + resp.status;
    });
  }

  function updateActiveSummary() {
    var el = byId("active-summary");
    if (!configState) {
      el.textContent = "未加载配置";
      return;
    }
    var p = (configState.providers || []).find(function (x) { return x.id === configState.activeProviderId; });
    var m = p ? (p.models || []).find(function (x) { return x.id === configState.activeModelId; }) : null;
    if (p && m) {
      el.textContent = "当前模型：" + p.name + " / " + (m.displayName || m.modelId);
    } else {
      el.textContent = "当前尚未选择默认模型";
    }
  }

  function renderProviders() {
    var container = byId("providers-list");
    container.innerHTML = "";
    var providers = configState.providers || [];
    if (providers.length === 0) {
      var empty = document.createElement("div");
      empty.className = "card";
      empty.innerHTML = '<div class="muted">暂无服务商。请点击上方“+ 添加服务商”或选择快速预设开始配置。</div>';
      container.appendChild(empty);
      return;
    }

    providers.forEach(function (provider, pIdx) {
      var card = document.createElement("div");
      card.className = "card";

      var head = document.createElement("div");
      head.className = "card-head";

      var titleWrap = document.createElement("div");
      titleWrap.className = "row";
      var title = document.createElement("span");
      title.className = "card-title";
      title.textContent = provider.name || ("服务商 #" + (pIdx + 1));
      titleWrap.appendChild(title);
      if (configState.activeProviderId === provider.id) {
        var badge = document.createElement("span");
        badge.className = "badge badge-active";
        badge.textContent = "当前使用";
        titleWrap.appendChild(badge);
      }

      var headBtns = document.createElement("div");
      headBtns.className = "row";
      var fetchModelsBtn = document.createElement("button");
      fetchModelsBtn.type = "button";
      fetchModelsBtn.className = "btn btn-sm btn-ok";
      var pickerState = fetchedModelsByProvider[provider.id];
      fetchModelsBtn.disabled = Boolean(pickerState && pickerState.loading);
      fetchModelsBtn.textContent = (pickerState && pickerState.loading) ? "获取中..." : "获取模型列表";
      fetchModelsBtn.onclick = function () {
        fetchProviderModels(provider);
      };
      var addModelBtn = document.createElement("button");
      addModelBtn.type = "button";
      addModelBtn.className = "btn btn-sm btn-primary";
      addModelBtn.textContent = "+ 添加模型";
      addModelBtn.onclick = function () {
        var newModel = {
          id: makeId("m"),
          displayName: "新模型",
          modelId: "",
          supportsTools: true,
          temperature: 0.7,
          maxTokens: 2048,
          systemPromptOverride: null
        };
        provider.models.push(newModel);
        if (!configState.activeProviderId || !configState.activeModelId) {
          configState.activeProviderId = provider.id;
          configState.activeModelId = newModel.id;
        }
        renderProviders();
        updateActiveSummary();
      };

      var delProvBtn = document.createElement("button");
      delProvBtn.type = "button";
      delProvBtn.className = "btn btn-sm btn-danger";
      delProvBtn.textContent = "删除服务商";
      delProvBtn.onclick = function () {
        configState.providers.splice(pIdx, 1);
        if (configState.activeProviderId === provider.id) {
          reassignActiveModel();
        }
        renderProviders();
        updateActiveSummary();
      };

      headBtns.appendChild(fetchModelsBtn);
      headBtns.appendChild(addModelBtn);
      headBtns.appendChild(delProvBtn);
      head.appendChild(titleWrap);
      head.appendChild(headBtns);
      card.appendChild(head);

      var fieldsGrid = document.createElement("div");
      fieldsGrid.className = "grid-2";

      fieldsGrid.appendChild(makeInputField("服务商名称", "text", provider.name, "OpenAI", function (val) {
        provider.name = val;
        title.textContent = val || ("服务商 #" + (pIdx + 1));
        updateActiveSummary();
      }));

      fieldsGrid.appendChild(makeInputField("API Base URL", "url", provider.baseUrl, "https://api.openai.com/v1", function (val) {
        provider.baseUrl = val;
      }));

      var keyField = document.createElement("div");
      keyField.className = "field";
      keyField.style.gridColumn = "1 / -1";
      var keyLabel = document.createElement("label");
      keyLabel.textContent = "API Key（已脱敏，留空或保持 **** 保留原密钥）";
      var keyRow = document.createElement("div");
      keyRow.className = "row";
      var keyInput = document.createElement("input");
      keyInput.type = "text";
      keyInput.style.flex = "1";
      keyInput.value = provider.apiKey === CLEAR_SENTINEL ? "" : (provider.apiKey || "");
      keyInput.placeholder = provider.apiKey === CLEAR_SENTINEL ? "已标记清空（保存后清除密钥）" : "sk-...";
      keyInput.oninput = function () {
        provider.apiKey = keyInput.value;
      };
      var clearKeyBtn = document.createElement("button");
      clearKeyBtn.type = "button";
      clearKeyBtn.className = "btn btn-sm btn-danger";
      clearKeyBtn.textContent = "清空";
      clearKeyBtn.onclick = function () {
        provider.apiKey = CLEAR_SENTINEL;
        keyInput.value = "";
        keyInput.placeholder = "已标记清空（保存后清除密钥）";
      };
      keyRow.appendChild(keyInput);
      keyRow.appendChild(clearKeyBtn);
      keyField.appendChild(keyLabel);
      keyField.appendChild(keyRow);
      fieldsGrid.appendChild(keyField);

      card.appendChild(fieldsGrid);

      if (pickerState) {
        card.appendChild(renderModelPickerCard(provider, pickerState));
      }

      var models = provider.models || [];
      models.forEach(function (model, mIdx) {
        var mBox = document.createElement("div");
        mBox.className = "subcard";

        var mTop = document.createElement("div");
        mTop.className = "row-between";

        var activeLabel = document.createElement("label");
        activeLabel.className = "check-row";
        var activeRadio = document.createElement("input");
        activeRadio.type = "radio";
        activeRadio.name = "active-model-radio";
        activeRadio.checked = configState.activeProviderId === provider.id && configState.activeModelId === model.id;
        activeRadio.onchange = function () {
          configState.activeProviderId = provider.id;
          configState.activeModelId = model.id;
          renderProviders();
          updateActiveSummary();
        };
        var activeText = document.createElement("span");
        activeText.style.fontWeight = "600";
        activeText.textContent = activeRadio.checked ? "当前默认模型" : "设为默认模型";
        activeLabel.appendChild(activeRadio);
        activeLabel.appendChild(activeText);

        var mActions = document.createElement("div");
        mActions.className = "row";

        var testKey = provider.id + "::" + model.id;
        var testBtn = document.createElement("button");
        testBtn.type = "button";
        testBtn.className = "btn btn-sm btn-ok";
        testBtn.textContent = "测试连接";
        testBtn.onclick = function () {
          runModelTest(provider, model, testKey, testBtn);
        };

        var delModelBtn = document.createElement("button");
        delModelBtn.type = "button";
        delModelBtn.className = "btn btn-sm btn-danger";
        delModelBtn.textContent = "删除";
        delModelBtn.onclick = function () {
          provider.models.splice(mIdx, 1);
          if (configState.activeProviderId === provider.id && configState.activeModelId === model.id) {
            reassignActiveModel();
          }
          renderProviders();
          updateActiveSummary();
        };

        mActions.appendChild(testBtn);
        mActions.appendChild(delModelBtn);
        mTop.appendChild(activeLabel);
        mTop.appendChild(mActions);
        mBox.appendChild(mTop);

        var mGrid = document.createElement("div");
        mGrid.className = "grid-2";
        mGrid.appendChild(makeInputField("显示名称", "text", model.displayName, "GPT-4o Mini", function (v) {
          model.displayName = v;
          updateActiveSummary();
        }));
        mGrid.appendChild(makeInputField("模型 ID (model)", "text", model.modelId, "gpt-4o-mini", function (v) {
          model.modelId = v;
          updateActiveSummary();
        }));

        var numGrid = document.createElement("div");
        numGrid.className = "grid-3";
        numGrid.style.gridColumn = "1 / -1";

        numGrid.appendChild(makeNumberField("Temperature", model.temperature, "0.1", "0", "2", true, function (v) {
          model.temperature = v;
        }));
        numGrid.appendChild(makeNumberField("Max Tokens", model.maxTokens, "128", "64", "128000", false, function (v) {
          model.maxTokens = v;
        }));

        var toolsWrap = document.createElement("div");
        toolsWrap.className = "field";
        toolsWrap.style.justifyContent = "flex-end";
        var toolsLabel = document.createElement("label");
        toolsLabel.className = "check-row";
        toolsLabel.style.minHeight = "38px";
        var toolsCheck = document.createElement("input");
        toolsCheck.type = "checkbox";
        toolsCheck.checked = model.supportsTools !== false;
        toolsCheck.onchange = function () {
          model.supportsTools = toolsCheck.checked;
        };
        var toolsSpan = document.createElement("span");
        toolsSpan.textContent = "支持 Function Calling";
        toolsLabel.appendChild(toolsCheck);
        toolsLabel.appendChild(toolsSpan);
        toolsWrap.appendChild(toolsLabel);
        numGrid.appendChild(toolsWrap);

        mGrid.appendChild(numGrid);

        var promptOverrideWrap = document.createElement("div");
        promptOverrideWrap.className = "field";
        promptOverrideWrap.style.gridColumn = "1 / -1";
        var poLabel = document.createElement("label");
        poLabel.textContent = "模型专属 System Prompt 覆盖（可选，留空沿用全局）";
        var poText = document.createElement("textarea");
        poText.rows = 2;
        poText.value = model.systemPromptOverride || "";
        poText.oninput = function () {
          model.systemPromptOverride = poText.value.trim() ? poText.value : null;
        };
        promptOverrideWrap.appendChild(poLabel);
        promptOverrideWrap.appendChild(poText);
        mGrid.appendChild(promptOverrideWrap);

        mBox.appendChild(mGrid);

        var res = testResults[testKey];
        if (res) {
          var resDiv = document.createElement("div");
          resDiv.className = "test-msg " + (res.ok ? "test-ok" : "test-err");
          resDiv.style.marginTop = "8px";
          resDiv.textContent = (res.ok ? "✓ " : "✕ ") + res.message + " (" + res.latencyMs + " ms)";
          mBox.appendChild(resDiv);
        }

        card.appendChild(mBox);
      });

      container.appendChild(card);
    });
  }

  function makeInputField(labelText, type, initialValue, placeholder, onChange) {
    var wrap = document.createElement("div");
    wrap.className = "field";
    var label = document.createElement("label");
    label.textContent = labelText;
    var input = document.createElement("input");
    input.type = type;
    input.value = initialValue || "";
    input.placeholder = placeholder || "";
    input.oninput = function () { onChange(input.value); };
    wrap.appendChild(label);
    wrap.appendChild(input);
    return wrap;
  }

  function makeNumberField(labelText, initialValue, step, min, max, isFloat, onChange) {
    var wrap = document.createElement("div");
    wrap.className = "field";
    var label = document.createElement("label");
    label.textContent = labelText;
    var input = document.createElement("input");
    input.type = "number";
    input.step = step;
    input.min = min;
    input.max = max;
    input.value = String(initialValue != null ? initialValue : "");
    input.oninput = function () {
      var parsed = isFloat ? parseFloat(input.value) : parseInt(input.value, 10);
      if (isFinite(parsed)) onChange(parsed);
    };
    wrap.appendChild(label);
    wrap.appendChild(input);
    return wrap;
  }

  function reassignActiveModel() {
    var providers = configState.providers || [];
    for (var i = 0; i < providers.length; i++) {
      if (providers[i].models && providers[i].models.length > 0) {
        configState.activeProviderId = providers[i].id;
        configState.activeModelId = providers[i].models[0].id;
        return;
      }
    }
    configState.activeProviderId = null;
    configState.activeModelId = null;
  }

  function runModelTest(provider, model, testKey, btn) {
    syncNonListFieldsToState();
    btn.disabled = true;
    btn.textContent = "测试中...";
    apiFetch("/api/test-model", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        providerId: provider.id,
        modelId: model.id,
        provider: provider,
        model: model,
        proxyConfig: configState.proxyConfig
      })
    }).then(function (resp) {
      if (resp.status === 401) {
        handleUnauthorized();
        throw new Error("登录状态已过期，请重新输入 PIN");
      }
      return resp.json();
    }).then(function (data) {
      testResults[testKey] = {
        ok: Boolean(data.ok),
        latencyMs: Number(data.latencyMs || 0),
        message: data.message || (data.ok ? "连接成功" : "连接失败")
      };
      renderProviders();
    }).catch(function (err) {
      testResults[testKey] = {
        ok: false,
        latencyMs: 0,
        message: err.message || "请求失败"
      };
      renderProviders();
    });
  }

  function fetchProviderModels(provider) {
    syncNonListFieldsToState();
    fetchedModelsByProvider[provider.id] = {
      loading: true,
      error: "",
      message: "正在从 API 源获取模型列表...",
      models: [],
      filter: "",
      selectedMap: {}
    };
    renderProviders();
    apiFetch("/api/fetch-models", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        providerId: provider.id,
        provider: provider,
        baseUrl: provider.baseUrl,
        apiKey: provider.apiKey,
        proxyConfig: configState.proxyConfig
      })
    }).then(function (resp) {
      if (resp.status === 401) {
        handleUnauthorized();
        throw new Error("登录状态已过期，请重新输入 PIN");
      }
      return resp.json();
    }).then(function (data) {
      if (data && data.ok) {
        var list = Array.isArray(data.models) ? data.models : [];
        fetchedModelsByProvider[provider.id] = {
          loading: false,
          error: "",
          message: (data.message || ("已获取 " + list.length + " 个模型")) + (data.latencyMs ? (" · " + data.latencyMs + " ms") : ""),
          models: list,
          filter: "",
          selectedMap: {}
        };
      } else {
        fetchedModelsByProvider[provider.id] = {
          loading: false,
          error: (data && data.message) ? data.message : "获取模型列表失败",
          message: "",
          models: [],
          filter: "",
          selectedMap: {}
        };
      }
      renderProviders();
    }).catch(function (err) {
      fetchedModelsByProvider[provider.id] = {
        loading: false,
        error: err.message || "请求失败",
        message: "",
        models: [],
        filter: "",
        selectedMap: {}
      };
      renderProviders();
    });
  }

  function renderModelPickerCard(provider, state) {
    var box = document.createElement("div");
    box.className = "model-picker";

    var top = document.createElement("div");
    top.className = "row-between";
    var status = document.createElement("div");
    if (state.error) {
      status.className = "test-msg test-err";
      status.textContent = state.error;
    } else {
      status.className = state.loading ? "muted" : "test-msg test-ok";
      status.textContent = state.message || "已获取模型列表";
    }
    var closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn btn-sm";
    closeBtn.textContent = "关闭";
    closeBtn.onclick = function () {
      delete fetchedModelsByProvider[provider.id];
      renderProviders();
    };
    top.appendChild(status);
    top.appendChild(closeBtn);
    box.appendChild(top);

    if (state.loading || state.error || !state.models || state.models.length === 0) {
      return box;
    }

    var existingSet = {};
    (provider.models || []).forEach(function (m) {
      if (m.modelId) existingSet[m.modelId] = true;
    });

    var filterInput = document.createElement("input");
    filterInput.type = "text";
    filterInput.value = state.filter || "";
    filterInput.placeholder = "筛选模型 ID，例如 qwen / deepseek / gpt";
    filterInput.style.marginTop = "8px";

    var actions = document.createElement("div");
    actions.className = "row";
    actions.style.marginTop = "8px";

    var selectVisibleBtn = document.createElement("button");
    selectVisibleBtn.type = "button";
    selectVisibleBtn.className = "btn btn-sm";
    selectVisibleBtn.textContent = "全选当前";

    var clearSelBtn = document.createElement("button");
    clearSelBtn.type = "button";
    clearSelBtn.className = "btn btn-sm";
    clearSelBtn.textContent = "清空选择";

    var addSelectedBtn = document.createElement("button");
    addSelectedBtn.type = "button";
    addSelectedBtn.className = "btn btn-sm btn-primary";

    actions.appendChild(selectVisibleBtn);
    actions.appendChild(clearSelBtn);
    actions.appendChild(addSelectedBtn);

    var listWrap = document.createElement("div");
    listWrap.className = "model-picker-list";

    function getSelectedIds() {
      return Object.keys(state.selectedMap).filter(function (k) {
        return state.selectedMap[k] && !existingSet[k];
      });
    }

    function getVisibleModels() {
      var kw = String(state.filter || "").trim().toLowerCase();
      return state.models.filter(function (id) {
        return !kw || id.toLowerCase().indexOf(kw) !== -1;
      });
    }

    function updateAddButton() {
      var count = getSelectedIds().length;
      addSelectedBtn.textContent = "添加选中 (" + count + ")";
      addSelectedBtn.disabled = count === 0;
    }

    function renderItems() {
      listWrap.innerHTML = "";
      var visible = getVisibleModels();
      if (visible.length === 0) {
        var empty = document.createElement("div");
        empty.className = "muted";
        empty.textContent = "没有匹配的模型";
        listWrap.appendChild(empty);
        updateAddButton();
        return;
      }
      visible.forEach(function (mid) {
        var isExisting = Boolean(existingSet[mid]);
        var row = document.createElement("label");
        row.className = "model-picker-item";
        var left = document.createElement("span");
        left.className = "check-row";
        var cb = document.createElement("input");
        cb.type = "checkbox";
        cb.disabled = isExisting;
        cb.checked = isExisting || Boolean(state.selectedMap[mid]);
        cb.onchange = function () {
          state.selectedMap[mid] = cb.checked;
          updateAddButton();
        };
        var code = document.createElement("code");
        code.textContent = mid;
        left.appendChild(cb);
        left.appendChild(code);
        row.appendChild(left);
        if (isExisting) {
          var badge = document.createElement("span");
          badge.className = "badge badge-active";
          badge.textContent = "已添加";
          row.appendChild(badge);
        }
        listWrap.appendChild(row);
      });
      updateAddButton();
    }

    filterInput.oninput = function () {
      state.filter = filterInput.value;
      renderItems();
    };
    selectVisibleBtn.onclick = function () {
      getVisibleModels().forEach(function (mid) {
        if (!existingSet[mid]) state.selectedMap[mid] = true;
      });
      renderItems();
    };
    clearSelBtn.onclick = function () {
      state.selectedMap = {};
      renderItems();
    };
    addSelectedBtn.onclick = function () {
      var ids = getSelectedIds();
      if (ids.length === 0) return;
      ids.forEach(function (mid) {
        var m = {
          id: makeId("m"),
          displayName: mid,
          modelId: mid,
          supportsTools: true,
          temperature: 0.7,
          maxTokens: 2048,
          systemPromptOverride: null
        };
        provider.models.push(m);
        if (!configState.activeProviderId || !configState.activeModelId) {
          configState.activeProviderId = provider.id;
          configState.activeModelId = m.id;
        }
      });
      state.selectedMap = {};
      renderProviders();
      updateActiveSummary();
      showToast("已添加 " + ids.length + " 个模型，请点击顶部“保存到手表”生效", "ok");
    };

    box.appendChild(filterInput);
    box.appendChild(actions);
    box.appendChild(listWrap);
    renderItems();
    return box;
  }

  function renderQuickPrompts() {
    var list = byId("quick-prompts-list");
    list.innerHTML = "";
    var items = configState.quickPrompts || [];
    if (items.length === 0) {
      var empty = document.createElement("div");
      empty.className = "muted";
      empty.textContent = "暂无快捷指令，点击右上角添加。";
      list.appendChild(empty);
      return;
    }
    items.forEach(function (qp, idx) {
      var box = document.createElement("div");
      box.className = "subcard";

      var top = document.createElement("div");
      top.className = "row-between";
      var labelTag = document.createElement("span");
      labelTag.style.fontWeight = "600";
      labelTag.textContent = "快捷指令 #" + (idx + 1);

      var btns = document.createElement("div");
      btns.className = "row";
      var autoWrap = document.createElement("label");
      autoWrap.className = "check-row";
      var autoCheck = document.createElement("input");
      autoCheck.type = "checkbox";
      autoCheck.checked = Boolean(qp.autoSend);
      autoCheck.onchange = function () { qp.autoSend = autoCheck.checked; };
      var autoText = document.createElement("span");
      autoText.textContent = "点击直接发送";
      autoWrap.appendChild(autoCheck);
      autoWrap.appendChild(autoText);

      var delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "btn btn-sm btn-danger";
      delBtn.textContent = "删除";
      delBtn.onclick = function () {
        configState.quickPrompts.splice(idx, 1);
        renderQuickPrompts();
      };

      btns.appendChild(autoWrap);
      btns.appendChild(delBtn);
      top.appendChild(labelTag);
      top.appendChild(btns);
      box.appendChild(top);

      box.appendChild(makeInputField("按钮标题", "text", qp.label, "例如：精简解释", function (v) {
        qp.label = v;
      }));

      var pField = document.createElement("div");
      pField.className = "field";
      var pLabel = document.createElement("label");
      pLabel.textContent = "提示词内容";
      var pText = document.createElement("textarea");
      pText.rows = 2;
      pText.value = qp.prompt || "";
      pText.oninput = function () { qp.prompt = pText.value; };
      pField.appendChild(pLabel);
      pField.appendChild(pText);
      box.appendChild(pField);

      list.appendChild(box);
    });
  }

  function toggleSearchVisibility() {
    var val = byId("search-provider").value;
    byId("search-searxng-wrap").classList.toggle("hidden", val !== "SEARXNG");
    byId("search-key-wrap").classList.toggle("hidden", val === "FREE_FALLBACK" || val === "SEARXNG");
  }

  function populateFormFromState() {
    updateActiveSummary();
    renderProviders();
    renderQuickPrompts();

    byId("cfg-agent-enabled").checked = Boolean(configState.agentEnabled);
    var tt = configState.toolToggles || {};
    byId("tool-web-search").checked = tt.webSearch !== false;
    byId("tool-fetch-webpage").checked = tt.fetchWebpage !== false;
    byId("tool-calculate").checked = tt.calculate !== false;
    byId("tool-count-text").checked = tt.countText !== false;
    byId("tool-current-time").checked = tt.getCurrentTime !== false;

    var sc = configState.searchConfig || {};
    byId("search-provider").value = sc.provider || "FREE_FALLBACK";
    var searchKeyEl = byId("search-api-key");
    searchKeyEl.value = sc.apiKey === CLEAR_SENTINEL ? "" : (sc.apiKey || "");
    searchKeyEl.placeholder = sc.apiKey === CLEAR_SENTINEL ? "已标记清空（保存后生效）" : "输入新 Key，留空或 **** 保持原密钥";
    byId("search-searxng-url").value = sc.searxngUrl || "";
    toggleSearchVisibility();

    byId("global-system-prompt").value = configState.globalSystemPrompt || "";
    byId("max-history-messages").value = String(configState.maxHistoryMessages || 12);
    byId("max-history-chars").value = String(configState.maxHistoryChars || 16000);
    byId("max-agent-rounds").value = String(configState.maxAgentRounds || 5);
    byId("prompt-preset").value = configState.activePromptPreset || "GENERAL";
    byId("font-scale").value = configState.fontScale || "MEDIUM";

    var px = configState.proxyConfig || {};
    byId("proxy-enabled").checked = Boolean(px.enabled);
    byId("proxy-host").value = px.host || "";
    byId("proxy-port").value = String(px.port || 0);
    byId("proxy-username").value = px.username || "";
    var pxPassEl = byId("proxy-password");
    pxPassEl.value = px.password === CLEAR_SENTINEL ? "" : (px.password || "");
    pxPassEl.placeholder = px.password === CLEAR_SENTINEL ? "已标记清空（保存后生效）" : "留空或 **** 保持原密码";
  }

  function syncNonListFieldsToState() {
    if (!configState) return;
    configState.agentEnabled = byId("cfg-agent-enabled").checked;
    configState.toolToggles = {
      webSearch: byId("tool-web-search").checked,
      calculate: byId("tool-calculate").checked,
      countText: byId("tool-count-text").checked,
      fetchWebpage: byId("tool-fetch-webpage").checked,
      getCurrentTime: byId("tool-current-time").checked
    };

    var existingSearchKey = (configState.searchConfig && configState.searchConfig.apiKey) || "";
    var searchKeyVal = byId("search-api-key").value;
    if (existingSearchKey === CLEAR_SENTINEL && searchKeyVal === "") {
      searchKeyVal = CLEAR_SENTINEL;
    }
    configState.searchConfig = {
      provider: byId("search-provider").value,
      apiKey: searchKeyVal,
      searxngUrl: byId("search-searxng-url").value.trim()
    };

    configState.globalSystemPrompt = byId("global-system-prompt").value;
    configState.maxHistoryMessages = Math.max(1, parseInt(byId("max-history-messages").value, 10) || 12);
    configState.maxHistoryChars = Math.max(500, parseInt(byId("max-history-chars").value, 10) || 16000);
    configState.maxAgentRounds = Math.max(1, parseInt(byId("max-agent-rounds").value, 10) || 5);
    configState.activePromptPreset = byId("prompt-preset").value || "GENERAL";
    configState.fontScale = byId("font-scale").value || "MEDIUM";

    var existingProxyPass = (configState.proxyConfig && configState.proxyConfig.password) || "";
    var proxyPassVal = byId("proxy-password").value;
    if (existingProxyPass === CLEAR_SENTINEL && proxyPassVal === "") {
      proxyPassVal = CLEAR_SENTINEL;
    }
    var rawPort = parseInt(byId("proxy-port").value, 10);
    configState.proxyConfig = {
      enabled: byId("proxy-enabled").checked,
      host: byId("proxy-host").value.trim(),
      port: isFinite(rawPort) ? Math.min(65535, Math.max(0, rawPort)) : 0,
      username: byId("proxy-username").value.trim(),
      password: proxyPassVal
    };
  }

  function sanitizeConfigForSave(raw) {
    var cfg = clone(raw);
    cfg.providers = (cfg.providers || []).map(function (p) {
      return {
        id: p.id || makeId("p"),
        name: String(p.name || "").trim() || "未命名服务商",
        baseUrl: String(p.baseUrl || "").trim(),
        apiKey: String(p.apiKey || ""),
        models: (p.models || []).map(function (m) {
          var temp = parseFloat(m.temperature);
          var maxTok = parseInt(m.maxTokens, 10);
          return {
            id: m.id || makeId("m"),
            displayName: String(m.displayName || "").trim() || String(m.modelId || "").trim() || "未命名模型",
            modelId: String(m.modelId || "").trim(),
            supportsTools: m.supportsTools !== false,
            temperature: isFinite(temp) ? temp : 0.7,
            maxTokens: isFinite(maxTok) && maxTok > 0 ? maxTok : 2048,
            systemPromptOverride: (m.systemPromptOverride && m.systemPromptOverride.trim()) ? m.systemPromptOverride : null
          };
        })
      };
    });
    cfg.quickPrompts = (cfg.quickPrompts || []).map(function (q) {
      return {
        id: q.id || makeId("qp"),
        label: String(q.label || "").trim() || "快捷指令",
        prompt: String(q.prompt || ""),
        autoSend: Boolean(q.autoSend)
      };
    });
    return cfg;
  }

  function loadConfig() {
    return apiFetch("/api/config").then(function (resp) {
      if (resp.status === 401) {
        handleUnauthorized();
        return null;
      }
      if (!resp.ok) {
        throw new Error("加载失败: HTTP " + resp.status);
      }
      return resp.json();
    }).then(function (data) {
      if (!data) return;
      configState = data;
      switchAuthMode(true);
      populateFormFromState();
    }).catch(function (err) {
      showToast(err.message || "无法读取配置", "err");
    });
  }

  function saveAllConfig() {
    syncNonListFieldsToState();
    var payload = sanitizeConfigForSave(configState);
    if (payload.proxyConfig.enabled && (!payload.proxyConfig.host || payload.proxyConfig.port < 1 || payload.proxyConfig.port > 65535)) {
      showToast("启用代理时请填写有效的主机与端口 (1-65535)", "err");
      return;
    }
    var btn = byId("btn-save-all");
    btn.disabled = true;
    btn.textContent = "保存中...";
    apiFetch("/api/config", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload)
    }).then(function (resp) {
      if (resp.status === 401) {
        handleUnauthorized();
        throw new Error("登录状态已失效，请重新输入 PIN");
      }
      if (!resp.ok) {
        return readErrorMessage(resp).then(function (msg) { throw new Error(msg); });
      }
      return resp.json();
    }).then(function (savedMasked) {
      configState = savedMasked;
      populateFormFromState();
      showToast("配置已保存并同步到手表", "ok");
    }).catch(function (err) {
      showToast("保存失败：" + (err.message || "未知错误"), "err");
    }).finally(function () {
      btn.disabled = false;
      btn.textContent = "保存配置到手表";
    });
  }

  function addProviderWithPreset(name, baseUrl, modelId) {
    var pId = makeId("p");
    var mId = makeId("m");
    var newProv = {
      id: pId,
      name: name || "新服务商",
      baseUrl: baseUrl || "https://api.openai.com/v1",
      apiKey: "",
      models: [{
        id: mId,
        displayName: modelId || "gpt-4o-mini",
        modelId: modelId || "gpt-4o-mini",
        supportsTools: true,
        temperature: 0.7,
        maxTokens: 2048,
        systemPromptOverride: null
      }]
    };
    configState.providers.push(newProv);
    if (!configState.activeProviderId || !configState.activeModelId) {
      configState.activeProviderId = pId;
      configState.activeModelId = mId;
    }
    renderProviders();
    updateActiveSummary();
  }

  // Event wiring
  document.querySelectorAll(".tab-btn").forEach(function (tabBtn) {
    tabBtn.addEventListener("click", function () {
      var target = tabBtn.getAttribute("data-tab");
      document.querySelectorAll(".tab-btn").forEach(function (b) {
        b.classList.toggle("active", b === tabBtn);
      });
      document.querySelectorAll(".tab-panel").forEach(function (panel) {
        panel.classList.toggle("hidden", panel.id !== ("tab-" + target));
      });
    });
  });

  byId("auth-form").addEventListener("submit", function (e) {
    e.preventDefault();
    var pin = byId("pin-input").value.trim();
    var errBox = byId("auth-error");
    errBox.classList.add("hidden");
    apiFetch("/api/auth", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ pin: pin })
    }).then(function (resp) {
      return resp.json().then(function (body) {
        return { status: resp.status, body: body };
      });
    }).then(function (res) {
      if (res.status !== 200 || !res.body.ok) {
        errBox.textContent = (res.body && res.body.message) || "PIN 码错误，请核对手表屏幕";
        errBox.classList.remove("hidden");
        return;
      }
      authToken = res.body.token || "";
      if (authToken) sessionStorage.setItem("wm_token", authToken);
      byId("pin-input").value = "";
      loadConfig();
    }).catch(function () {
      errBox.textContent = "无法连接手表服务";
      errBox.classList.remove("hidden");
    });
  });

  byId("btn-reload").addEventListener("click", function () { loadConfig(); });
  byId("btn-save-all").addEventListener("click", saveAllConfig);
  byId("btn-add-provider").addEventListener("click", function () {
    addProviderWithPreset("自定义服务商", "https://api.openai.com/v1", "gpt-4o-mini");
  });

  document.querySelectorAll(".preset-btn").forEach(function (btn) {
    btn.addEventListener("click", function () {
      addProviderWithPreset(
        btn.getAttribute("data-name"),
        btn.getAttribute("data-url"),
        btn.getAttribute("data-model")
      );
    });
  });

  byId("search-provider").addEventListener("change", toggleSearchVisibility);

  byId("btn-clear-search-key").addEventListener("click", function () {
    if (!configState.searchConfig) configState.searchConfig = {};
    configState.searchConfig.apiKey = CLEAR_SENTINEL;
    byId("search-api-key").value = "";
    byId("search-api-key").placeholder = "已标记清空（保存后生效）";
  });

  byId("btn-clear-proxy-pass").addEventListener("click", function () {
    if (!configState.proxyConfig) configState.proxyConfig = {};
    configState.proxyConfig.password = CLEAR_SENTINEL;
    byId("proxy-password").value = "";
    byId("proxy-password").placeholder = "已标记清空（保存后生效）";
  });

  byId("btn-add-prompt").addEventListener("click", function () {
    configState.quickPrompts = configState.quickPrompts || [];
    configState.quickPrompts.push({
      id: makeId("qp"),
      label: "新指令",
      prompt: "",
      autoSend: false
    });
    renderQuickPrompts();
  });

  byId("btn-export").addEventListener("click", function () {
    var includeSecrets = byId("export-include-secrets").checked;
    apiFetch("/api/export?includeSecrets=" + (includeSecrets ? "true" : "false"))
      .then(function (resp) {
        if (resp.status === 401) {
          handleUnauthorized();
          throw new Error("请先解锁配置");
        }
        if (!resp.ok) {
          return readErrorMessage(resp).then(function (msg) { throw new Error(msg); });
        }
        return resp.text();
      })
      .then(function (rawJson) {
        var preview = byId("export-preview");
        preview.value = rawJson;
        preview.classList.remove("hidden");
        var blob = new Blob([rawJson], { type: "application/json;charset=utf-8" });
        var url = URL.createObjectURL(blob);
        var a = document.createElement("a");
        a.href = url;
        a.download = includeSecrets ? "wristmind-config-full.json" : "wristmind-config-redacted.json";
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
        showToast("配置已导出", "ok");
      })
      .catch(function (err) {
        showToast("导出失败：" + err.message, "err");
      });
  });

  byId("import-file").addEventListener("change", function (e) {
    var file = e.target.files && e.target.files[0];
    if (!file) return;
    var reader = new FileReader();
    reader.onload = function () {
      byId("import-json-text").value = String(reader.result || "");
    };
    reader.readAsText(file, "UTF-8");
  });

  byId("btn-import").addEventListener("click", function () {
    var raw = byId("import-json-text").value.trim();
    if (!raw) {
      showToast("请先选择或粘贴 JSON 配置", "err");
      return;
    }
    apiFetch("/api/import", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: raw
    }).then(function (resp) {
      if (resp.status === 401) {
        handleUnauthorized();
        throw new Error("请先解锁配置");
      }
      if (!resp.ok) {
        return readErrorMessage(resp).then(function (msg) { throw new Error(msg); });
      }
      return resp.json();
    }).then(function (importedMasked) {
      configState = importedMasked;
      populateFormFromState();
      showToast("配置已导入并生效", "ok");
    }).catch(function (err) {
      showToast("导入失败：" + err.message, "err");
    });
  });

  // Bootstrap session
  var params = new URLSearchParams(window.location.search);
  var urlToken = params.get("token");
  if (urlToken) {
    authToken = urlToken;
    sessionStorage.setItem("wm_token", urlToken);
    if (window.history && window.history.replaceState) {
      window.history.replaceState(null, "", window.location.pathname);
    }
  } else {
    authToken = sessionStorage.getItem("wm_token") || "";
  }
  loadConfig();
})();
</script>
</body>
</html>
"""
}
