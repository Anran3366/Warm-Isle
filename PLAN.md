# QQ 陪聊机器人 · 完整开发方案 v2.2

> **原计划：Windows 11 + RTX 5070 本机开发并运行**（2026-10-23 起生产已迁到 Linux 云服务器 + Docker）
> ｜ 后端由 Mac 侧编写，前端由 Qoder 在 Mac 侧编写，经 Git 交付
> 开发只在**谷价时段**进行；高峰时段只做验收与 Qoder 前端
> 最后更新：2026-11-06

> **2026-11-06 说明**：本文件最初是 M0–M6 的开发计划，现计划内里程碑已**全部完成**，
> 实际进度远超原计划（多账号、记忆 v2 + 星图、知识库向量检索、开源发布等均为计划外新增）。
> 本文件保留作为**总体方案与历史记录**；当前实时状态以 `docs/STATUS.md`（能力清单）、
> `docs/UNFINISHED.md`（待办）、`docs/HANDOFF.md`（交接）为准。

---

## 0. 当前进度（2026-11-06）

| 模块 | 状态 | 说明 |
|---|---|---|
| 技术方案与契约 | ✅ 完成 | `PLAN.md` + `docs/api-contract.md`（多账号、知识库、密码修改、记忆等接口均已实现） |
| 后端 M1 核心聊天 | ✅ 完成并上线 | 拆条发送 + 打字延迟 + 心情状态机 + 情感记忆 + 复读守卫 + 媒体预判（生成前先决定发图/语音） |
| 记忆（M2 → v2） | ✅ 完成并上线 | 事实卡 + 摘要 → **记忆 v2 P1–P3**：四类记忆、00:05 夜间整理、可行动性打分（≥0.65 排主动回忆）、连续遗忘曲线 / 复习回满 / 生日钉住 |
| 记忆语义召回 | ✅ 完成并上线 | bge-small-zh 向量（imageguard `/embed`）与关键词融合召回；记忆块收敛（只注入真命中，负面旧事降权，不主动翻旧账） |
| 记忆星图 | ✅ 完成并上线 | 后台 `/memory/star` 三旋臂星系、按强度铺满、悬停高亮链路；官网星图经公开统计接口 `/api/public/memory-stats` 实时渲染 |
| 主动消息（M5） | ✅ 完成并上线 | 跟进/追问/停手/抱怨 + 早安/晚安/沉默；已改为**逐账号**调度；记忆主动回忆已接入（每天 2 条） |
| 图片理解（M1.5） | ✅ 完成并上线 | 本地 guard 预筛（CLIP/NSFW/OCR）+ 云端视觉模型；h2c 与超时问题已修 |
| 表情包（M4） | ✅ 完成并上线 | 自动入库（保留 GIF）+ 模型打标签 + 按情绪发送 + 快速通道落库 + 发图说人话 |
| 语音（M4） | ✅ 完成并上线 | MiMo TTS + 音色克隆 + 语气指令 + 概率/日限可配（点名 0.9 / 标记 0.7 / 日常 0.2）；4 小时冷却暂不可配 |
| 话题屏蔽 | ✅ 完成并上线 | 预置色情/赌博/毒品/政治敏感四类，命中不走模型 |
| 知识库 | ✅ 完成并上线 | 上传/清洗/切片/自动分类/夜间入库；检索 raw + 关键词粗排 + **向量重排**；**回复指引库 45 场景**；风格语料 4620 条（Muice 620 + LCCC 4000） |
| 提示词工程 | ✅ 完成并上线 | 规则 6 块重写（-48%）；动态拼装：人设切片 + 规则按场景注入，system 由 2700 字降到 750–1260 字 |
| 多机器人账号 | ✅ 完成并上线 | 每账号独立 NapCat 容器 + 独立 SQLite；扫码添加/切换/下线/删除；NapCat / SnowLuma 双协议端 |
| 前端后台 | ✅ 完成并联调 | 仪表盘/账号/聊天记录/记忆/记忆星图/人设/表情/语音/知识库/推送/日志/话题屏蔽/设置/关于 + 扫码登录 |
| 部署（M6） | ✅ 完成并上线 | **腾讯云 Ubuntu + Docker Compose + Caddy + 三域名备案上线**（Windows 本地已停用）；自动部署 timer 曾停用，以手动 build-jar.sh 流程为准 |
| 开源发布 | ✅ 完成 | Gitee `warm_isle` + GitHub 镜像（AGPL-3.0，单提交快照，2026-11-05 已同步 `ece442a`） |
| SaaS 化 | 🚧 进行中 | `feat/saas` 分支后端已完成（多租户/计费/额度），前端与联调未做，未合并 main——见 `docs/UNFINISHED.md` |


