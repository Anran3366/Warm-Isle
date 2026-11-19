# 会话交接（HANDOFF）

> **新会话请先读这份文件**，再读 `docs/STATUS.md`（能力清单）和 `AGENTS.md`（环境与规则）。
> 每次有阶段性进展或换会话前，更新本文件的「当前进度」一节。
> 最后更新：2026-11-17 13:20

---

## 1. 一句话

一个可自托管的 QQ 私人陪聊机器人（人设 / 长期记忆 / 表情包 / 语音条 / 主动消息），
现已支持**多个机器人账号同时在线**；线上域名为 mziran.cn（个人主页）、web.mziran.cn（官网）、bot.mziran.cn（后台），备案号宁ICP备2026004264号-1。

## 2. 5 分钟上手

```bash
# 代码
git clone git@gitee.com:menran/ai_companion.git
cd ai_companion

# 构建（需 JDK 21 + Maven + Node 20+）
mvn -q -DskipTests package        # 产物 target/qqbot.jar（内含前端）

# 环境说明与部署命令见 docs/runbook.md；生产在云端，本地不跑服务
```

必读顺序：

1. 本文件（你在哪、做到哪）
2. `docs/STATUS.md`（现在能干什么、数据布局、定时任务、已知限制）
3. `AGENTS.md`（环境事实、提交规则、多会话约定）
4. `CHANGELOG.md` 顶部（最近改了什么）
5. `docs/multi-account-design.md`（多账号架构）
6. `docs/api-contract.md`（接口）

## 3. 当前进度

### 已完成并上线

