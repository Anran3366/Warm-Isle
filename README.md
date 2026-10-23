# QQ 陪聊机器人

一个跑在 Windows 台式机上的私人 QQ 陪聊机器人：会聊天、记得住你、发表情包、偶尔发语音条，并能在合适的时候主动关心你。

> 完整方案见 [PLAN.md](PLAN.md) ｜ 当前进度见 [docs/STATUS.md](docs/STATUS.md) ｜ 运维见 [docs/runbook.md](docs/runbook.md)
> 部署：Windows 见 `scripts/setup.bat`，Linux 全云见 [deploy/linux/README.md](deploy/linux/README.md)

## 技术栈

- **接入**：NapCat（OneBot v11）
- **后端**：Java 21 + Spring Boot 3
- **前端**：Vue 3 + Element Plus（管理后台）
- **存储**：SQLite
- **模型**：DeepSeek API
- **语音**：MiMo TTS API + silk

## 快速开始（Windows）

```bat
:: 1. 克隆（需要 Gitee 账号）
git clone https://gitee.com/menran/ai_companion.git E:\qqbot

:: 2. 双击运行，自动装环境并生成报告
E:\qqbot\scripts\setup.bat

:: 3. 之后
scripts\check-env.bat      :: 复查环境
scripts\build-all.bat     :: 前端构建 + 打包（推荐）
scripts\start.bat          :: 启动
```

> `setup.bat` 会自动请求管理员权限，用 winget 安装 Git / JDK 21 / Maven / Node / ffmpeg，
> 然后克隆代码，并把结果写到桌面 `env-report.txt`。
>
> 若访问 GitHub 受限（winget 下载源），可改用国内镜像手动安装到 `E:\tools`，
> 再运行 `scripts\check-env.bat` 自检。

## 后端（M1）

```bat
:: 1. 准备配置（填入 DeepSeek Key、NapCat token、机器人 QQ 号）
copy .env.example .env

:: 2. 构建
mvn -DskipTests package

:: 3. 启动（默认 8080；NapCat 未启动时每 5 秒自动重连）
java -jar target\qqbot.jar

:: 4. 查看状态
curl http://127.0.0.1:8080/api/status
```

> 本机依赖在 `E:\tools`（JDK 21 / Maven 3.9 / Node 20 / ffmpeg / NSSM），
> `JAVA_HOME`、`MAVEN_HOME` 与用户 `PATH` 已配置。

## 目录

| 目录 | 说明 |
|---|---|
| `src/` | Java 后端与 Bot 核心 |
| `web/` | 管理后台前端（Qoder 负责） |
| `docs/` | API 契约与开发文档 |
| `scripts/` | 构建、启动、服务注册、环境自检 |
| `tools/` | ffmpeg、silk 编码器等本地工具 |
| `data/` | 运行数据（SQLite、日志、表情包），**不入库** |

## 开发约定

- 提交信息：`feat:` / `fix:` / `docs:` / `chore:`
- 里程碑 tag：`m1` … `m6`
- 密钥只写本地 `.env`，**不进仓库**
## 管理后台

```bat
scripts\build-all.bat        :: 前端构建 + 复制到 static + 打包 jar
:: 启动后访问 http://127.0.0.1:8080，密码见 .env 的 ADMIN_PASSWORD
```