---

## 0. 一句话目标

Windows 台式机 7×24 跑一个 QQ 私人陪聊机器人：会聊天、记得住你、发表情包、偶尔发语音条、**生病第二天主动关心、半天没消息主动找你**，配一个局域网可视化后台。

---

## 1. 技术栈

| 层 | 选型 | 说明 |
|---|---|---|
| 协议端 | **NapCat**（OneBot v11，Windows 版） | 扫码登录，出站连接，无需公网 IP |
| 后端 | **Java 21 + Maven + Spring Boot 3** | Bot 核心 + REST API，**在 Windows 上构建** |
| 前端 | **Vue 3 + TS + Vite + Element Plus + Pinia + ECharts** | 我出骨架，Qoder 在 Windows 上美化 |
| 存储 | **SQLite（WAL 模式）** | 单机足够，文件即备份 |
| 大脑 | **DeepSeek API**（deepseek-flash） | 云端，前缀缓存省钱 |
| 语音 | **MiMo-V2.5-TTS API** + silk 转码 | Provider 可替换 |
| 图像理解 | **deepseek-flash 原生 vision** + 本地 CLIP 预筛 | 图片先过本地敏感检测，再送模型 |
| 部署 | **NSSM** 注册服务 + 自动登录 + 断电自启 | 断电后自动恢复 |

---

## 2. 架构

```
┌──────────────── Windows 台式机（开发 + 运行）────────────┐
│                                                          │
│  QQ ←→ NapCat ──ws://127.0.0.1:3001──▶ Java 进程 (jar)   │
│                                            │             │
│                            ┌───────────────┼─────────┐   │
│                            │               │         │   │
│                       Bot 核心         REST API  静态前端 │
│                    (消息/记忆/主动)      /api/**   (jar内) │
│                            │                         │   │
│                         SQLite                       │   │
│                                                          │
│  浏览器 ── http://<局域网IP>:8080 ──▶ 管理后台            │
└──────────────────────────────────────────────────────────┘
             │ HTTPS                      │ HTTPS
             ▼                            ▼
      DeepSeek API                  MiMo TTS API
```

---

## 3. 仓库结构

```
qqbot/
├── README.md
├── PLAN.md                      ← 本文件
├── docs/
│   ├── api-contract.md          ← API 契约（25 个接口，Qoder 只读）
│   └── qoder-prompt.md          ← Qoder 任务书（P1/P1.5/P2/P3）
├── web/                         ← ✅ 前端（Qoder 负责）
│   ├── src/views/               ← 9 个页面
│   ├── src/components/          ← EmptyState 等公共组件
│   ├── src/mock/                ← 常规 Mock + extreme 场景
│   ├── src/api/                 ← client.ts / types.ts
│   ├── src/styles/theme.css     ← 亮/暗主题变量
│   └── vite.config.ts           ← 按需引入 / PWA / 代理
├── src/main/java/com/qqbot/     ← ⏳ 后端（M1 起）
│   ├── bot/                     # OneBot WS、消息分发、回复编排
│   ├── memory/                  # SQLite、事实卡、摘要、抽取
│   ├── llm/                     # DeepSeek 客户端、prompt 组装
│   ├── emoji/ voice/ image/     # 表情库、TTS、图片理解
│   ├── proactive/               # 主动消息
│   └── api/                     # REST 控制器
├── src/main/resources/
│   ├── static/                  ← 前端构建产物（打进 jar）
│   └── application.yml
├── tools/                       ← ffmpeg.exe、silk 编码器
└── scripts/
    ├── setup.bat                ← ✅ 一键装环境（winget）+ 克隆 + 报告
    ├── setup-windows.ps1
    ├── check-env.bat            ← ✅ 环境复检
    ├── build.bat                ← ⏳ 构建（M1 提供）
    ├── start.bat / stop.bat     ← ⏳
    └── install-service.bat      ← ⏳ NSSM 注册
```