| 模块 | 说明 | 关键提交 |
|---|---|---|
| 多账号 | 每账号独立 NapCat + 独立 SQLite；添加/扫码/切换/下线/删除 | `30538c8` `ac60f38` |
| 账号隔离 | `X-Bot-Id` 头切库；人设/记忆/主动消息按账号隔离 | `2b6c220` |
| 公用数据 | `shared.db`：知识库/表情包/话题屏蔽/语音配置 | `1fab5f4` |
| 知识库解析 | 生成人设 / 台词风格 / 仅入库；仅 00:05–06:05 跑；内存保护 | `013003c` |
| 扫码登录 | 手机授权码 → PC 自动登录 | `0955f28` |
| 日志 | 落盘 + 30 天归档 | `a70300d` |
| 关于页 | 内存/JVM/实例，5 秒刷新 | `6bb5135` |
| 定时任务 | 已改为按账号遍历 | `e24f27d` |
| 在线检测 | 端到端探测 + 连接自愈 | `e4883f0` `a1d84ef` |
| 开源发布 | Gitee <https://gitee.com/menran/warm_isle> · GitHub 镜像 <https://github.com/Anran3366/Warm-Isle>（AGPL-3.0，单提交快照；2026-10-28 同步记忆 v2 与聊天修复） | `43b8224` |
| NapCat 稳定性 | 探活失败强断重连、心跳静默判活、离线消息补发、看门狗退避、镜像可钉版本 | 见 CHANGELOG 2026-10-26 10:15 |
| 记忆自进化 v3 | L0 画像 / 四路召回 / 00:20 反思 / 巩固 / 成长 / 表达 / 人物档案 / 观测台 / 星图证据 | `0d28882` `da77dcb` |
| 插件框架 v3 | config / storage.tables / schedules / 每插件独立 SQLite / 后台自动表单与历史 / 周报插件 | 本次 |
| 插件 imports v4 | imports / 上传解析 / 人设+事实提取 / 按 QQ 绑定 / DeepSeek 导入插件 | 本次 |
| 插件手册 v4 | schema 4 / api 3 / config / storage / schedules / imports / 按 QQ 人设 | 本次 |
| 导入异步队列 | 分块落盘 / 进度 / 重启续跑 / 重试 | 本次 |
| 商店源码 | `store-app/` 入库 | 本次 |
| 体验修复 | 保留用户自定义人设小节；指令绕开连发合并；门控后移；入口 no-cache；记忆页选人不再手输 QQ | `e39667f` `983d850` `843e746` |
| 接入方式可选 | ProtocolBackend 抽象 + NapCat/SnowLuma 两套实现，后台选协议端建号 | 见 CHANGELOG 2026-10-26 13:52 |
| 记忆 v2 P1 | memories/episodes 表、facts 迁移、检索注入（top 8~12 / ≤1200 字）、`/api/memories` | `928971f` |
| 记忆 v2 P2 | 00:05 夜间整理：episode、可行动性打分、follow_up 规划、过期/衰减 | `f772464` |
| 记忆 v2 P3 | 主动回忆接入主动消息（每天 2 条、关系类 1 条、同事件一次） | `c0f8d5a` |
| 记忆强度 + 星图 | 连续遗忘曲线（普通闲聊 4~5 天）、复习回满、生日钉住与当天祝贺、`/api/memories/graph`、后台「记忆星图」 | 见 CHANGELOG 2026-11-04 17:20 |
| 星图 v2（银河 + 全部用户） | 三旋臂星系、按强度由内向外、悬停高亮链路、默认展示全部聊过天的人并可按人筛选 | `9d9710d` `037a3bc` |
| 星图 v3（不限条数） | 半径只按强度排名、全部记忆铺满盘面；旋臂数随条数 3→7 自适应；后台默认显示已归档（灰点） | `5a378ac` |
| 官网星图实时化 | 新增公开接口 `/api/public/memory-stats`（免登录、60 秒缓存、仅聚合数字，CORS 只开 `/api/public/**`）；官网演示改为可交互 Canvas，数量实时取自后台，已忘记的画成灰点 | `b837515` `01bcb0f` `213fd06` |
| 站点视觉 | 官网与个人主页功能图标由 emoji 换为整套内联 SVG 线性图标（24×24 描边、跟随暖色主题） | `367cbfb` |
| 相关文章板块 | `web.mziran.cn/blog/`：论坛式列表 + MD 阅读页 + 密码上传（front-matter 解析）+ 阅读量（同 IP 同日去重）+ SEO（sitemap/RSS/JSON-LD）；服务 `warm-isle-blog`（Node/Express，127.0.0.1:3300，systemd 加固），掘金连载 12 篇已导入；注意 Caddy 单文件挂载，改 Caddyfile 后需 `docker restart caddy` | `277c1e3` `6ab9b63` |

### 进行中 / 待办

| 项 | 状态 | 入口 |
|---|---|---|
| SaaS 化（多客户托管） | `feat/saas` 已完成部分后端，未合并；前端/联调未做 | `docs/UNFINISHED.md` |
| 域名 + HTTPS | 等备案 | 备案通过后改 Caddy 配置一行 |
| 每日备份 cron | 未做 | `docs/runbook.md` 有备份命令 |
| 语音 4 小时冷却可配 | 未做 | 硬编码在 `ChatVoiceReplier` |
| 第 3 个账号内存压力 | 观察中 | 关于页内存条 |
| 记忆 v2 P4（知识库「设定」用途） | 未做，设计见 `docs/memory-design.md` §7 | `KnowledgeController` |
| facts 双写一周后停写 | 未做，观察中 | `MemoryExtractor` |
| ~~主动消息免打扰时段~~ | ✅ 已于 2026-10-28 由所有者改为 `push.quiet = 00:30–07:00`（后台「主动消息」页可见），不再全天静默；00:30–07:00 内的主动回忆会顺延到 07:00 后的第一次 tick | 主动消息页 |
| 可行动性阈值 | 2026-10-28 已从 0.7 下调到 **0.65**（所有者选择「宁可多问一句」）；继续观察误报率，必要时再调权重 | `NightlyMemoryService` |
| GitHub 开源镜像 | ✅ 已通过 Gitee 镜像同步 | 每次 Gitee 更新后点一次镜像同步 |
| Gitee 分支保护 | 待手动设置 | 管理 → 保护分支设置（分支名填 `main`） |
| 开源仓后续同步 | ✅ **2026-11-06 已同步**：Gitee `warm_isle` 快照 `b573411`（单提交，313 个文件），含文档补全与脱敏加固（登录二维码 `qr.png`/`sl-qr*.png`、主机名、发布脚本自身已排除）；GitHub 镜像由 Gitee Push 镜像同步。上次快照 `ece442a`（2026-11-05） | `bash scripts/sanitize-oss.sh ~/warm_isle-snapshot` |
| NapCat 版本钉死到 digest | **待运维执行**（需服务器上跑 `docker inspect` 取值后写进 `.env` 的 `NAPCAT_IMAGE`） | `docs/runbook.md` §12 |
| 掉线根因确认 | 待取服务器日志（`dmesg` OOM / `docker logs napcat`） | `docs/runbook.md` §12 |

