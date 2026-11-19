# 暖屿 · 小满 · Warm Isle

> **开源说明**：公开版本在 [Gitee · warm_isle](https://gitee.com/menran/warm_isle) 与 [GitHub · Warm-Isle](https://github.com/Anran3366/Warm-Isle)。
> 开源仓由所有者**手动同步**，任何会话/脚本/CI 均不得自动推送；同步流程见
> [docs/open-source-policy.md](docs/open-source-policy.md)。
> 本仓为私有主仓，包含生产配置与商业方案，**请勿公开**。

## 线上地址

- 官网：<https://web.mziran.cn>
- 后台：<https://bot.mziran.cn>
- 个人主页：<https://mziran.cn>
- 备案：<a href="https://beian.miit.gov.cn/" target="_blank">宁ICP备2026004264号-1</a>


**Warm Isle（暖屿 · 小满）** 是一个自托管的 **QQ 陪聊机器人 / QQ 机器人框架**，用 **DeepSeek** 做对话模型、
**NapCat 或 SnowLuma（OneBot v11）** 接 QQ。她能聊天、记得住你、发表情包、发语音条、看得懂图，还会在合适的时候主动找你，
并配了一个功能完整的网页后台：**多机器人账号**、知识库（RAG）、**语音克隆**、聊天记录检索。

适合想自己部署一个「有长期记忆的 QQ AI 女友/男友/搭子」的人，也适合想研究
**DeepSeek 接入 QQ**、**NapCat / SnowLuma（OneBot v11）协议**、**长期记忆与主动消息设计** 的开发者。

> **名字含义**：暖（有温度、不敷衍）+ 屿（一座只属于你的小岛），后来加了机器人名「小满」做区分。
> 不追求热闹，只做一个安静陪着你的地方。英文名 **Warm Isle**。

> **命名说明**：Gitee 上另有一个同名的「暖屿 / Warm Isle」项目（2026-06 创建，FastAPI + Vue 的 AI 情感陪伴 App）。
> **本项目是跑在 QQ 上的陪聊机器人（Java / Spring Boot / OneBot v11），与它没有任何关系，也不是它的 fork。**

> 进度见 [docs/STATUS.md](docs/STATUS.md) ｜ 运维见 [docs/runbook.md](docs/runbook.md) ｜ 变更历史见 [CHANGELOG.md](CHANGELOG.md) ｜ 完整方案见 [PLAN.md](PLAN.md)

## 当前形态（2026-11-17）

**生产环境跑在一台 Linux 云服务器上**，Docker Compose 编排 + Caddy 反代（80/443，自动 HTTPS）。

```
官网       https://web.mziran.cn      （静态站，含记忆星图实时演示）
后台       https://bot.mziran.cn      （Caddy → qqbot:8080）
个人主页   https://mziran.cn
服务器     Ubuntu 26.04 / 2C 3.6G 内存 / 69G 盘
代码目录   /opt/qqbot-src
```

容器：

| 容器 | 作用 |
|---|---|
| `caddy` | 反向代理，对外 80/443、按域名分流 |
| `qqbot` | Spring Boot 后端 + 打包进 jar 的管理后台 |
| `imageguard` | 本地图片预筛（NSFW / CLIP / OCR）+ 记忆向量 `/embed` |
| `napcat` / `napcat-<id>` | 走 NapCat 的账号，每个 QQ 号一个实例 |
| `snowluma-1` | 走 SnowLuma 协议端的账号（截图扫码） |
| `searxng` | 表情包搜索（meme） |

> 两个协议端**同级、按账号二选一**：新建账号时选 NapCat 或 SnowLuma，之后可以在后台「切换接入」；没有默认主协议端。
> 切换只重建协议容器，聊天记录和记忆不动。

## 功能

- **聊天**：DeepSeek 驱动，人设可编辑；像微信一样拆条发送、带打字延迟、有心情状态机；
  提示词按场景动态拼装（人设切片 + 规则注入），比一坨固定 prompt 更省 token 也更稳
- **记忆**：事实卡（职业/偏好/关系/事件/承诺）+ 每日摘要 + 情感记忆（负面情绪两天后关心）；
  记忆带强度，会像人一样慢慢忘（普通闲聊 4~5 天），被重新提起会回满，生日这类钉住不再忘；
  召回是**关键词 + 语义向量融合**，不是简单的关键词匹配
- **记忆自进化**（2026-11 新增）：常驻画像 + 四路召回（相关 / 纪念日 / 跟进 / 忽然想起）、
  每日 00:20 反思（洞察 / 相处经验 / 成长候选，必须带证据）、记忆巩固（矛盾 / 重复 / facts 校准）、
  成长档案（人工采纳后才进 prompt）、表达方式库、人物档案自动回填、观测台时间线；
  星图新增证据边与矛盾边。后台页面：**记忆进化**
- **记忆星图**：后台一张可旋转的三旋臂「记忆银河」，所有聊过天的人的记忆按强度由内向外排布，
  悬停只亮一条链路，可筛选到某一个人；官网也有一张实时取数的公开演示
- **看图**：本地 CLIP/NSFW 预筛（敏感图不上传云端）→ 视觉模型描述 → 参与回复
- **表情包**：用户发的表情自动入库（保留 GIF）、模型打情绪/场景标签、聊天中按情绪发送
- **语音**：MiMo TTS，音色克隆（上传样本即学）、语气指令、后台可调发送概率与每日上限
- **主动消息**：早安 / 晚安 / 沉默 6 小时 / 跟进承诺 / 追问 / 停手 / 复聊抱怨；
  另有一套「主动回忆」，会在合适的时候提起你以前说过的重要事情
- **知识库**：上传文档 → 清洗切片 → 自动分类 → 夜间入库；聊天时关键词粗排 + 向量重排注入；
  内置 45 个场景的回复指引库与 4600+ 条台词语料（风格轮换）
- **插件商店**：插件是包（`data` / `prompt` / `hosted` / `local` 四类），装完即用；
  意图路由在合适时机触发、短句直接执行不调模型，做完的事写进记忆；
  v3 支持作者声明 `config`（后台自动表单）、`storage.tables`（每插件独立 SQLite + 自动建表）、
  `schedules`（定时任务 + 生成后按映射存档）；v4 增加 `imports`（上传聊天记录、提取人设/世界观/重要信息），
  导入插件只写 manifest + prompt；周报插件即用 v3 能力，DeepSeek 导入插件用 v4；
  后台可浏览商店、预览安装、按账号启停、升级回滚；商店服务端独立部署，运行期不回连
- **多账号**：每个机器人号独立协议端容器（NapCat 或 SnowLuma）、独立数据库，后台可扫码登录/下线
- **话题屏蔽**：命中不走模型，支持拒绝/转移/静默
- **后台**：账号、聊天记录（按用户/时间/关键词筛选）、记忆、记忆星图、记忆进化、人设、表情、语音、知识库、推送、日志、关于

## 记忆自进化（2026-11-17）

记忆从「存下来」改成「会整理、会反思、会长」：

| 层 | 内容 | 注入预算 |
| --- | --- | --- |
| L0 常驻画像 | 称呼、关系阶段、2 条特征、最近近况、心情 | ≤160 字，缓存 12h |
| L1 情节 | 每日 episode / 日记 | 按需 |
| L2 语义 | facts + memories + 反思洞察 / 相处经验 | 相关 top-k，≤600 字 |
| L3 程序 | 表达方式（她以前被接住的说法） | ≤2 条 / ≤100 字 |

三个循环：

1. **每条消息**：`RecallPlanner` 四路召回（相关 / 纪念日 / 跟进 / 忽然想起），附加段总长 ≤300 字；
2. **每天 00:20**：`MemoryReflector` 读当天对话 + 摘要 + 新记忆 + 复盘问题，产出洞察 / 经验 / 成长候选 / 矛盾；每条必须引用已有记忆 id 作为证据；`MemoryConsolidator` 随后合并重复、处理矛盾、校准 facts；
3. **每周日 02:10**：`ExpressionMiner` 从「她说过、对方接住了」的句子里挖表达方式，进待审。

成长档案与表达方式**默认 pending，人工采纳后才生效**；人物档案（称呼 / 阶段 / 特征 / 雷区 / 重要日期）由反思 + 确定性回填写入，也可后台手改；「观测台」把洞察 / 经验 / 成长 / 未完成跟进摊在一条时间线上。

入口：后台左侧 **记忆 → 记忆星图 → 记忆进化**，或直接访问 `/#/memory/evolve`。

插件开发手册最新版见 [docs/plugin-dev-manual-v4.md](docs/plugin-dev-manual-v4.md)；插件框架 v3 说明见 [docs/plugin-framework-v3.md](docs/plugin-framework-v3.md)；
导入能力与按 QQ 人设见 [docs/plugin-imports.md](docs/plugin-imports.md)。

## 架构

```
                    ┌──────────────── qqbot 进程 ────────────────┐
Caddy :80 ────────> │ HTTP API（X-Bot-Id 切库）                   │
                    │ OneBotRegistry                              │
                    │   ├─ client A ──ws──> napcat-a (3001)       │
                    │   ├─ client B ──ws──> napcat-b (3002)       │
                    │   └─ client C ──ws──> snowluma-1 (3003)     │
                    └─────────────────────────────────────────────┘

data/
├── global.db          # 登录会话、扫码 token、账号列表
├── shared.db          # 知识库 / 表情包 / 话题屏蔽 / 后台密码（全账号共用）
└── bots/
    ├── 1.db           # 账号 1 的全部数据（消息/事实/人设/心情/主动消息）
    └── 4.db           # 账号 4
```

详见 [docs/multi-account-design.md](docs/multi-account-design.md)。

## 部署（Linux，生产）

```bash
# 1) 拉代码
git clone git@gitee.com:menran/ai_companion.git /opt/qqbot-src
cd /opt/qqbot-src

# 2) 配置
cp deploy/linux/.env.example deploy/linux/.env
vi deploy/linux/.env          # DeepSeek Key、MiMo Key、ADMIN_PASSWORD、PUBLIC_BASE_URL、QQBOT_WHITELIST

# 3) 起服务
cd deploy/linux
sudo docker compose up -d --build
```

自动部署：单元文件仍保留在 `deploy/linux/systemd/`，但线上 `qqbot-autodeploy.timer` 目前为 **inactive**
（2026-11-06 复核），部署以手动流程为准：`bash deploy/linux/build-jar.sh` → scp jar →
`docker compose up -d --build --force-recreate --no-deps qqbot`。需要恢复自动部署时：
`sudo systemctl enable --now qqbot-autodeploy.timer`。

扫码登录机器人：后台 →「机器人账号」→ 新建/选择账号 → 扫码。

## 本地开发（Windows / macOS）

本地只需要构建工具，**不需要跑服务**（功能调试都在云端）。

```bat
:: Windows：JDK 21 + Maven + Node 20
mvn -DskipTests package                 :: 只编译后端
cd web && npm ci && npm run build       :: 只构建前端
```

前端产物若要进 jar：`scripts\build-all.bat`（前端构建 → 复制到 `src/main/resources/static` → 打包）。

## 配置项（`.env`）

| 键 | 说明 |
|---|---|
| `DEEPSEEK_API_KEY` | DeepSeek Key（聊天 + 视觉） |
| `DEEPSEEK_MODEL` | 默认 `deepseek-chat` |
| `NAPCAT_ACCESS_TOKEN` | OneBot WS token |
| `ADMIN_PASSWORD` | 后台初始授权码（后台可改，改后存 `shared.db`） |
| `PUBLIC_BASE_URL` | 外网地址，扫码登录用，如 `http://110.42.203.207` |
| `QQBOT_WHITELIST` | 允许聊天的 QQ，逗号分隔（按账号隔离时以后台为准） |
| `MIMO_API_KEY` / `MIMO_TTS_MODEL` | 语音合成 |
| `IMAGE_GUARD_URL` | 图片预筛地址，容器内 `http://guard:8081` |
| `REPLY_MAX_CHARS` / `REPLY_SPLIT_DELAY_MS` / `REPLY_TYPING_MS` | 拆条与打字延迟 |
| `GUARD_TIMEOUT_MS` | 预筛超时，默认 20000 |

完整示例见 [.env.example](.env.example) 与 `deploy/linux/.env.example`。

## 仓库结构

```
src/main/java/com/qqbot/   # 后端：bot / chat / memory / proactive / knowledge / voice / emoji / api
web/                       # Vue3 管理后台
guard/                     # 图片预筛（FastAPI + ONNX）
deploy/linux/              # Docker Compose、Caddyfile、systemd、自动部署脚本
scripts/                   # Windows 构建与数据库脚本
docs/                      # STATUS / api-contract / runbook / 多账号设计
```

## 首次部署

没有配置 `ADMIN_PASSWORD` 时，后台会自动跳到 `/#/setup`：

1. 设置管理员密码（至少 8 位）；
2. 填 DeepSeek API Key、Base URL、模型（也可以稍后再填）；
3. 如果部署方在 `.env` 里设置了 `SETUP_TOKEN`，页面还会要求输入同一个令牌。

初始化完成后这个入口自动关闭；密码和模型 Key 写入 `shared.db`，不需要重启。之后再改密码走后台「设置」，改 DeepSeek 可以直接改 `shared.db` 的 `llm.apiKey`（或重新配置 `.env`）。

## 文档

- [docs/STATUS.md](docs/STATUS.md) — 能力总览、接口一览、定时任务、已知限制
- [docs/plugin-dev-manual-v2.3.md](docs/plugin-dev-manual-v2.3.md) — 插件开发手册（另附 DOCX/PDF）
- [docs/plugin-store-v2.3.md](docs/plugin-store-v2.3.md) — 插件商店与运行时设计
- [docs/api-contract.md](docs/api-contract.md) — 接口契约
- [docs/runbook.md](docs/runbook.md) — 运维手册（部署、备份、排障、改密码）
- [docs/multi-account-design.md](docs/multi-account-design.md) — 多账号设计
- [docs/deploy-guide.md](docs/deploy-guide.md) — 部署与使用指南
- [docs/prompt-changelog.md](docs/prompt-changelog.md) — 提示词变更记录
- [AGENTS.md](AGENTS.md) — 多会话协作约定（改代码前务必读）
- [CHANGELOG.md](CHANGELOG.md) — 每次改动必须追加一条（含设备信息）

## 相关关键词

QQ 机器人 · QQ 陪聊 · QQ AI · DeepSeek API · DeepSeek 接入 QQ · NapCat · SnowLuma · OneBot v11 · OneBot 协议 ·
AI 伴侣 · AI 女友 · 长期记忆 · 人设 / Persona · RAG 知识库 · 语音克隆 · TTS 语音条 · 表情包 ·
主动消息 · 多机器人账号 · Spring Boot · Vue 3 · SQLite · Docker

## 技术栈

Java 21 / Spring Boot 3 · SQLite（WAL） · Vue 3 + Element Plus + Vite · NapCat / SnowLuma（OneBot v11）· DeepSeek · MiMo TTS · ONNX Runtime（DirectML / CPU）· Docker Compose + Caddy