**边界约定：`web/` 归 Qoder，其余归我。双方不交叉改。**

---

## 4. 分工与交付

| 角色 | 机器 | 负责 | 不碰 |
|---|---|---|---|
| **我（DSH）** | Mac | Java 后端、Bot 核心、记忆、主动消息、语音、图片链路、API 契约 | `web/` |
| **Qoder** | Mac（独立克隆 `~/Documents/ai_companion-qoder`） | `web/` 全部：页面、主题、移动端、PWA、边界数据、P3 增强 | `src/`、`docs/`、`main` |
| **你** | Windows | 部署、验收、决策 | 具体实现 |

### 分支与交付流

```
我    ：src/ + docs/  →  feat/m1-core  →  你验收  →  main
Qoder ：web/         →  feat/web       →  我验收  →  main
你    ：Windows      →  git pull       →  scripts\build.bat  →  运行  →  贴日志
```

- `main` 只做合并，双方都不在 `main` 上直接开发；
- 每个里程碑打 tag：`m1`、`m2`…，tag 必须“能在 Windows 上构建并启动”；
- 我在 Mac 上就能编译（本机 JDK 23 + Maven 3.9），只有最终运行验证在 Windows。

### 前端现状

| 阶段 | 内容 | 状态 |
|---|---|---|
| P1 | 9 页实现 + 暗色 + 移动端 + keep-alive 流畅度 | ✅ 已合并 |
| P1.5 | 图片理解配置 + 表情来源筛选 | ✅ 已合并 |
| P2 | 空状态与插画 / PWA / 动效 / 可访问性 / 边界数据 | ✅ 已合并 |
| P3 | 12 项功能增强（Token 可视化、批量操作、快捷键…） | ✅ 已合并 |

### 给 Qoder 的硬约束

- **不得修改** `docs/`、`src/`、`pom.xml`；
- **不得改接口字段名**，类型以 `web/src/api/types.ts` 为准；
- 用 **Element Plus 现有组件**，不引入新 UI 框架；
- 不改 `vite.config.ts` 的 `base` 与代理配置；
- 每页保留统一布局、加载态、空状态、错误提示；
- 提交前 `npm run build` 必须过。

---

## 5. API 契约（我实现，Qoder 消费）

统一前缀 `/api`，JSON，认证用 HttpOnly session cookie。

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/api/auth/login` | 密码登录 |
| POST | `/api/auth/logout` | 退出 |
| GET | `/api/status` | 机器人/NapCat 状态、今日消息数、今日花费 |
| GET | `/api/usage?from&to` | 用量与费用曲线（ECharts） |
| GET/PUT | `/api/settings` | 模型、限流、预算、静默时段 |
| GET/POST/PUT/DELETE | `/api/personas` | 人设增删改查 |
| POST | `/api/personas/{id}/activate` | 切换当前人设 |
| GET | `/api/prompt/preview` | **本次回复实际使用的 prompt** |
| GET | `/api/facts?category&q&page` | 事实卡列表 |
| POST/PUT/DELETE | `/api/facts`、`/api/facts/{id}` | 事实卡增删改 |
| GET | `/api/facts/pending` | 待确认事实 |
| POST | `/api/facts/{id}/confirm` \| `/reject` | 确认/拒绝 |
| GET | `/api/summaries?from&to` | 每日摘要 |
| GET | `/api/messages?q&from&to&page` | 聊天记录检索 |
| POST | `/api/memory/extract` | 手动触发抽取 |
| GET/POST/DELETE | `/api/emoji` | 表情包列表/上传/删除 |
| PUT | `/api/emoji/{id}` | 修改标签 |
| POST | `/api/emoji/{id}/test-send` | 试发到 QQ |
| GET/PUT | `/api/voice/config` | 音色、语速、开关 |
| POST | `/api/voice/test` | 试听 |
| GET/PUT | `/api/push/config` | 主动消息配置 |
| GET | `/api/push/history` | 主动消息历史 |
| POST | `/api/push/test` | 立即发一条测试 |
| GET | `/api/logs?level&tail` | 日志（轮询或 SSE） |

**错误格式**：`{ "code": "FACT_NOT_FOUND", "message": "…", "traceId": "…" }`

---

## 6. 数据模型（SQLite）

```sql
messages(id, qq_id, role, content, kind, created_at)
facts(id, qq_id, category, key, value, confidence, status,
      first_seen, last_confirmed, source_msg_id)
