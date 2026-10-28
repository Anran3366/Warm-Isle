# 暖屿 · 小满官方版（official.mziran.cn）独立项目开发计划

> 版本：2026-10-28  
> 项目形态：**独立私有仓库** `warm_isle_official`，从 `ai_companion` 做快照，**不合并回 main**  
> 开发分支：新仓 `main` + 短期 `feat/*`；旧仓 `feat/official-bot` 仅作计划存档  
> 目标域名：`official.mziran.cn`  
> 范围：QQ 官方机器人 **纯私聊 C2C**，不做群聊 / 频道 / QQ 空间 / 好友关系 / 拍一拍  
> 原则：**保留 ai_companion 主仓的 AI 算法与运营能力，替换 QQ 接入层，管理后台保持现有暖色风格。**

---

## 0. 新会话启动指令

把下面这段直接发给新会话：

```text
你负责「暖屿·小满官方版」独立项目开发。请先完整阅读：
docs/official-bot-plan.md
docs/qqbot-official-capabilities.md
docs/memory-design.md
docs/HANDOFF.md
docs/STATUS.md
AGENTS.md

这是一个独立私有仓库，不要合并回 ai_companion 的 main，也不要在现有 main 工作区开发。

如果新仓库还没建：
1. 在 Gitee 新建私有空仓 warm_isle_official；
2. 从 ai_companion 最新 main 做无历史快照；
3. 新仓 main 首次提交；
4. 添加 upstream 指向 ai_companion。

如果新仓库已建：
git clone git@gitee.com:menran/warm_isle_official.git ~/warm_isle_official
cd ~/warm_isle_official

从 M0 开始执行。不要接群聊/频道/Qzone/好友/拍一拍；
所有记忆、知识库、表情包、主动消息、心情/关系算法必须从 ai_companion 原样移植，不能重写或省略。
每完成一个里程碑 commit + push，并更新 CHANGELOG.md / docs/HANDOFF.md。
```

### 0.1 首次建仓：无历史快照

```bash
# 1) 拉一份只读快照
git clone --depth 1 git@gitee.com:menran/ai_companion.git /tmp/ai_companion-snapshot

# 2) 导出快照到新仓库目录（只含被 git 跟踪的文件）
mkdir -p ~/warm_isle_official
git -C /tmp/ai_companion-snapshot archive HEAD | tar -x -C ~/warm_isle_official

# 3) 新仓初始化
cd ~/warm_isle_official
git init -b main
git add -A
git commit -m "chore: fork from ai_companion snapshot"

# 4) Gitee 新建私有仓后
git remote add origin git@gitee.com:menran/warm_isle_official.git
git remote add upstream git@gitee.com:menran/ai_companion.git
git push -u origin main
```

> 只导出 git 跟踪文件，不会带出 `.env`、`data/`、日志、密钥。  
> 新仓不要保留旧仓历史；需要同步哪些代码，用 `upstream` 手动挑选，详见 §2.2。

### 0.2 旧分支处理

`ai_companion` 里的 `feat/official-bot` 只保存了本计划，不再作为开发分支：

- 不在这条分支上继续开发；
- 不把它合并到 main；
- 可以删除，或作为历史存档保留。

---

## 1. 目标与非目标

### 1.1 目标

1. 用户通过分享链接 / 二维码添加官方机器人，进入私聊。
2. 保留 main 的 AI 陪聊体验：
   - 人设 / PromptBuilder
   - 记忆 v2（memories、episode、主动回忆、被动检索）
   - 事实卡 / 摘要 / 情感记忆 / 熟悉度 / 心情
   - 知识库 / RAG
   - 表情包自动收集、标签、选择、发送
   - 语音 TTS / 音色克隆 / ASR / 概率与日限
   - 主动消息全部策略与算法
   - 图片预筛 + 视觉理解
   - 每日复盘 / 事实复盘 / 生活事件
   - 成本 / 预算 / 日志 / 隐私删除
3. 新增官方通道独有能力：
   - Markdown
   - 消息按钮 / 单聊自定义菜单 / 指令面板
   - 流式消息（可选 P1）
   - 输入中状态（可选 P1）
   - 视频 / 文件（可选 P1）
4. 官方消息拆分采用 **4 条被动 + 1 条主动**：
   - 模型决定最多 5 条；
   - 前 4 条走被动；
   - 第 5 条仅在用户允许主动、配额足够、内容值得时走主动；
   - 否则合并为 4 条。
5. 独立部署到 `https://official.mziran.cn`，与现有 `bot.mziran.cn` 个人号版互不影响。
6. 管理后台风格与现有 `web/` 完全一致：Vue3 + Element Plus + `theme.css` 暖色主题。

### 1.2 非目标

