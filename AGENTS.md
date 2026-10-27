# AGENTS.md — 本仓库协作约定

本文件供后续 AI 助手 / 开发者遵循，优先级高于临时口述习惯。

## 环境事实

**生产环境在云端（2026-10-23 起）**，本地只做代码修改与构建，不再跑服务。

- **服务器**：`110.42.203.207`（腾讯云 `VM-0-17-ubuntu`，Ubuntu 26.04，3.6G 内存）
  - 登录：`ssh ubuntu@110.42.203.207`（Windows 开发机已配 `~/.ssh/id_ed25519_qqbot`，别名 `qqbot`）
  - 代码：`/opt/qqbot-src`；部署：`deploy/linux/docker-compose.yml`；数据：`deploy/linux/data/qqbot`
  - 容器：`caddy` / `qqbot` / `imageguard` / `napcat` / `napcat-<id>`
  - 自动部署：`qqbot-autodeploy.timer` 每 5 分钟拉 Gitee，有变更就重建 `qqbot`
- **公网后台**：`http://110.42.203.207`（Caddy 80 → qqbot:8080）
- **Windows 开发机**（`E:\qqbot`）：只保留构建工具 `E:\tools\{jdk-21,maven,node}`；原先的 NSSM 服务、NapCat、imageguard、计划任务都已移除
- 远程：`origin` = `git@gitee.com:menran/ai_companion.git`（SSH，密钥 `~/.ssh/id_ed25519_gitee`）
- 提交身份：`MenRan <444119999@qq.com>`（已写入全局 git config）
- 主分支 `main` 必须随时可构建、可部署；功能开发用 `feat/*` 分支


## 多会话并行（重要）

同一个工作目录**只允许一个 Agent 使用**。多个会话同时改 `E:\qqbot` 会互相破坏
（切分支打断对方、`mvn clean` 删 target、`npm install` 改 node_modules）。

- 前端 / 其他任务 → **必须克隆到独立目录**，例如 `E:\qqbot-web`：
  `git clone git@gitee.com:menran/ai_companion.git E:\qqbot-web`
- 文件归属：
  - `web/` → 前端会话
  - `src/`、`pom.xml`、`scripts/`、`guard/`、`docs/runbook.md`、`AGENTS.md`、`PLAN.md` → 后端会话
  - `docs/api-contract.md` → **只读**，改动需双方确认
- 分支：`main` 只由后端会话合并；前端在 `feat/web`、`feat/topic-*` 等分支开发
- 禁止在别人的工作目录里执行 `git checkout/reset/clean`、`npm install`、`mvn clean`
- 提交前先 `git pull --rebase origin <当前分支>`；冲突解决不了就停下来问人，不要强推
- 运行时资源（`target/`、`node_modules/`、`data/`、`logs/`）各目录独享，不共享、不互删

## 提交规则（重要）

1. **改完代码就提交并推送**：每完成一处有意义的改动（功能 / 修复 / 文档 / 脚本），立即
   `git add -A` → `git commit` → `git push`，不要攒批、不要等用户提醒。
2. 提交信息遵循 `PLAN.md` 的约定：`feat:` / `fix:` / `docs:` / `chore:` + 中文简述。
   一次提交只做一件事，信息要能看懂「改了什么、为什么」。
3. 推送前若远端有新提交，先 `git pull --rebase`，保持线性历史；解决冲突后继续推送。
4. **绝不提交**：`.env`、任何密钥/令牌、`data/`、`target/`、`node_modules/`、`dist/`、日志
   （以 `.gitignore` 为准）。提交前用 `git status` 确认没有敏感文件。
5. 推送失败（网络 / 权限）时：保留本地提交，明确告知失败原因，恢复后补推，绝不 force push。
6. 每次提交/推送后回报：commit hash、改动摘要、push 结果。

## 脚本约定

- `scripts/setup-windows.ps1` 用 `$PSScriptRoot` 推导项目根目录，不要写死盘符。
- 该脚本需兼容 Windows PowerShell 5.1，因此 `.ps1` 文件必须保存为 **UTF-8 with BOM**，
  否则中文会乱码并导致语法解析失败。
- `.bat` 脚本开头保留 `chcp 65001`。

## 系统提示词变更（强制）

任何对系统提示词（`PromptBuilder` 的固定规则、时间规则、人设拼装顺序）的修改：