summaries(id, qq_id, date, text)
followups(id, qq_id, topic, detail, due_at, priority,
          status, created_at, sent_at, resolved_at)
proactive_log(id, qq_id, type, content, sent_at, replied_at)
emoji(id, path, emo_tags, scene_tags, enabled)
personas(id, name, content, active)
settings(key, value)
usage(id, model, input_tokens, output_tokens, cached_tokens, cost, created_at)
auth_sessions(id, token_hash, created_at, expires_at)
```

**事实卡上限 200 条**；冲突时旧条目标 `outdated` 保留历史。

---

## 7. 记忆与主动消息（要点）

| 项 | 设计 |
|---|---|
| 抽取 | 每天 **12:00:05**（谷价起点），窗口 = 前一日 12:00 → 当日 12:00 |
| 水位线 | `last_extracted_at`，失败不推进；开机补跑 |
| 事实卡 | 每天最多更新一次（保护前缀缓存） |
| Prompt 顺序 | 人设（固定）→ 成长档案（已采纳）→ 常驻画像 / 四路召回 / 表达 → 最近 20 轮 → 当前消息 |
| 主动-日程型 | 早安 8:30–9:30、晚安 22:30–23:30（随机） |
| 主动-跟进型 | 关键词实时登记（生病/面试/考试…），到期带记忆发问 |
| 主动-沉默型 | 6 小时无消息 + 活跃时段 + 未回复不追加 |
| 防轰炸 | 日上限 3 条、间隔 ≥2h、23:30–8:00 静默、上条未回不追加 |

---

## 7.2 记忆自进化（v3，2026-11-17 上线）

在 v2「四类记忆 + 遗忘曲线 + 向量召回」之上，补三个循环：

- **对话内**：`RecallPlanner` 包住 `MemoryRecall`，加常驻画像、纪念日、到期跟进、忽然想起、表达方式；附加段总长 ≤300 字，避免 prompt 变长反而稀释重点。
- **每天 00:20**：`MemoryReflector` 读当天对话 / 摘要 / 新记忆 / 复盘问题，产出 `insights`、`lessons`、`growth`、`conflicts`；每条必须引用已有记忆 id，没有证据直接丢；否认过的称呼过滤。`MemoryConsolidator` 随后合并同 key 冲突、去重、校准 facts。
- **每周日 02:10**：`ExpressionMiner` 从「她说过、对方接住了」的句子里挖表达方式，默认 pending，人工审核后注入。

配套：

| 能力 | 实现 |
| --- | --- |
| 常驻画像 L0 | `ProfileSnapshotService`，≤160 字，缓存 12h，反思/巩固后重建 |
| 成长档案 | `growth_notes` 表；只注入 approved，≤3 条 / 120 字 |
| 表达方式 | `expressions` 表；按二元组重叠挑 1–2 条，≤100 字 |
| 人物档案 | `friend_profile` 加 address/stage/traits/taboos/important_dates；反思 + 确定性 backfill |
| 证据链 | `memory_evidence` 表；洞察 ← 旧记忆 id |
| 记忆体检 | `MemoryAuditService`：矛盾 / 快忘 / 过时 / 重复 / 待审 |
| 观测台 | `MemoryTimelineService`：洞察 / 经验 / 成长 / 未完成 |
| 星图 | 节点带 strength/evidence/conflict；证据边金虚线、矛盾边红虚线 |

接口前缀 `/api/memory/evolve`；后台页面 `/memory/evolve`。开关 `memory.evolve.enabled`，默认开。

## 7.5 图片理解

### 链路

```
QQ 发图 → NapCat image 段 → 下载 → 本地 CLIP 敏感预筛
  → 通过：长边 ≤1024 / q80 压缩 → base64 → deepseek-flash(vision)
  → 未通过：不送模型，本地删除，回一句「这个我不看」
