# WristMind v2 School Suite Design

Date: 2026-12-19
Status: Approved (all architectural calls delegated by user)

## Intent & Why
WristMind already supports standalone Wi-Fi OpenAI-compatible chat, China-direct keyless search (`SO360` -> `BING_CN_RSS` -> `DUCKDUCKGO_LITE` -> `WIKIPEDIA`), exact calculation, and `count_text` word counting on Samsung Galaxy Watch 6 (One UI 8.0 / Wear OS 6, 480x480 round) and OPPO Watch 4 Pro (ColorOS Watch 3.0, rectangular, no GMS).

For school usage (850-character Chinese argumentative essays, 180-word English essays, and quick STEM problem checks), three gaps remain:
1. Reading long essays on a small screen turns the display off mid-paragraph, lacks paragraph progress/count cues, and has no retry/branching workflow.
2. High-school chemistry/geometry LaTeX formulas still show raw tokens (`H_2O`, `\because`, `\therefore`, `\text{...}`, `\left`/`\right`), and follow-up edits require retyping.
3. Launching straight into essay/ask mode or switching specialized personas takes extra taps.

## Goals
- **Phase 1 — Immersive Reader & In-Conversation Tree Branching**:
  - Dedicated `ReaderScreen` with automatic `keepScreenOn`, live paragraph progress (`第 X/N 段`), live `CountTextTool.analyzeText` character/word count, and `A- / 回顶 / A+` controls.
  - Room v1 → v2 non-destructive schema migration (`MessageEntity.parentId`, `ConversationEntity.activeLeafId`) with `MIGRATION_1_2` linking existing linear history into a parent chain.
  - Pure `ConversationTree` resolver powering in-conversation retry, intermediate branching, user message editing, and `< 1/2 >` sibling switching (with tool+assistant turn pairing).
- **Phase 2 — High-School STEM Formulas & Quick Follow-Up Chips**:
  - Enhance `IncrementalMarkdownParser` with Unicode subscripts (`H₂O`, `Ca(OH)₂`, `aₙ₊₁`), chemistry/geometry symbols (`⇌`, `↑`, `↓`, `∵`, `∴`, `△`, `∠`, `⊥`, `∥`, `≅`, `∼`, `∝`), `\text`/`\mathrm`/`\mathbf`/`\mathit`/`\ce` unwrapping, and `\left`/`\right` stripping without corrupting `snake_case` identifiers.
  - Add 3 one-tap follow-up pills below the latest assistant reply (`精简点`, `换个例子`, `查字数`).
- **Phase 3 — Watch Prompt Presets & Wear OS Quick-Launch Tile**:
  - Add `PromptPreset` (`GENERAL`, `CHINESE_ESSAY`, `ENGLISH_ESSAY`, `STEM_SOLVER`) persisted in `AppConfig`, selectable from `SettingsScreen`, `ChatEmptyScreen`, and the LAN web UI.
  - Add `WristMindTileService` (Wear OS Tiles 1.4.1 / ProtoLayout 1.2.1) with a 2×2 quick-launch card (`提问`, `语文作文`, `英语作文`, `继续对话`), requiring zero new `<uses-permission>` entries and safely ignored on non-GMS OPPO Watch 4 Pro.

## Non-Goals & Anti-Goals
- No permanent screen-on lock inside the main chat timeline (battery & OLED burn-in safety).
- No destructive deletion of single branches (full conversation deletion stays in `HistoryScreen`).
- No breaking changes to existing API keys, model configs, or conversation history.
- No extra Android runtime permissions (`WAKE_LOCK`, `FOREGROUND_SERVICE`, etc.).

## Approaches Considered
- **Reading & Retry**: Chosen *Independent `ReaderScreen`* over an inline always-on lock in `ChatScreen` so long essays get full screen width, live paragraph tracking, and automatic power-off when swiping back.
- **Branch Rollback**: Chosen *In-Conversation Tree Branching (Room v2 `parentId` + `< 1/2 >`)* per user preference over duplicating into separate history conversations.
- **Quick Entry**: Chosen *Wear OS `TileService` + `PromptPreset`* with `launchMode="singleTop"` intent extras so both watches stay compatible with zero GMS dependency in core flows.

## Builder Decisions & Verification
- Shared `CountTextTool.analyzeText` ensures essay count parity between the LLM tool and `ReaderScreen`.
- `retryFromMessage` always creates a sibling branch under the parent `user` message so earlier drafts remain comparable via `< 1/2 >`.
- `ManifestSmokeTest` must continue verifying the exact 3 minimal network permissions.
- Verification: JVM unit tests (`ConversationTreeTest`, `MarkdownParserTest`, `ConfigRepositoryTest`, `MainViewModelTest`, `ManifestSmokeTest`), full `./gradlew testDebugUnitTest assembleRelease --console=plain`, and live Galaxy Watch 6 install + screenshot check over `192.168.0.115:5555` if reachable.