- ❌ QQ 群聊、群 @、群管理
- ❌ QQ 频道、频道私信
- ❌ QQ 空间 / 说说 / 好友分类
- ❌ 好友申请 / 自动通过
- ❌ 好友列表 / 按好友列表群发
- ❌ 拍一拍
- ❌ 通过接口改机器人昵称 / 头像
- ❌ 旧 QQ 号数据自动迁移到 openid
- ❌ “全部回复都走主动消息”的绕过方案

> 群聊/频道接口即使官方提供，也不在本期实现；数据结构保留 `scene` 字段，但只使用 `c2c`。

---

## 2. 关键决策

| 决策 | 方案 |
|---|---|
| 代码组织 | **独立私有仓库** `warm_isle_official`，从 `ai_companion` 快照，不合并回 main |
| 数据 | official 使用独立数据目录和 SQLite，不碰现有 `data/qqbot` |
| 部署 | 独立容器 `qqbot-official` + 独立 Caddy 站点，不影响 8080 |
| 身份 | openid → 内部数字用户 ID 映射；算法继续用内部 ID |
| 昵称 | 不依赖；关系面板显示短 openid，可选用户自填称呼 |
| 迁移 | 首期不做旧数据迁移；后续可选绑定码 |
| 4+1 | 服务端决定通道；模型只决定内容拆几条 |
| 管理后台 | 复用现有 Vue 布局与主题，新增官方账号页，隐藏不支持的页面 |
| 版本 | 新仓 main；短期 `feat/*`；旧仓 `feat/official-bot` 仅存档 |
| 上游 | `upstream` 指向 `ai_companion`，只手动同步核心代码，不自动 merge |

### 2.1 为什么不合回 main

| 合并回 main 的问题 | 说明 |
|---|---|
| 生产自动部署 | main 每 5 分钟自动部署个人号版；官方代码一合并就会进入生产，风险直接放大 |
| 双通道运行 | main 要同时支持 NapCat 个人号和官方 WS/HTTP，feature flag、配置、测试矩阵翻倍 |
| 身份模型 | 个人号是 `qq_id`，官方是 `openid`；合并后所有业务表都要兼容两套身份 |
| UI 复杂度 | Qzone、好友申请、群聊/频道入口需要长期条件隐藏，后台容易越做越乱 |
| 发布节奏 | 官方 API/审核/配额独立变化，不应该绑定个人号的发布节奏 |
| 回滚 | 官方通道出问题不应导致个人号版一起回滚；独立项目可以单独回滚 |
| 资源/配置 | 官方容器、Caddy、AppID、主动消息配额、数据库都是独立运维对象 |
| 安全 | AppSecret、token、官方测试号不应进入个人号主仓的构建/日志链路 |
| 合并冲突 | 两者会长期演进，长分支合并冲突会越来越大 |

> 结论：**官方版作为独立项目更稳。** 代价是代码快照后会产生漂移，所以必须做上游同步和算法回归测试。

### 2.2 独立项目的代价与对策

| 风险 | 对策 |
|---|---|
| 记忆/知识库/表情/主动算法漂移 | 新仓保留同一套测试；每次从 upstream 同步核心文件时跑全量测试 |
| 两套后台样式逐渐分叉 | 新仓直接复用 `theme.css`、布局和组件；每次 UI 变更做截图对比 |
| 修复要在两边各做一次 | 建 `UPSTREAM-SYNC.md`，记录 upstream hash 和已同步模块 |
| 两套部署/备份 | 独立 compose、独立数据目录、独立备份；共享 Caddy 和 imageguard |
| 服务器资源 | official 不跑 NapCat，限 900m；共用 guard，观察 3.6G 内存 |
| 未来可能抽公共 core | 首期不抽；等两边真正稳定后，再考虑 `warm-isle-core` Maven 模块或共享库 |

### 2.3 上游同步规则

```bash
git fetch upstream
git log --oneline upstream/main -10
```

只手动同步核心模块，不做 `git merge upstream/main`：

- 记忆 v2：`memory/`、`NightlyMemoryService`、`MemoryRecall`
- 人设 / Prompt：`PromptBuilder`、`PersonaStore`
- 知识库：`knowledge/`
- 表情 / 梗：`emoji/`、`meme/`
- 语音：`voice/`
- 主动消息：`proactive/`
- 心情 / 关系：`MoodService`、`FamiliarityService`、`EmotionalMemoryService`
- 图片 / 安全：`image/`、`guard/`
- 复盘 / 成本 / 日志 / 隐私
- 管理后台主题与通用组件

每次同步必须：

1. 记录 upstream commit hash；
2. 跑 `mvn test` + 前端测试；
3. 用固定样本做记忆/主动/表情/语音回归；
4. 不把个人号专属模块（Qzone、好友、拍一拍、群发）带进来。

---

## 3. 现状与可复用模块

### 3.1 直接复用（算法不要重写）