```

### 参数

| 项 | 值 |
|---|---|
| 单条最多图片 | 3 张 |
| 压缩 | 长边 ≤1024，JPEG q80 |
| 动图 | 取第一帧 |
| 每日上限 | 30 张（超出只回文字并提示） |
| 图片留存 | 仅存缩略图 + 哈希，7 天清理 |
| 历史回放 | **只回放文字描述，不回放原图**（控制成本） |
| 表情包 | 用户发来的表情包**自动入库**，打情绪/场景标签 |

### 敏感图片（不送模型）

- 本地 **CLIP zero-shot** 预筛（证件/银行卡/护照/私密照等提示词），5070 上约 50ms/张；
- 命中直接丢弃，不下载到磁盘、不发送、不记录原图；
- 预筛模型不可用时**默认不解析图片**（安全优先），后台可查看状态。

### 成本

- 单张约 800–1500 tokens，按输入 1 元/百万 ≈ **不到 1 分钱/张**；
- 30 张/天 ≈ 0.3 元上限，已计入预算。

---

## 8. 里程碑与状态

> 🔴 高峰 9:00–12:00 / 14:00–18:00（验收、Qoder 前端）
> 🟢 谷价 12:00–14:00 / 18:00–次日 9:00 / 周末（我写代码）

| 阶段 | 内容 | 状态 |
|---|---|---|
| **M0 环境** | 依赖、NapCat、Key | ✅ 完成（后迁移到云端 Docker） |
| **M1 核心聊天** | OneBot 接入、私聊回复、人设、短期记忆 | ✅ 完成（2026-10-22 端到端实测，现已线上运行） |
| **M1.5 图片理解** | vision + 敏感预筛 | ✅ 完成（本地 guard 预筛已随 imageguard 容器上线） |
| **M2 长期记忆** | 抽取、事实卡、摘要、待确认 | ✅ 完成；并演进为**记忆 v2**（四类记忆 + 夜间整理 + 遗忘曲线，见 `docs/memory-design.md`） |
| **M3a 后端接口** | 25+ 个 REST 接口 | ✅ 完成（接口清单见 `docs/api-contract.md`，实际已远超 25 个） |
| **M3b 管理后台** | Vue3 后台 | ✅ **已完成并合并**（页面已从 9 页扩展到 14+ 页） |
| **M3c 联调** | 前后端真实接口对接 | ✅ 完成（线上 bot.mziran.cn 即联调产物） |
| **M4 表情 + 语音** | 选图策略、MiMo TTS、silk 转码 | ✅ 完成（含音色克隆与语气指令） |
| **M5 主动消息** | 日程型 / 跟进型 / 沉默型 | ✅ 三类全部跑通（2026-10-22），后扩展逐账号调度与主动回忆 |
| **M6 运维加固** | 服务化、日志、备份、自恢复 | ✅ 云端方案完成（Docker Compose + Caddy + 自动部署脚本）；每日备份 cron 待配置（见 UNFINISHED） |
| **P3 前端增强** | 12 项 | ✅ 已完成并合并 |
| **计划外：多账号** | 独立容器 + 独立库 + 扫码管理 | ✅ 上线（含 NapCat/SnowLuma 双协议） |
| **计划外：记忆 v2** | 四类记忆 + 向量召回 + 星图 | ✅ P1–P3 上线（P4 设定注入待做） |
| **计划外：记忆 v3** | L0 画像 + 反思 + 巩固 + 成长 + 表达 + 人物档案 + 观测台 + 星图证据/矛盾 | ✅ 2026-11-17 上线（插件契约待做） |
| **计划外：知识库增强** | 向量重排 + 回复指引库 + 风格语料 | ✅ 上线 |
| **计划外：插件框架 v3** | config / storage.tables / schedules / 每插件独立 SQLite / 自动配置页与历史 | ✅ 2026-11-18 上线（tools/context 待做） |
| **计划外：开源** | Gitee warm_isle + GitHub 镜像 | ✅ 已发布（AGPL-3.0 单提交快照） |
| **计划外：官网** | mziran.cn / web.mziran.cn | ✅ 上线（含备案与实时星图） |
| **进行中：SaaS** | 多客户托管 | 🚧 `feat/saas` 后端完成，前端/联调未做，未合并 |

**实际节奏**：原 W1–W4 周计划已于 2026-10 月底全部消化完毕；2026-11 起进入「线上打磨 + SaaS 化」阶段，新待办以 `docs/UNFINISHED.md` 为准。

---

## 9. 需要你提供的清单

### A. 密钥类（敏感，只发一次）

| # | 名称 | 用途 | 从哪拿 | 格式 | 何时 |
|---|---|---|---|---|---|
| A1 | **DeepSeek API Key** | 聊天生成 | platform.deepseek.com → API Keys | `sk-` 开头 | **W1，最先** |
| A2 | **MiMo API Key** | 语音合成 | platform.xiaomimimo.com | 平台 token | W3 前 |
| A3 | **后台管理密码** | 登录后台 | 你定（8 位以上） | 自定义 | W3 |
| A4 | **NapCat Access Token** | OneBot 鉴权 | 我生成或你定 | 随机串 | W1 |

> ⚠️ **不需要你的 QQ 密码**——NapCat 扫码登录。

> 当前状态：**A1–A4、B1–B3、B5、C1–C4 均待提供**；B4 仓库地址已提供。

### B. 标识类（不敏感）

| # | 名称 | 用途 | 示例 | 何时 |
|---|---|---|---|---|
| B1 | 机器人 QQ 号 | 白名单/自身识别 | 123456789 | W1 |
| B2 | 你的 QQ 号 | 白名单 | 987654321 | W1 |
| B3 | Windows 项目路径 | 部署位置 | `E:\qqbot` | W1 |
| B4 | Git 仓库地址 | 代码同步 | **https://gitee.com/menran/ai_companion.git** | ✅ 已提供 |
| B5 | 台式机局域网 IP | 后台访问 | 192.168.1.50 | W3 |

### C. 内容类（决定“像不像人”）

| # | 名称 | 说明 | 何时 |
|---|---|---|---|
| C1 | **人设** | 名字、性别感、年龄感、说话风格、语气词、禁忌 | W1 |
| C2 | **冷启动画像** | 称呼、城市、职业、作息、2–3 个偏好 | W1 |
| C3 | **表情包素材** | 一批图片，按文件名打标签 | W3 |
| C4 | **主动消息偏好** | 早晚时间、沉默阈值（默认 6h） | W4 |

### D. 不需要、也别发

- ❌ QQ 账号密码（扫码）
- ❌ 身份证/银行卡/住址等敏感信息
- ❌ DeepSeek 账号密码（只要 Key）
- ❌ Windows 远程桌面密码

### E. 安全约定

1. Key 只写进本地 `.env` / `config.yaml`，**不进仓库**（`.gitignore` 排除）；
2. 建议给 bot 单独建 Key 并设日消费上限；
3. NapCat 只监听 127.0.0.1，后台只在内网开放，**不做公网映射**。

---

## 10. 环境与部署

> **2026-10-23 起生产环境已迁到云端**：`110.42.203.207`（Ubuntu + Docker Compose + Caddy + 自动部署），
> 详见 [docs/runbook.md](docs/runbook.md)。以下 Windows 内容保留作为**本地构建机**参考，
> 本地只需 JDK 21 / Maven / Node 20，不再运行服务与 NapCat。

### Windows 构建机（历史参考）

### 必须装（构建 + 运行）

| 软件 | 版本 | 用途 |
|---|---|---|
| JDK | **21**（Temurin） | 构建 + 运行 jar |
| Maven | 3.9+ | 构建 |
| Node.js | 20 LTS | 前端构建（Qoder 也需要） |
| Git | 最新 | 拉代码 |
| ffmpeg | 最新 | 音频转码 |
| NSSM | 2.24+ | 注册 Windows 服务 |
| NapCat | 最新 Windows 版 | QQ 接入 |

### 部署步骤

0. `git clone` 到 `E:\qqbot`；
1. 双击 **`scripts\setup.bat`**：自动用 winget 装依赖、克隆/校验代码、生成桌面 `env-report.txt`；
2. `scripts\check-env.bat` 复检（JDK/Maven/Node/ffmpeg 版本）；
3. `scripts\build.bat` 构建（前端 + 后端 → 单 jar）；
4. NapCat 扫码登录，记录 OneBot 端口与 token；
5. `scripts\install-service.bat` 用 NSSM 注册服务；
6. 浏览器访问 `http://<局域网IP>:8080`，密码登录；
7. 电源：永不睡眠；`Autologon` 自动登录；BIOS 断电来电自启。