### 3.3 记忆语义召回（2026-11-04）

- **embedding**：`imageguard` 增加 `POST /embed`，模型 `bge-small-zh-v1.5`（92MB ONNX，512 维，CLS + L2），放在
  `deploy/linux/data/guard/models/bge-zh/`（不入库）；CPU 推理，短句约 10~20ms
- **Java 侧**：`EmbeddingClient`（强制 HTTP/1.1，uvicorn 对 h2c 支持不完整）→ `MemoryVectorService`
  （启动后 + 每 10 分钟对账式补向量，内容或重要度变了才重建）→ `memory_vectors` 表（BLOB）
- **召回**：`MemoryRecall` 把关键词相关度与余弦融合，`cos < 0.45` 当噪声；
  向量服务挂掉自动退回纯关键词
- **实测**：136 条记忆全部建好向量；「累死了」能召回情绪/作息，「我没钱了」能召回余额那条
- **注意**：语义召回会更容易带出旧的负面事件（侠缘那类），需要配合「不主动翻旧账」的规则或类型过滤
- **记忆块收敛（2026-11-04）**：只注入真命中（去掉「补足 8 条」）、同值/近义去重、旧负面事件（emotion≤-0.35 且 >5 天）降权 0.8、
  完全没命中时不注入记忆块；提示词补「不主动翻旧账」。实测「累死了」由 12 条 400 字降到 4 条 145 字，「嗯」直接不注入
- **回复指引库（2026-11-04）**：`docs` 里 45 个场景各一个文档（生病/胃疼/生理期/失眠/加班/熬夜/压力/被骂/面试/考试/家庭矛盾/失恋/低落/焦虑/想家/孤独/减肥/天气/生日/住院/
  没吃饭/想吃/减肥又想吃/撒娇/斗嘴/被夸/无聊/被放鸽子/迟到/欲言又止/表白被拒/暧昧/朋友矛盾/被催婚/通勤/想辞职/同事矛盾/缺钱/头痛牙疼/久坐腰疼/宠物/节日/游戏连败/追剧追星/搬家找房），
  每条含「怎么接 + 别怎么接」；入库为 `parse_type=raw`，检索只取 raw 文档，关键词粗排后**用向量重排**（余弦 <0.40 丢弃），修正「宠物死了→被催婚」这类字面误命中
- **语料现状（2026-11-04）**：`muice-style.txt` 620 条 + `lccc-style.txt` 4000 条，共 4620 条 style、0 条 content
  （台词语料只做风格轮换，不参与知识检索）；LCCC 来自 `AI-ModelScope/Slim-LCCC-zh`，取 10K 会话里的 gpt 侧短句

### 3.2 聊天体验修复（2026-10-28 下午）

一次连续的线上排查，根因都与「它看到的世界和真实世界不一致」有关：