| 模块 | 代表类 |
|---|---|
| 人设 / Prompt | `PersonaStore`, `PromptBuilder` |
| 记忆 v2 | `MemoryStore`, `MemoryRecall`, `MemoryExtractor`, `NightlyMemoryService`, `MemoryBootstrap`, `FollowUpPlanner` |
| 事实 / 摘要 | `FactStore`, `SummaryStore` |
| 情感记忆 / 熟悉度 / 心情 | `EmotionalMemoryService`, `FamiliarityService`, `MoodService`, `MoodJudge` |
| 知识库 | `KnowledgeService`, `KnowledgeStore`, `KnowledgeRetrievalService`, `KnowledgeScheduler`, `KnowledgeStyleService` |
| 表情包 | `EmojiService`, `EmojiAutoCollector`, `EmojiTagger`, `EmojiPicker`, `EmojiSelector`, `EmojiTimeFilter`, `ChatEmojiReplier` |
| 语音 | `VoiceService`, `ChatVoiceReplier`, `VoiceCloneService`, `AsrService`, `MimoAsr`, `AudioAnalyzer` |
| 主动消息 | `ProactiveService`, `ProactivePlanner`, `ProactiveComposer`, `IntentDetector`, `PushConfig`, `ProactiveStore` |
| 图片 | `ImageGuardClient`, `ImageService`, `VisionClient` |
| 话题屏蔽 | `TopicBlockService` |
| 梗学习 / 表情搜索 | `MemeService`, `SearxClient`, `meme_card` |
| 复盘 | `DailyReviewService`, `FactReviewService` |
| 生活事件 | `LifeEventService` |
| 成本 | `BudgetGuard`, `UsageStore` |
| 日志 / 状态 | `LogService`, `SystemStatusController` |
| 隐私 | `UserDataService` |
| 后台认证 | `AuthService`, `QrLoginService` |
| 管理前端 | `web/` 现有布局、主题、组件 |

### 3.2 需要适配

| 模块 | 改造点 |
|---|---|
| `MessageDispatcher` | 抽出通用会话编排；官方事件换成 `OfficialEventRouter` |
| `OneBotClient` | 保留；新增 `OfficialChannel` 实现同一发送接口 |
| `BotContext` | 增加 channel 类型；官方账号也走 `X-Bot-Id` |
| `AccountService` | 保留 NapCat 版本；新增 `OfficialAccountService` |
| `ReplyComposer` | 官方执行 4+1；模型拆条通过分隔符/解析器 |
| 主动消息 | 策略保留，发送接 `OutboundGuard` |
| 前端 AccountView | 官方模式显示 AppID/Secret，不显示 NapCat 容器/扫码 |
| 前端 ChatView / RelationView | QQ 号筛选改成 openid / 短 ID |
| 前端菜单 | 官方模式隐藏 Expression / Friend request / Qzone |

### 3.3 不移植

- `QzoneExpressionService`
- `QzoneAudienceDecider`
- `FriendCategoryService`
- `FriendRequestController` / `FriendRequestStore`（欢迎语可改接 `FRIEND_ADD`）
- `BroadcastController` 的“按好友列表”
- `OneBotClient` 的 `sendQzoneMsg` / `friend_poke` / `setFriendAddRequest` / `getFriendList`
- `BotProfileService` 的改昵称/头像命令
- 群聊 / 频道相关任何新代码

---

## 4. 目标架构

```text
QQ 官方平台
   │  WebSocket (C2C events) + HTTPS API
   ▼
OfficialGatewayClient
   │  normalize
   ▼
OfficialEventRouter ──► OfficialUserService（openid ↔ 内部 user id）
   │
   ▼
ConversationOrchestrator（从 MessageDispatcher 抽出的通用逻辑）
   │  ChatService / Memory / Knowledge / Emoji / Voice / Image / Mood / Proactive
   ▼
ReplyPlan（1–5 条）
   │
   ▼
OfficialReplyTurnService（msg_id / msg_seq / 状态机）
   │
   ▼
OutboundGuard（用户开关 / 20/min / 1000/day / 4 被动 / 10 QPS）
   │
   ▼
OfficialChannel（被动 1–4 / 主动第 5 / 媒体上传）
```

### 4.1 新增包

```text
com.qqbot.channel
  ChannelType
  ChatChannel
  InboundMessage
  OutboundPart
  SendResult

com.qqbot.official
  OfficialProperties
  OfficialAccountService
  OfficialAccountRegistry
  OfficialTokenService
  OfficialApiClient
  OfficialGatewayClient
  OfficialEventRouter
  OfficialUserService
  OfficialChannel
  OfficialReplyPlanner
  OfficialReplyTurnService
  OfficialQuotaGuard
  OfficialMediaService
```

