# 会话交接（HANDOFF）

> **新会话请先读这份文件**，再读 `docs/STATUS.md`（能力清单）和 `AGENTS.md`（环境与规则）。
> 每次有阶段性进展或换会话前，更新本文件的「当前进度」一节。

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
| 开源发布 | Gitee <https://gitee.com/menran/warm_isle> · GitHub 镜像 <https://github.com/Anran3366/Warm-Isle>（AGPL-3.0，单提交快照；2026-10-27 重新脱敏同步） | `f8283dc` |
| NapCat 稳定性 | 探活失败强断重连、心跳静默判活、离线消息补发、看门狗退避、镜像可钉版本 | 见 CHANGELOG 2026-10-26 10:15 |
| 接入方式可选 | ProtocolBackend 抽象 + NapCat/SnowLuma 两套实现，后台选协议端建号 | 见 CHANGELOG 2026-10-26 13:52 |
| 记忆 v2 P1 | memories/episodes 表、facts 迁移、检索注入（top 8~12 / ≤1200 字）、`/api/memories` | `928971f` |
| 记忆 v2 P2 | 00:05 夜间整理：episode、可行动性打分、follow_up 规划、过期/衰减 | `f772464` |
| 记忆 v2 P3 | 主动回忆接入主动消息（每天 2 条、关系类 1 条、同事件一次） | `c0f8d5a` |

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
| 主动消息免打扰时段 | **配置为 00:30–23:59，等于全天静默**（`push.quiet.*`），记忆主动回忆同样被压制；要验收「次日收到关心」需先在后台把免打扰改回 23:30–08:00 | 主动消息页 |
| 可行动性阈值 0.7 偏严 | 夜间整理实测 14 个用户、27 条记忆，最高 0.68，暂无 follow_up；观察几天，若从不触发再调权重或阈值 | `NightlyMemoryService` |
| GitHub 开源镜像 | ✅ 已通过 Gitee 镜像同步 | 每次 Gitee 更新后点一次镜像同步 |
| Gitee 分支保护 | 待手动设置 | 管理 → 保护分支设置（分支名填 `main`） |
| 开源仓后续同步 | 每次需所有者确认 | `scripts/sanitize-oss.sh` + 手动 push |
| NapCat 版本钉死到 digest | **待运维执行**（需服务器上跑 `docker inspect` 取值后写进 `.env` 的 `NAPCAT_IMAGE`） | `docs/runbook.md` §12 |
| 掉线根因确认 | 待取服务器日志（`dmesg` OOM / `docker logs napcat`） | `docs/runbook.md` §12 |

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

## 4. 环境事实（详见 AGENTS.md）

| 项 | 值 |
|---|---|
| 生产 | `110.42.203.207`（腾讯云 Ubuntu 26.04，2C/3.6G） |
| 后台 | <http://110.42.203.207>（Caddy 80 → qqbot:8080） |
| 代码 | 服务器 `/opt/qqbot-src` |
| 数据 | `deploy/linux/data/qqbot/{global.db,shared.db,bots/}` |
| 部署 | `deploy/linux/docker-compose.yml`；每 5 分钟自动部署 |
| 分支 | `main` 随时可构建、可部署 |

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