| 问题 | 根因 | 修复 |
|---|---|---|
| 后台聊天记录不实时刷新 | 表情包快速通道只发图不落库，SSE 自然没东西可推 | `MemeService.tryHandle` 落库用户消息 + 表情标记，`03a2ce7` |
| 机器人说「你发的什么呀，我这边没瞧见」 | 它自己刚发的图不在历史里；媒体记录还被当成对话喂回 | 落库 + `isMediaMarker` 识别「（我发了一张表情包：…）」，`2743be6` |
| 用户收到「（我发了一张表情包：哼，不理你）」这种字面文字 | 模型照抄历史里的括号格式 | 媒体记录不再进历史；`ReplyMarkers` 把伪标记还原成正文 |
| 同一句语音完又文字重发 | 复读守卫被「（语音）」前缀稀释了相似度 | 先剥媒体标记再比对，`65d5cc5` |
| 一直说「我发不出来语音」 | 语音只按关键词+概率决定，模型无从得知 | 新增 `[[语音]]` 标记 + 概率（点名 0.9 / 标记 0.7 / 日常 0.2），`6e09846` |
| 发完表情包还科普「奶龙是什么」 | 命中后调用了 `explain()` 并把解释塞进对话 | 改成「找到啦，给你！」等人话，`01e0add` |
| 主动消息日志每分钟刷「进入退避」 | 退避中的账号每 tick 重进一次，`next_eligible` 被反复推后 | 已在 BACKOFF 时交给到期复联分支，`03a2ce7` |
| 每日语音上限从没生效 | `dailyCount` 读 `voice.count` 少拼了 `:<QQ>` | 已修，`6e09846` |

另外：

- 固定规则整体重写：2303→1206 字符（-48%），6 块结构，清掉开头三行的单引号垃圾，删掉已失效的媒体括号提醒；新增「不复述不总结、不换皮重说、被说阴阳先认一句、记忆不念日期不编细节」（`929c808`）。
- 主动回忆阈值 0.7 → **0.65**（所有者选择「宁可多问一句」），`929c808`。
- 相关测试：`ReplyMarkersTest`、`MediaMarkerTest`、`MemeEntityTest`、`MemeLineTest`、`ChatRepeatGuardTest`、`PromptRulesTest`（含 1600 字符体积上限）。

**仍待观察**：0.65 阈值是否过于频繁；模型是否还会写出括号动作描述（现在会当普通文字发）。

**实例清理（2026-10-28）**：`napcat`、`wsproxy`、`qqbot-official` 已 `docker stop`（数据保留），
`napcat-watchdog.timer` 已 disable——账号 1 走 SnowLuma，NapCat 链路整体空闲，
看门狗每 5 分钟还会给闲置的 napcat 发二维码告警邮件。可用内存从 ~1.1G 回到 ~1.6G。
恢复方法见 `docs/STATUS.md` §六。

### 3.1 记忆 v2 交接（2026-10-28）

> 设计稿见 `docs/memory-design.md`（末尾 §11 是实现状态清单）。P1–P3 已上线，服务器 HEAD 已对齐。

**已完成**

| 阶段 | 内容 | 提交 |
|---|---|---|
| P1 | `memories`/`episodes` 表；facts 幂等迁移 + 聊天抽取双写；`MemoryRecall` 检索（关键词+二元组，0.5/0.3/0.2 加权，top 8~12、≤1200 字、置信度<0.6 不注入）；PromptBuilder 注入【关于对方】【你们之间】【最近发生】；`/api/memories*` 接口；隐私删除覆盖新表 | `928971f` |
| P2 | 00:05 `NightlyMemoryService`：episode + 可行动性打分（0.4/0.25/0.2/0.15，≥0.65 排主动回忆）、冲突合并、过期归档、90 天衰减、内存<500MB 暂停 | `f772464` |
| P3 | `ProactiveRecallService` 接入每分钟 tick：加班/面试/生病/吵架/冷战/约定六类时间规则；每天 2 条（关系类 1 条）、同事件一次、2 小时静默、当天提过则跳过、「别问了」全跳过、禁词走兜底 | `c0f8d5a` |
| 测试 | 25 个单测（检索打分/分组/上限/迁移幂等/主动回忆门槛与状态流转） | `2d502fe` |
| 部署 | 备份 `data/qqbot/backup/bots-20261028-1322` → 迁移 23 用户 58 条 → 试跑夜间整理 14 用户/27 条/14 episode | 见 CHANGELOG 2026-10-28 13:45 |