> 不用把现有 `OneBotClient` 全删；官方部署只启用 official 通道，个人号部署继续用 OneBot。

### 4.2 运行模式

`application.yml`：

```yaml
qqbot:
  channel: official
```

- `channel=official`：只注册 official 账号 / WS / 页面能力。
- `channel=onebot`：现有 NapCat/SnowLuma 行为不变。
- 官方部署独立 `application-official.yml`，数据目录指向 `/app/data-official`。

---

## 5. 官方账号、Token 与 WebSocket

### 5.1 账号

新增 `official_accounts`（独立 global DB）：

```sql
id, name, app_id, app_secret_enc,
status, created_at, last_connected_at
```

- AppSecret 使用 AES-GCM 加密，密钥来自环境变量 `OFFICIAL_SECRET_KEY`。
- 任何接口、日志、异常都不得返回明文 AppSecret。
- 后台支持：新增、编辑、测试连接、删除、启停。
- 多账号：每个账号独立 `bots/<id>.db` + 独立 WS 连接 + 独立 token。

### 5.2 Token

- `POST https://api.bot.qq.com/app/getAppAccessToken`
- 内存缓存，提前 60s 刷新；不落库。
- 401/无效 token 时刷新一次。
- 所有请求 `Authorization: QQBot <token>`。
- 记录 token 获取失败/过期，但日志脱敏。

### 5.3 WebSocket

- `GET /gateway/bot` 获取 WSS 地址。
- Intents：
  - `GROUP_AND_C2C_EVENT (1<<25)`：C2C 消息、好友、主动开关
  - 可选 `INTERACTION (1<<26)`：按钮 / 快捷菜单
- 处理：
  - Hello / Identify / Heartbeat / Ready
  - 断线重连 + Resume（或重新 Identify）
  - 事件按 `id` 去重
  - `C2C_MESSAGE_CREATE`：私聊消息
  - `FRIEND_ADD` / `FRIEND_DEL`：用户添加/删除
  - `C2C_MSG_RECEIVE` / `C2C_MSG_REJECT`：主动开关
  - 群/频道事件直接忽略（非目标）
- 连接状态进入后台：在线 / 重连 / 无权限 / token 失败。
- 出现 `4914/4915` 等错误时停止重连并提示。

### 5.4 官方 API 客户端

- 发送单聊文本：`POST /v2/users/{openid}/messages`
- 撤回：`DELETE .../messages/{message_id}`
- 富媒体上传：`POST /v2/users/{openid}/files`
- 发送富媒体：`msg_type=7` + `media.file_info`
- 流式消息：`POST /v2/users/{openid}/stream_messages`（P1）
- 上传：
  - ≤5MB 二进制直传（base64 `file_data`）
  - 大文件后续做分片；本期图片/表情/语音通常 <5MB
- 媒体下载：
  - 官方附件 URL 下载，限制大小、超时、重定向
  - 语音优先使用官方 `voice_wav_url` / `asr_refer_text`
- 错误码映射：
  - `40034100` 主动频控
  - `40034105` 无主动权限 / 用户关闭
  - `40034128` 被动超时/超次
  - `40054005` 消息去重
  - `40034004` 富媒体转存失败

---

## 6. 身份与数据模型

### 6.1 为什么用“内部数字用户 ID”

现有算法和 SQL 大量使用 `qq_id`（long）。  
不要为了 openid 把 `MessageStore`、`FactStore`、`MemoryStore`、`ProactiveStore` 全部重写。

做法：

```text
official_users:
  id INTEGER PRIMARY KEY   -- 内部用户 ID，继续填到现有 qq_id 字段
  bot_id INTEGER
  openid TEXT UNIQUE
  display_name TEXT
  active_allowed INTEGER   -- 0=false, 1=true, 2=unknown
  created_at / last_seen
```

- 收到官方事件：`openid` → `official_users.id`
- 现有 `ChatService.reply(internalId, ...)` 原样使用
- 数据库字段名暂时保留 `qq_id`，但语义变为“内部用户 ID”
- 后台展示 `openid` 短 ID + 可选 `display_name`
- 后续可做一次纯重命名迁移，不影响本期功能

> 这样能最大限度保留记忆、心情、主动消息、复盘、成本等算法。

### 6.2 数据目录

```text
deploy/linux/data/qqbot-official/
├── global.db          # official_accounts / 后台认证
├── shared.db          # 知识库 / 表情包 / 话题屏蔽 / 语音配置
├── users.db?          # 可选：集中映射
└── bots/
    ├── 1.db
    └── 2.db
```

与现有 `data/qqbot/` 完全隔离。

### 6.3 昵称

- 不再依赖好友昵称。
- 关系面板显示：

```text
用户 8D43…28452
熟悉度 Lv.3
心情：有点想你
```

