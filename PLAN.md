# QQ 陪聊机器人 · 完整开发方案 v2.2

> **开发机与运行机：Windows 11 + RTX 5070（同一台）** ｜ 我在 Mac 侧编写后端，Qoder 在 Mac 侧写前端，经 Git 交付
> 开发只在**谷价时段**进行；高峰时段只做验收与 Qoder 前端
> 最后更新：2026-10-22

---

## 0. 当前进度（2026-10-23）

| 模块 | 状态 | 说明 |
|---|---|---|
| 技术方案与契约 | ✅ 完成 | `PLAN.md` + `docs/api-contract.md`（已补多账号、知识库、密码修改等接口） |
| 前端后台 | ✅ 完成并合并 | 页面：仪表盘/账号/聊天记录/记忆/人设/表情/语音/知识库/推送/日志/话题屏蔽/设置/关于 |
| 后端 M1 核心聊天 | ✅ 完成 | 拆条发送 + 打字延迟 + 心情状态机 + 情感记忆 |
| 记忆（M2） | ✅ 完成 | 事实卡 + 每日摘要 + 抽取水位线 |
| 主动消息（M5） | ✅ 完成 | 跟进/追问/停手/抱怨 + 早安/晚安/沉默；已改为**逐账号**调度 |
| 图片理解（M1.5） | ✅ 完成 | 本地 CLIP/NSFW/OCR 预筛 + 视觉模型；修过 h2c 与超时问题 |
| 表情包（M4） | ✅ 完成 | 自动入库（保留 GIF）+ 模型打标签 + 聊天中按情绪发送 |
| 语音（M4） | ✅ 完成 | MiMo TTS + 音色克隆 + 语气指令 + 概率/日限可配；确认是语音条 |
| 话题屏蔽 | ✅ 完成 | 命中不走模型，支持 refuse/deflect/silent |
| 知识库 | ✅ 完成 | 上传/清洗/切片/自动分类/夜间入库 + 聊天检索 top-3 |
| 多机器人账号 | ✅ 完成 | 每账号独立容器 + 独立库 + 扫码登录/下线 + 后台切换 |
| 部署 | ✅ 完成 | **Linux 云服务器 + Docker Compose + Caddy + 自动部署**（Windows 本地已停用） |
| 后台密码 | ✅ 完成 | 设置页可改，加盐哈希存 `shared.db`，旧会话失效 |
| 聊天记录 | ✅ 完成 | 按用户（全部/指定 QQ）+ 时间范围 + 关键词筛选，显示发送者 QQ |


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
| Prompt 顺序 | 人设（固定）→ 画像（每日）→ 检索记忆 → 最近 20 轮 → 当前消息 |
| 主动-日程型 | 早安 8:30–9:30、晚安 22:30–23:30（随机） |
| 主动-跟进型 | 关键词实时登记（生病/面试/考试…），到期带记忆发问 |
| 主动-沉默型 | 6 小时无消息 + 活跃时段 + 未回复不追加 |
| 防轰炸 | 日上限 3 条、间隔 ≥2h、23:30–8:00 静默、上条未回不追加 |

---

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
| **M0 环境** | Windows 依赖、NapCat、Key | ✅ 依赖已装齐（`E:\tools`），NapCat/Key 待你配置 |
| **M1 核心聊天** | OneBot 接入、私聊回复、人设、短期记忆 | ✅ 已跑通（2026-10-22 端到端实测） |
| **M1.5 图片理解** | vision + 敏感预筛 | ✅ 已跑通（2026-10-22）；本地 CLIP 预筛待 GPU 环境 |
| **M2 长期记忆** | 12:00 抽取、事实卡、摘要、待确认 | ✅ 已跑通（2026-10-22） |
| **M3a 后端接口** | 25 个 REST 接口 | ⏳ |
| **M3b 管理后台** | Vue3 九页 + P1/P1.5/P2 | ✅ **已完成并合并** |
| **M3c 联调** | 前后端真实接口对接 | ⏳ |
| **M4 表情 + 语音** | 选图策略、MiMo TTS、silk 转码 | ⏳ |
| **M5 主动消息** | 日程型 / 跟进型 / 沉默型 | ✅ 三类全部跑通（2026-10-22）：跟进、二次追问、停手、早安/晚安、6 小时沉默 |
| **M6 运维加固** | NSSM、日志、备份、断电自启 | 🚧 部分完成：NSSM 服务 + 日志轮转 + 登录自启（免扫码待定，见 runbook） |
| **P3 前端增强** | 12 项 | ✅ 已完成并合并 |

**实际节奏**：W1 已完成 M0 脚本 + 全部前端；后续时间取决于 Windows 环境就绪时间。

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
| 本地路径 | `E:\qqbot` |
| 默认分支 | `main` |
| 开发分支 | `feat/*`，合并回 main 打 tag |
| 本地克隆路径 | `E:\qqbot` |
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