**线上数据（2026-10-28 14:00 前后）**：`active=80`（profile 39 / event 18 / relation 23）、`archived=3`、`expired=2`、`episodes=14`、同 key 重复 active = 0、待主动回忆 = 0。

**未完成 / 已知问题**

| 项 | 说明 | 入口 |
|---|---|---|
| ~~主动消息免打扰全天静默~~ | ✅ 2026-10-28 已由所有者改为 `push.quiet = 00:30–07:00`；解除后积压的旧跟进立刻补发（14:59 四个用户各 1 条），属于既有 followup 逻辑，不是记忆 v2 | 主动消息页 |
| 阈值已下调到 0.65 | 试跑最高 0.68，按「宁可多问一句」已把阈值降到 0.65，下次夜间整理应能排出 follow_up；观察是否误报 | `NightlyMemoryService` |
| 主动回忆真实链路 | 免打扰已放开、阈值已降到 0.65；还差一次真实高情绪事件（如「加班到十点」）走通「次日收到关心」| §3.1 验收命令 |
| P4 知识库「设定」→ world 记忆 | 未做 | `KnowledgeController` |
| P5 向量检索 | 未做（可选） | — |
| facts 停写 | 仍是双写；按设计「双写一周再切」，最早 11-04 再评估 | `MemoryExtractor` |
| 记忆管理前端页 | 只有 API；后台记忆页仍展示 facts。`PersonaView` 的 prompt 预览已能看「记忆」分段 | `web/src/views/MemoryView.vue` |
| `world` 类型 | 表与检索支持，但没有写入来源（等 P4） | — |

**验收 / 排查命令**（服务器上，先拿一个后台会话 cookie）

```bash
# 检索打分明细 + 实际注入块
curl -s -b "qqbot_session=<token>" -H "X-Bot-Id: 1" \
  "http://127.0.0.1:8080/api/memories/recall?q=加班&qqId=444119999"
# 手动跑一次夜间整理（无视内存保护）
curl -s -X POST -b "qqbot_session=<token>" -H "X-Bot-Id: 1" \
  "http://127.0.0.1:8080/api/memories/nightly"
# 数据核对
sqlite3 deploy/linux/data/qqbot/bots/1.db \
  "select type,status,count(*) from memories group by 1,2;"
sqlite3 deploy/linux/data/qqbot/bots/1.db \
  "select qq_id,type,key from memories where follow_up_state='pending';"
```

**回滚**：代码 `git revert` 或回到 `e372554`；数据恢复用 `backup/bots-20261028-1322`；facts 表未删，可随时重新迁移（`MemoryBootstrap` 幂等）。

> ⚠️ 以上状态以 `git log` 与 `docs/STATUS.md` 为准；若与代码不一致，改文档而不是改记忆。


## 3.5 部署注意（踩过坑，务必遵守）

### 必须用 build-jar.sh，不要只跑 mvn package

```bash
bash deploy/linux/build-jar.sh     # 前端 → static → 后端，一条龙
```

原因：`src/main/resources/static/*` 在 `.gitignore` 里，前端产物是构建时生成的。

只跑 `mvn package` 会打出一个**后端是新的、前端是旧的** jar——2026-10-28 就因此让后台「添加账号」
少了「接入方式（NapCat / SnowLuma）」选项，排查了半天，实际代码一直在 main 上。

### 部署后自检前端是否真的更新

```bash
# 找一个只存在于新版本的字符串，验证线上 chunk 里有它
curl -s http://<host>/assets/<新 chunk 名>.js | grep -c "接入方式"
```

### npm 报权限错误时

```bash
NPM_CONFIG_CACHE=/tmp/npmcache npm ci
NPM_CONFIG_CACHE=/tmp/npmcache npm run build
```