- 可选：首次欢迎时问“希望我怎么称呼你”，存 `display_name`，仅展示用。
- 聊天记录筛选支持 openid / 短 ID / display_name。

### 6.4 旧数据

- 首期**不做自动迁移**。
- openid 无法反查 QQ 号，旧 `qq_id` 与新 openid 无对应关系。
- 若以后要迁移，单独做绑定码：
  1. 用户在旧个人号发 6 位码；
  2. 用户在官方号发同一个码；
  3. 后台合并两份用户数据。
- 本期不要把这个流程做进主链路。

---

## 7. 4 条被动 + 1 条主动（重点）

### 7.1 模型拆条

不要让模型决定“主动/被动”；只让它决定内容拆几条。

建议方案（单次 LLM 调用，不增加一次模型请求）：

- 在官方模式的 prompt 中增加：
  > 如果需要分多条发送，用 `<SPLIT>` 分隔，最多 5 段；不要为了凑条数而拆，短回复只发 1 段。
- `OfficialReplyPlanner` 按 `<SPLIT>` 解析：
  - 1–5 段：合法
  - 超过 5 段：合并多余
  - 空段：丢弃
  - 解析失败：回退现有 `ReplyComposer`
- 只允许官方模式启用，个人号版不变。
- 这是系统提示词变更：必须更新 `CHANGELOG.md` 和 `docs/prompt-changelog.md`。

### 7.2 每轮状态机

```text
RECEIVED
  ↓
PLANNED（1–5 段）
  ↓
PASSIVE_SENT 1..4（msg_seq=1..4）
  ↓
ACTIVE_TAIL?（仅第 5 段）
  ↓
DONE / DEGRADED
```

### 7.3 发送规则

| 条件 | 行为 |
|---|---|
| 模型 1–4 段 | 全部被动 |
| 模型 5 段 + 主动允许 + 配额足够 + 尾巴有价值 | 前 4 被动 + 第 5 主动 |
| 模型 5 段但主动不允许/配额不足 | 第 5 段合并进第 4 段，全部被动 |
| 模型 >5 段 | 合并为 5 段 |
| 第 5 段是“嗯/哈哈/好吧”这类废话 | 合并，不主动 |
| 新用户消息到达 | 取消尚未发出的第 5 段 |
| 第 5 条发送失败 | 停止本轮，不重试成被动，不重复主动 |

### 7.4 必须持久化

`official_reply_turns`：

```sql
id, bot_id, user_id, msg_id,
planned_count, sent_passive, active_tail_sent,
status, created_at, updated_at
```

- `msg_seq` 必须持久化，服务重启后不能从 1 重来。
- 同一 `msg_id + msg_seq` 不能重复。
- 前 4 条发送完前，先检查第 5 条是否允许，避免发到一半才降级。
- 网络超时状态记 `unknown`，不自动重发。

### 7.5 主动开关

- 用户关闭主动后：
  - 第 5 条合并；
  - 不发送“你关闭了主动消息”这类额外消息；
  - 正常聊天继续走 4 条被动。
- 页面文案：

> 连续回复第 5 条需要保持「允许主动消息」。关闭后仍会正常回复，但第 5 条会合并到第 4 条。可在 QQ 机器人资料卡随时关闭。

**禁止写“机器人不能关闭主动消息”。**

### 7.6 配额守卫

所有发送路径共用：

- 每用户 20 条/分钟
- 每用户 1000 条/天
- 每 Bot 10 QPS
- 每消息 4 条被动
- 用户主动开关
- 主动消息、主动回忆、早安晚安、第 5 条、报警共用同一套计数

降级：

- 配额不足：合并 / 推迟 / 丢弃低优先级
- `40034100`：退避，不重试风暴
- `40034105`：标记用户主动禁用，之后直接 4 条
- `40034128`：被动超时/超次，转主动需满足权限，否则放弃
- 媒体上传失败：降级文本

---

## 8. 功能移植清单（不能少）

### 8.1 记忆 v2

必须原样移植：

- `memories` 表结构、`source` / `importance` / `confidence` / `emotion` / `expires_at` / `follow_up_at`
- 可行动性评分：`0.40 关心 + 0.25 情绪 + 0.20 时效 + 0.15 稳定`
- ≥0.7 高价值 + 生成 follow_up；0.4–0.7 普通；<0.4 丢弃
- 夜间整理：episode + 候选记忆 + 冲突合并 + 过期 + 90 天衰减
- 被动检索：相关度 0.5 + 重要度 0.3 + 新鲜度 0.2，top 8–12，≤1200 字
- 主动回忆：event / relation，follow_up_at，每天上限
- `MemoryBootstrap` facts 迁移
- prompt 分组：【关于对方】【你们之间】【最近发生】

验收：

- 跑现有 `MemoryRecallTest` / `MemoryRecallIntegrationTest` / `FollowUpPlannerTest`。
- 用固定对话样本验证评分、检索、follow_up、冲突合并不漂移。