1. 必须在 `CHANGELOG.md` 记录；
2. 必须在 `docs/prompt-changelog.md` 追加一条：改了什么、为什么、影响哪些行为；
3. 提交信息用 `feat(prompt):` / `fix(prompt):` 前缀。

## 更新日志规则（强制）

**任何人（人或 AI）拉取本仓库并修改代码后，提交前必须更新 `CHANGELOG.md`。**

### 要求

1. **只追加，不删改历史**：在文件末尾（或按时间倒序时在最上方）增加一条记录；
2. **必须包含设备信息**：主机名、操作系统版本、操作用户、使用的工具/Agent；
3. 一条记录对应一次有意义的改动；同一批相关提交可合并为一条，但要列出全部 commit hash；
4. 提交信息仍需遵循 `feat:` / `fix:` / `docs:` / `chore:` 约定；
5. 纯格式化、润色注释等无实质影响的改动可以不记。

### 模板

```markdown
## YYYY-MM-DD HH:mm
- 设备：<主机名> · <系统版本> · <用户> · <工具/Agent>
- 变更：<一句话说清改了什么、为什么>
- 影响：<前端 / 后端 / 部署 / 文档 / 配置>
- 提交：<commit hash>
```

### 为什么要这条规则

- 本项目由多个会话（Windows 后端、Mac 前端、云上运维）并行修改，出问题时先看更新日志能立刻定位「谁、在哪台机器、改了什么」；
- 换机器排查时，设备信息能帮助判断问题是否与特定环境有关。

### 示例

```markdown
## 2026-10-23 11:45
- 设备：AnRandeMacBook-Pro.local · macOS 15.1.1 · anran · DSH Agent
- 变更：白名单环境变量改为 QQBOT_WHITELIST，修复带点变量在容器中不生效的问题
- 影响：配置 / 部署
- 提交：8fc8d5b
```

## 会话交接（强制）

模型上下文有限，**每次会话结束前必须更新 `docs/HANDOFF.md` 的「当前进度」**：

1. 已完成什么（指向提交 hash）；
2. 正在做什么、卡在哪；
3. 下一步建议；
4. 若有接口/环境变化，同步 `docs/STATUS.md`。

新会话开场：先读 `docs/HANDOFF.md` → `docs/STATUS.md` → 本文件 → `CHANGELOG.md` 顶部，
再跑 `bash scripts/handoff.sh` 确认基线与文档一致。

## 开源仓（强制）

- 开源仓（主）：**<https://gitee.com/menran/warm_isle>**（公开，AGPL-3.0，单提交快照模型）
- 开源仓（镜像）：**<https://github.com/Anran3366/Warm-Isle>**（已同步，与 Gitee 同一提交 `92c1725`）
  - ⚠️ Mac 与服务器均无法直连 github.com，GitHub 由 **Gitee 仓库镜像（Push）** 同步，不在本地 push
- 主仓私有；开源仓（Gitee/GitHub）**只能由所有者手动推送**；
- 任何会话、脚本、CI 都**不得**自动 push 到开源仓；
- 每次同步必须先跑 `bash scripts/sanitize-oss.sh` 生成脱敏快照、人工检查、**征得所有者同意**；
- 内部文档（`docs/saas-plan.md`、`docs/HANDOFF.md`、`docs/qoder-prompt.md`）与真实密钥/数据一律不得进入开源仓；
- 详细规则见 `docs/open-source-policy.md`；
- 同步脚本：`bash scripts/sanitize-oss.sh /tmp/oss` → 人工检查 → **所有者确认** → 手动 push（每次都是新快照 + 单提交，可 force）。

## 商业代码（SaaS，强制）

- SaaS 相关代码、配置、部署文件与商业文档属于**商业代码**，不得进入开源仓。
- 范围包括但不限于：
  - `saas/` 目录
  - `ProvisionerClient`
  - `src/main/java/com/qqbot/billing/`
  - 多租户登录、客户管理、额度/计费
  - `deploy/linux/provisioner/`
  - `deploy/linux/docker-compose.saas.yml`
  - `docs/saas-*.md`
- 开源快照只从 `main` 生成，并且必须排除以上内容。
- 合并 SaaS 到 `main` 前，必须先把 SaaS 代码隔离到独立目录/模块（如 `saas/`），并在 `scripts/sanitize-oss.sh` 中显式排除。
- 任何会话都不得把 SaaS 代码推送到开源仓；违反视为严重事故。