（`~/.npm` 可能被 root 占用，换一个 cache 目录即可）

### 本机（Mac 会话）构建注意

- `~/.m2` 与 `~/.npm` 在当前沙箱/权限下不可写，直接跑 `build-jar.sh` 会失败：
  ```bash
  NPM_CONFIG_CACHE=/tmp/npmcache \
  MVN_EXTRA_ARGS="-Dmaven.repo.local=$PWD/.m2repo" \
  bash deploy/linux/build-jar.sh
  ```
- 前端产物在 `src/main/resources/static/`（不入库），后端只跑 `mvn package` 会打出旧前端。
- 本机到服务器的老公钥（`mac-to-qqbot-server`）已失效，主机密钥也变过；
  临时用密码登录时用 `SSH_ASKPASS` 避免明文进 shell 历史。

### 部署顺序

```
git pull --rebase → bash deploy/linux/build-jar.sh → scp jar → 
docker compose up -d --build --force-recreate qqbot → 
验证 /api/ping + 关键页面 → push
```

不要「先构建、后 rebase」，否则会部署旧树产物。

## 3.6 2026-11-17 补充

- 记忆 v3 迁移通过 `Db.MIGRATIONS` 自动执行，新增四张表与 `friend_profile` 五列；只加不删，失败下次启动重试。
- 反思 00:20、表达挖掘周日 02:10；开关 `memory.evolve.enabled`，关掉即退回旧记忆块。
- 前端入口 `/`、`/index.html`、`/sw.js` 已设 no-cache；发版后如果菜单看不到，先强刷，不要怀疑没部署。
- 后台「记忆进化」页在 `/memory/evolve`，人物用下拉选，不再手输 QQ。

## 4. 环境事实（详见 AGENTS.md）

| 项 | 值 |
|---|---|
| 生产 | `110.42.203.207`（腾讯云 Ubuntu 26.04，2C/3.6G） |
| 后台 | <http://110.42.203.207>（Caddy 80 → qqbot:8080） |
| 代码 | 服务器 `/opt/qqbot-src` |
| 数据 | `deploy/linux/data/qqbot/{global.db,shared.db,bots/}` |
| 部署 | `deploy/linux/docker-compose.yml`；**`qqbot-autodeploy.timer` 实测为 inactive（2026-10-28）**，目前需手动 `build-jar.sh` → scp jar → `docker compose up -d --build --force-recreate --no-deps qqbot` |
| 分支 | `main` 随时可构建、可部署 |
| 登录方式 | 公钥已于 2026-10-28 装回：`ssh -i .ssh/qqbot_server ubuntu@110.42.203.207`（私钥在工作区 `.ssh/`，主机密钥见 `.ssh/known_hosts_dsh`）；`ubuntu` 可免密 sudo。密码登录仍开着，建议轮换（曾出现在聊天记录里） |

## 5. 新会话开场提示（可直接复制）

```
项目在 ~/ai_companion（或你的克隆目录）。先按顺序读：
docs/HANDOFF.md → docs/STATUS.md → AGENTS.md → CHANGELOG.md 顶部 20 行。
然后跑 git status + git log --oneline -10，确认基线与文档一致。
当前阶段：<填写本次要做什么，例如「SaaS 化第一阶段：客户账号与套餐」>。
规则：改完就 commit+push，提交前更新 CHANGELOG.md（带设备信息）。
```

## 6. 交接检查清单（结束一次会话前）

- [ ] 代码已 commit 并 push，`git status` 干净
- [ ] `CHANGELOG.md` 已追加本次变更（含设备信息）
- [ ] 本文件「当前进度」已更新（做完什么、下一步什么）
- [ ] 若改了系统提示词 → `docs/prompt-changelog.md` 已记录
- [ ] 若改了接口 → `docs/api-contract.md` 已同步
- [ ] 服务器已部署且验证（`/api/ping`、账号在线状态）