### 8.2 知识库

- 上传解析：`persona` / `style` / `raw`
- 夜间 00:05–06:05 处理
- 可用内存 <500MB 暂停
- 检索 top 3 注入
- 共享库：official 使用自己的 `shared.db`
- P4「设定」用途当前 main 未实现，不要求本期补；不要把它误写成已完成。

### 8.3 表情包

- 用户发图自动入库（GIF 保留）
- 标签 / 场景标签 / 时间过滤
- 点名“发一张 XX 表情包”只按关键词匹配，找不到直接说明，不随机发
- 官方发送：图片上传 + `msg_type=7`
- 无 QQ 原生贴纸 ID，按图片处理

### 8.4 语音 / ASR

- MiMo TTS、音色克隆、语气
- 发送概率、每日上限、4 小时冷却（当前硬编码）
- 输出格式：WAV → SILK 转换 → `file_type=3` 上传
- 入站语音：下载 / 官方 `voice_wav_url`，走 MiMo ASR 或 `asr_refer_text`
- 语音失败降级文字

### 8.5 心情 / 关系

- MoodService、MoodJudge、FamiliarityService、EmotionalMemoryService
- 关系面板：熟悉度 + 当前心情 + 最后互动
- 无昵称，用短 openid + 可选 display_name
- 单聊和（未来）群聊不共用同一关系键；本期只 c2c

### 8.6 主动消息

- 早安 / 晚安 / 沉默 / 跟进 / 追问 / 停手 / 复聊 / 退避
- `ProactivePlanner` 的对数正态间隔、活跃窗口、退避天数、气泡切分、索取感检测
- 记忆 v2 主动回忆接入
- 低优先级 ping：无拍一拍，改用表情/短句
- 修复当前生产静默 bug：`push.quiet` 必须默认 23:30–08:00，不能 00:30–23:59 全天静默
- 增加配置校验：免打扰不能覆盖全天

### 8.7 梗学习 / 表情搜索

- 保留 `MemeService.dailyLearn()`：每天 08:30 抓热梗、LLM 提炼、写入 `meme_card`
- 保留 `MemeService.tryHandle()`：用户点名“来/发/要 XX 表情包”时：
  - 先解释梗
  - 再用 SearXNG 搜图
  - 图片预筛 + 视觉审核
  - 入库并作为图片发送
- 官方通道把 `sendPrivateImage` 换成 `OfficialChannel.sendImage`
- 找不到图时，保留现有话术；不随机发不相关表情
- SearXNG 继续复用现有容器

### 8.8 其他

- 图片 guard + vision + 配额
- 话题屏蔽
- 每日复盘 / Fact Review
- 生活事件
- 成本 / 预算
- 日志 / 系统状态
- 隐私删除
- 首次欢迎 / onboarding（改由 `FRIEND_ADD` 触发）
- 主人告警（openid）

---

## 9. 管理后台

### 9.1 风格

- 复用 `web/` 的 Vue3 + Element Plus + `theme.css`。
- 保持现有暖色主题、侧栏 220px、卡片圆角、页面标题/描述、响应式、暗色/冷色支持。
- 不新建一套设计系统。

### 9.2 页面

保留：

- 仪表盘
- 聊天记录（openid / 短 ID / 时间筛选）
- 人设
- 记忆
- 关系与心情
- 知识库
- 表情包
- 语音
- 主动消息（增加配额/主动开关状态）
- 成本
- 每日复盘
- 话题屏蔽
- 设置
- 日志
- 关于

新增/改造：

- **官方机器人账号**：AppID / AppSecret（加密保存）、测试连接、分享链接、WS 状态、token 状态、添加/删除/启停
- **能力开关**：运行模式 = official；隐藏不支持的入口
- **主动消息页**：显示第 5 条主动使用次数、用户关闭主动数、20/min、1000/day

隐藏/移除：

- 人格表达 / Qzone
- 好友申请
- 好友列表/群发
- NapCat 容器/扫码
- 群聊/频道

### 9.3 运行时能力

新增 `GET /api/channel/capabilities`，前端按能力过滤菜单和页面，而不是做两套构建。

```json
{
  "channel": "official",
  "privateChat": true,
  "groupChat": false,
  "qzone": false,
  "friendRequest": false,
  "poke": false,
  "activeReplyTail": true
}
```

---

## 10. 部署与域名

### 10.1 独立部署

新增 `deploy/linux/docker-compose.official.yml`：