---

## 11. 验收标准

- [ ] 私聊能连续对话，20 轮内上下文不串
- [ ] 第二天记得前一天说的事
- [ ] 生病后次日主动问候；6 小时无消息会主动找
- [ ] 后台可改人设、查看/编辑/删除事实卡、上传表情
- [ ] QQ 能收到真正的语音条
- [ ] 断电重启后 5 分钟内自动恢复
- [ ] 日均成本 < ¥0.5

---

## 12. 风险

| 风险 | 应对 |
|---|---|
| QQ 风控/封号 | 小号、限流、不群发 |
| NapCat 协议失效 | 版本锁定、社区跟进、掉线告警 |
| MiMo API 变动 | Provider 抽象，可切本地 Qwen3-TTS |
| 断电/重启 | 自动登录 + NSSM + 抽取补跑 |
| 记忆变脏 | 上限 200、待确认机制、后台可编辑 |
| 开发成本 | 谷价批量开发、单次任务清单化 |
| Windows 环境问题（编码/路径/权限） | 全 UTF-8、项目放 D 盘非系统目录、NSSM 以服务账户运行 |

---

## 13. 仓库与协作配置

| 项 | 值 |
|---|---|
| 平台 | **Gitee（私有仓库）** |
| 仓库地址 | **https://gitee.com/menran/ai_companion.git** |
| 仓库名 | `ai_companion` |
| 默认分支 | `main`（生产分支，随时可构建可部署） |
| 开发分支 | `feat/*`（如 `feat/saas`、`feat/web`、`feat/linux`），合并回 main |
| 本地开发目录 | Mac：`~/Documents/deepseek-harness/default-workspace`（后端 + 前端主工作区） |
| 运维副本 | 服务器 `/opt/qqbot-src`（与 main 同步，供自动部署/手动构建） |
| 目录规范 | 见第 3 节 |

