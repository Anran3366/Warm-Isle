# AGENTS.md — 本仓库协作约定

本文件供后续 AI 助手 / 开发者遵循，优先级高于临时口述习惯。

## 环境事实

- **`E:\qqbot` 是运行时唯一工作副本，归「后端会话」专用**（项目固定放 E 盘，不改回 `D:\qqbot`）
- 远程：`origin` = `git@gitee.com:menran/ai_companion.git`（SSH，密钥 `~/.ssh/id_ed25519_gitee`）
- Git：`%LOCALAPPDATA%\Programs\MinGit\cmd\git.exe`，已加入用户 PATH
- 提交身份：`MenRan <444119999@qq.com>`（已写入全局 git config）
- 主分支 `main` 必须随时可构建、可启动；功能开发用 `feat/*` 分支
- 依赖工具目录：`E:\tools`（NapCat、ffmpeg、Python、模型）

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