```yaml
services:
  qqbot-official:
    build:
      context: ../..
      dockerfile: deploy/linux/Dockerfile.qqbot
    container_name: qqbot-official
    mem_limit: 900m
    restart: unless-stopped
    env_file: .env.official
    environment:
      - TZ=Asia/Shanghai
      - QQ_CHANNEL=official
      - OFFICIAL_PUBLIC_BASE_URL=https://official.mziran.cn
    volumes:
      - ./data/qqbot-official:/app/data
      - ./data/logs-official:/app/logs
    ports:
      - "127.0.0.1:8090:8080"
```

- 不需要 NapCat / wsproxy。
- 可共用现有 `imageguard` / `searxng`。
- 独立 `.env.official`，不提交。
- 独立 `data/qqbot-official`。
- 独立后台密码。

### 10.2 Caddy

在现有 `Caddyfile` 增加：

```caddy
official.mziran.cn {
    encode zstd gzip
    reverse_proxy 127.0.0.1:8090
    header {
        X-Content-Type-Options "nosniff"
        Referrer-Policy "no-referrer"
    }
}
```

### 10.3 域名 / 证书

所有者操作：

1. DNS 添加 `A official.mziran.cn → 110.42.203.207`
2. 腾讯云安全组放行 443（如未放行）
3. Caddy 自动申请证书
4. 验证 `https://official.mziran.cn`、`/api/ping`、登录页

> 域名未就绪前，用 SSH 隧道访问 `127.0.0.1:8090` 做 staging，不要提前改生产入口。

### 10.4 独立项目部署

- `warm_isle_official` 使用自己的 `main` 和发布节奏。
- 不合并回 `ai_companion` main。
- 不接入个人号版的自动部署 timer。
- 可以单独配置 `official-autodeploy.timer`，或先手动部署；出问题只回滚 official。
- 共享 Caddy 是基础设施，必须处理一个现实问题：Caddyfile 在主仓且被容器挂载。
  - **推荐 A**：在 `ai_companion` 的 Caddyfile 增加一段仅反向代理的 `official.mziran.cn` 配置；这是运维配置，不是官方业务代码合并。
  - **备选 B**：主仓 Caddyfile 改成 `import /etc/caddy/sites/*.caddy`，official 站点由服务器独立 snippet 管理；改动更大，暂不推荐。
  - 不要把 Caddyfile 整体搬到 official 仓，避免两个仓互相覆盖。
- 不改变 `bot.mziran.cn` 的个人号版行为。
- 新仓独立备份 `data/qqbot-official`，独立日志目录。

---

## 11. 里程碑（粗估）

> 1 名熟悉代码的全栈约 4–6 周；2 人并行约 3–4 周。不含 DNS/审核等待。

| 里程碑 | 内容 | 验收 |
|---|---|---|
| M0 | 新仓快照、upstream、AGENTS/README/HANDOFF/配置骨架 | 新仓 main 可构建；不碰 ai_companion main |
| M1 | 官方账号 / Token / WS / 文本收发 / 后台账号页 | 测试机器人私聊 echo |
| M2 | openid 身份映射、欢迎、聊天、人设、记忆 v2 | 私聊可记住用户；算法测试通过 |
| M3 | 图片 / 表情 / 语音 / ASR / 媒体上传 | 私聊图片、表情、语音条 |
| M4 | 主动消息、4+1、配额、开关、取消 | 主动策略与 5 条降级正确 |
| M5 | 知识库 / 心情 / 关系 / 复盘 / 成本 / 日志后台 | 全部页面可用，风格一致 |
| M6 | 独立部署、official.mziran.cn、HTTPS | 域名可访问，与个人号隔离 |
| M7 | 并发/重连/失败/安全/回归 | 全部测试 + 验收清单 |
| M8 | 独立发布、自动部署（可选）、交接 | 生产稳定，个人号版无影响 |

每个里程碑必须：

- `mvn test` / 前端测试通过
- 更新 CHANGELOG + HANDOFF
- 自测截图 / 接口记录
- 不携带 `.env`、密钥、data

---

## 12. 测试矩阵

### 12.1 单元测试

- Token 缓存 / 刷新 / 401
- WS 事件映射 / 去重 / 重连
- openid → 内部用户 ID
- `<SPLIT>` 解析：1–5 条、空段、超过 5、格式错误
- 4+1：
  - 4 条全被动
  - 5 条第 5 主动
  - 主动关闭 → 5 合 4
  - 配额不足 → 5 合 4
  - 新消息到达取消第 5
  - 第 5 失败不重试
- `msg_seq` 持久化 / 重启
- 配额：20/min、1000/day、10 QPS
- 主动开关事件
- 媒体上传/下载/格式转换
- 记忆 v2 算法：评分、检索、follow_up、过期
- 知识库解析窗口/内存保护
- 表情选择/点名
- 梗学习 / 表情搜索：点名命中、无图降级、敏感图过滤
- 语音概率/日限
- 主动消息 planner/backoff/neediness

### 12.2 集成测试（官方测试号）