### 分支与提交约定

- 分支：`main`（可运行）← `feat/m1-core`、`feat/m2-memory`、`feat/m3-web` …
- 提交信息：`feat: 描述` / `fix: 描述` / `docs: 描述` / `chore: 描述`
- 里程碑 tag：`m1`、`m2`、`m3`、`m4`、`m5`、`m6`
- 每个 tag 都必须是“能在 Windows 上构建 + 启动成功”的状态

### 推送权限（两种方案，二选一）

**方案 A：部署公钥（推荐）**
1. 我在 Mac 生成一对 SSH key（只用于这个仓库）；
2. 你把公钥贴到 Gitee：仓库 → 管理 → **部署公钥** → 勾选“启用写权限”；
3. 我就能直接 `git push`，你只管在 Windows `git pull`。

**方案 B：手动搬运（不需要授权）**
1. 我在本地把代码写好；
2. 打包给你，你在 Windows 上解压到 `E:\qqbot` 再提交；
3. 代价是每次都多一步手工操作。

### 初始提交内容（仓库建好后第一版）

```
README.md            # 项目说明 + 快速开始
PLAN.md              # 本计划
.gitignore           # target/ node_modules/ dist/ data/ *.log .env
docs/                # 契约文档（后续追加）
scripts/check-env.bat# 环境自检
```

### 你在 Windows 上的第一步

```bash
git clone <仓库地址> E:\qqbot
cd /d E:\qqbot
scripts\check-env.bat
```

把 `check-env.bat` 的完整输出贴给我，我据此判断环境是否就绪、需要补什么。
