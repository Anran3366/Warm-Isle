# QQ 陪聊机器人 · 完整开发方案 v2.1

> **开发机与运行机：Windows 11 + RTX 5070（同一台）** ｜ 我在 Mac 侧编写代码，经 Git 交付
> 开发只在**谷价时段**进行；高峰时段只做验收与 Qoder 前端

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
├── pom.xml
├── README.md
├── PLAN.md                    ← 本文件
├── docs/
│   ├── openapi.yaml           ← API 契约（我产出，双方只读）
│   ├── api-examples.json      ← 每个接口的真实响应示例
│   ├── web-guide.md           ← 给 Qoder 的开发说明
│   └── qoder-prompt.md        ← 给 Qoder 的提示词模板
├── src/main/java/com/qqbot/
│   ├── bot/                   # OneBot WS 客户端、消息分发、回复编排
│   ├── memory/                # SQLite、事实卡、摘要、抽取任务
│   ├── llm/                   # DeepSeek 客户端、prompt 组装、缓存
│   ├── emoji/                 # 表情库、标签、选图
│   ├── voice/                 # TTS Provider、silk 转码
│   ├── proactive/             # 主动消息：日程型 / 跟进型 / 沉默型
│   └── api/                   # REST 控制器
├── src/main/resources/
│   ├── static/                ← 前端构建产物（打包进 jar）
│   └── application.yml
├── web/                       ← ⚠️ Qoder 独占目录
│   ├── package.json
│   ├── src/views/{login,dashboard,persona,memory,emoji,voice,push,settings,logs}.vue
│   └── src/api/types.ts       ← 由 openapi-typescript 自动生成
├── tools/                     # ffmpeg.exe、silk_v3_encoder.exe
└── scripts/
    ├── build.bat              ← mvn package + 前端构建
    ├── start.bat / stop.bat
    ├── install-service.bat    ← NSSM 注册
    └── check-env.bat          ← 环境自检
```

**边界约定：`web/` 归 Qoder，其余归我。双方不交叉改。**

---

## 4. 分工与交付

| 角色 | 机器 | 负责 | 不碰 |
|---|---|---|---|
| **我（DSH）** | Mac | 后端、Bot 核心、记忆、主动消息、语音、API 契约、前端骨架 | `web/` 美化（交接后） |
| **Qoder** | Windows | `web/` 的 UI 美化、交互、响应式、图表 | Java 代码、`docs/` |
| **你** | Windows | 构建、运行、验收、决策 | 具体实现 |

### 交付物流转（因为开发机也是 Win）

```
① 我在 Mac 写代码 → git push 到私有仓库
② 你在 Windows：git pull
③ Windows 上直接构建：scripts\build.bat（mvn package + 前端构建）
④ 运行：scripts\start.bat（或已注册的 NSSM 服务）
⑤ 出问题：贴日志 / 截图给我
```

**好处**：Windows 上既是开发机也是运行机，构建产物（jar）不用跨平台传输，改完立刻能跑。

**注意**：Windows 需要装 **JDK 21（不是 JRE）+ Maven + Node 20 + Git**——因为构建在这里做。

### 前端协作流程（骨架 → 美化）

```
① 我产出 openapi.yaml + 可运行的前端骨架（9 页，能登录、调通真实接口）
② 我写 docs/qoder-prompt.md
③ 你在 Windows 上把仓库交给 Qoder，粘贴提示词
④ Qoder 只改 web/：视觉、交互、组件拆分、加载/空/错误态
⑤ 你验收 → 接口问题我修，界面问题它修，互不打架
```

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

## 8. 里程碑（谷价排期）

> 🔴 高峰 9:00–12:00 / 14:00–18:00（验收、Qoder 前端）
> 🟢 谷价 12:00–14:00 / 18:00–次日 9:00 / 周末（我写代码）

| 周 | 里程碑 | 产出 | 验收 |
|---|---|---|---|
| **W1** 10/22–10/25 | M0 环境 + M1 核心聊天 | jar 可跑 | 私聊连续 10 轮不串 |
| **W2** 10/26–11/01 | M2 记忆 + M1.5 图片理解 + M3a 契约 | 抽取日志、图片链路、openapi.yaml | 第二天记得昨天；发图她能看懂 |
| **W3** 11/02–11/08 | M3b 骨架 + Qoder 美化 + M4 表情/语音 | 9 页后台、语音条 | 后台可用、收到语音 |
| **W4** 11/09–11/15 | M5 主动消息 + M6 运维 | 主动推送、服务化 | 生病会问、断电自恢复 |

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

### B. 标识类（不敏感）

| # | 名称 | 用途 | 示例 | 何时 |
|---|---|---|---|---|
| B1 | 机器人 QQ 号 | 白名单/自身识别 | 123456789 | W1 |
| B2 | 你的 QQ 号 | 白名单 | 987654321 | W1 |
| B3 | Windows 项目路径 | 部署位置 | `D:\qqbot` | W1 |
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

## 10. Windows 环境与部署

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

1. `git clone` 到 `D:\qqbot`；
2. `scripts\check-env.bat` 自检（JDK/Maven/Node/ffmpeg 版本）；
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
| 本地路径 | `D:\qqbot` |
| 默认分支 | `main` |
| 开发分支 | `feat/*`，合并回 main 打 tag |
| 本地克隆路径 | `D:\qqbot` |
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
2. 打包给你，你在 Windows 上解压到 `D:\qqbot` 再提交；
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
git clone <仓库地址> D:\qqbot
cd /d D:\qqbot
scripts\check-env.bat
```

把 `check-env.bat` 的完整输出贴给我，我据此判断环境是否就绪、需要补什么。