- 分享链接添加 → 首次消息 → 欢迎
- 文本 1 条、4 条、5 条
- 图片、表情、语音、视频/文件（P1）
- 用户关闭主动 → 第 5 条合并
- 主动 quota / 频控模拟
- WS 断开重连
- 重启后 `msg_seq` 不重复
- 服务重启后记忆/关系/主动状态保留

### 12.3 前端

- 登录、账号、仪表盘、记忆、知识库、表情、语音、主动、关系、复盘
- 1440 桌面 + 390 移动截图
- 与当前暖色主题一致
- 隐藏 Qzone/好友/群聊入口

### 12.4 部署

- HTTPS、证书、Caddy
- 独立数据目录
- 后台密码
- 日志无密钥
- 重启恢复
- 备份恢复演练

---

## 13. 风险与注意事项

1. **openid 不能反查 QQ 号**：旧数据不自动迁移；不要承诺“无缝迁移”。
2. **用户可关闭主动**：第 5 条必须降级；不要写“不能关闭”。
3. **被动 4 次包含所有媒体**：不只是文本；语音/表情/兜底都计数。
4. **`msg_seq` 不能丢**：重启/重试必须持久化。
5. **不要全走主动**：会把用户开关变成聊天主链路依赖。
6. **主动消息配额**：20/min、1000/day 是每用户；第 5 条也要计入。
7. **官方 API 会变**：所有调用集中在一个 client，便于更新。
8. **媒体格式**：语音需 SILK；图片/表情/文件上传前检查大小。
9. **WS 权限**：intents 无权限会鉴权失败；记录并提示。
10. **密钥安全**：AppSecret 加密，token 不落库，日志脱敏。
11. **域名/DNS**：所有者操作，不提前改生产。
12. **当前生产静默 bug**：`push.quiet` 全天静默，官方版默认 23:30–08:00 并加校验。
13. **记忆可行动性阈值 0.7 偏严**：保留算法，做成可配置；验收时用测试样本确认 follow_up 能触发。
14. **知识库 P4 未实现**：不要把它当本期前置；本期只移植当前 main 已实现能力。
15. **提示词变更**：`<SPLIT>` 规则要写 CHANGELOG + prompt-changelog。

---

## 14. 验收清单

- [ ] 用户在 QQ 中通过分享链接/二维码添加官方机器人
- [ ] 首次私聊能收到欢迎语，openid 正确入库
- [ ] 人设、记忆 v2、事实/摘要、情感记忆、熟悉度、心情正常
- [ ] 知识库上传、解析窗口、检索注入正常
- [ ] 表情包自动收集、标签、选择、点名正常
- [ ] 图片理解、安全预筛正常
- [ ] TTS、音色克隆、ASR、语音条正常
- [ ] 主动消息全策略正常，免打扰/退避正常
- [ ] 4+1 拆分正确：4 被动；第 5 主动仅在允许时
- [ ] 用户关闭主动后自动 4 条，不报错、不中断聊天
- [ ] 新消息打断旧第 5 条
- [ ] 重启后 msg_seq / 记忆 / 心情 / 主动状态不丢
- [ ] 后台页面完整，风格与现有后台一致
- [ ] Qzone / 好友 / 群聊 / 频道入口均已隐藏
- [ ] `official.mziran.cn` HTTPS 可访问
- [ ] 个人号版 `bot.mziran.cn` 不受影响
- [ ] 所有测试通过，CHANGELOG / HANDOFF 已更新
- [ ] 无密钥、无 data、无日志提交

---

## 15. 提交与发布规则

- 主仓：新私有仓 `warm_isle_official` 的 `main`
- 功能开发用短期分支：`feat/official-*`；完成后合并新仓 main
- 永远不合并回 `ai_companion` main
- `origin` = 新仓；`upstream` = `ai_companion`
- 提交前缀：`feat(official):` / `fix(official):` / `docs(official):` / `test(official):`
- 每次提交更新 `CHANGELOG.md`；会话结束更新 `docs/HANDOFF.md`
- 任何 prompt 变更同步 `docs/prompt-changelog.md`
- 不同步开源仓；开源仓仍由所有者手动处理
- 不提交 `.env`、AppSecret、token、data、日志

---

## 16. 首条实现提示（给新会话）

```text
开始 M0：
1. 确认这是独立私有仓 warm_isle_official，origin 指向新仓，upstream 指向 ai_companion。
2. 读 docs/official-bot-plan.md 与 docs/qqbot-official-capabilities.md。
3. 先只做：新仓骨架/配置/新包/官方账号表/Token 服务/WS 连接/文本 echo。
4. 不要动 ai_companion 的个人号部署；不要实现群聊/频道/Qzone。
5. M1 完成标准：官方测试号私聊 "ping" → 回复 "pong"。
6. 提交并汇报 commit hash。
```
