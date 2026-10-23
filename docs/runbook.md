# 运维手册（本机 Windows）

> 适用环境：Windows 11，项目在 `E:\qqbot`，工具在 `E:\tools`。
> 所有命令在**管理员** PowerShell 或 CMD 中执行。

## 1. 组件与位置

| 组件 | 位置 | 启动方式 |
|---|---|---|
| 机器人后端 | `E:\qqbot\target\qqbot.jar` | **Windows 服务** `qqbot`（开机自启、崩溃自动重启） |
| QQ + NapCat | `E:\tools\napcat` | 计划任务「NapCat 登录自启」（登录时启动，需扫码） |
| 日志 | `E:\qqbot\logs\service-out.log` | NSSM 自动轮转，单文件 10 MB |
| 配置 | `E:\qqbot\.env` | 不入库；改完需重启服务 |
| NapCat 配置 | `E:\tools\napcat\napcat\config\onebot11_<QQ>.json` | 改完需重启 NapCat |
'| 图片预筛 | `E:\qqbot\guard` + `E:\tools\python311` | **Windows 服务** `imageguard`（127.0.0.1:8081，开机自启） |
| WebUI | http://127.0.0.1:6099/webui?token=13a5d049bd3f | 浏览器 |'

## 2. 日常操作

```bat
:: 查看机器人状态
sc query qqbot
curl http://127.0.0.1:8080/api/status

:: 重启机器人（改完 .env 或换 jar 后）
E:\tools\nssm-2.24\win64\nssm.exe restart qqbot

:: 停止 / 启动
E:\tools\nssm-2.24\win64\nssm.exe stop qqbot
E:\tools\nssm-2.24\win64\nssm.exe start qqbot

:: 看实时日志（PowerShell，注意用 UTF8 读）
Get-Content E:\qqbot\logs\service-out.log -Encoding UTF8 -Wait -Tail 20

':: 图片预筛服务
sc query imageguard
curl http://127.0.0.1:8081/health
E:\tools\nssm-2.24\win64\nssm.exe restart imageguard

:: 手动启动 NapCat（服务方式启动不了时）'
E:\qqbot\scripts\start-napcat.bat
```

## 3. 开机 / 重启后的预期流程

1. Windows 登录后，计划任务自动拉起 QQ + NapCat，**控制台会显示二维码**
2. 用手机 QQ 扫码登录小号（约 10 秒）
3. NapCat 打印 `WebSocket服务: 127.0.0.1:3001, : 已启动`
4. 机器人服务每 5 秒重试一次，连上后日志出现 `已连接 NapCat`

> ⚠️ 目前**重启后仍需扫一次码**：QQ 的快速登录要求「手Q验证」，纯无人值守需要保存 QQ 密码（见第 5 节，有安全代价）。

## 4. 故障排查

| 现象 | 检查 |
|---|---|
| `/api/status` 里 `connected:false` | `netstat -ano \| findstr :3001` 是否有监听；NapCat 是否已扫码登录 |
| 发消息机器人不回 | 看日志有无 `跳过回复：未配置 DeepSeek API Key`；确认发送者 QQ 在 `QQBOT_WHITELIST` 中 |
| 服务起不来 | `sc query qqbot`；看 `logs\service-err.log`；确认 java 路径 `E:\tools\jdk-21.0.12.1+1\bin\java.exe` 存在 |
| 日志中文乱码 | 用 `-Encoding UTF8` 读取，文件本身是 UTF-8 |
| NapCat 注入失败 | 先结束所有 `QQ.exe`；确认以管理员运行；QQ 版本需与 NapCat 支持范围匹配（当前 9.9.33 / NapCat 4.18.41） |

## 5. 全自动登录（可选，有风险）

NapCat 支持用环境变量保存密码做快速登录：

```
NAPCAT_QUICK_PASSWORD=<QQ密码>
```

- 优点：断电重启后无需人工扫码
- 风险：QQ 密码以明文/可逆形式存在本机环境变量，且有触发风控的可能
- 建议：仅在自己完全可控的机器上使用；上线前先小号试运行

## 6. 变更记录

- 2026-10-22：注册 `qqbot` 服务（NSSM 2.24）、创建登录计划任务、配置日志轮转

## 7. 数据备份与恢复

| 项 | 值 |
|---|---|
| 备份脚本 | `scripts\backup-db.bat` → `scripts\backup_db.py` |
| 备份目录 | `E:\backup\qqbot\`（`qqbot-YYYYmmdd-HHMMSS.db`） |
| 计划任务 | 「QQBot 数据库备份」，每天 **03:00** |
| 保留策略 | 14 天（更早的自动删除） |
| 备份方式 | SQLite 在线热备份（`Connection.backup`），**不用停服务** |
| 校验 | 每次备份后跑 `PRAGMA integrity_check`，不通过则删除该份 |

手动备份：

```bat
E:\qqbot\scripts\backup-db.bat
:: 连 .env 一起备份（含密钥，注意保管）
E:\tools\python311\python.exe E:\qqbot\scripts\backup_db.py --with-env
```

恢复（会先停服务，并保留当前库为 `qqbot.db.before-restore`）：

```bat
E:\qqbot\scripts\restore-db.bat "E:\backup\qqbot\qqbot-20261022-213703.db"
```

> 备份只写本地磁盘，不做异地。要防灾可再同步到网盘/另一块盘。
## 8. 管理后台登录

- 密码配置在 `E:\qqbot\.env` 的 `ADMIN_PASSWORD`，改完重启服务生效
- 登录：`POST /api/auth/login  {"password":"..."}` → 返回 `{"ok":true}` 并种 HttpOnly cookie（7 天）
- 除 `login`、`/api/ping` 外，所有 `/api/**` 都需要登录，未登录返回 401
- 忘记密码：直接改 `.env` 里的 `ADMIN_PASSWORD` 再 `nssm restart qqbot`
- 用 curl 自测：
  ```bat
  curl -c cookies.txt -X POST http://127.0.0.1:8080/api/auth/login -H "Content-Type: application/json" --data-binary "@login.json"
  curl -b cookies.txt http://127.0.0.1:8080/api/status
  ```
## 9. 关于 .env 的编码

`.env` 由 `QqBotApplication` 的 `@PropertySource(encoding="UTF-8")` 读取，**支持中文**。
早期版本用 Spring 默认的 ISO-8859-1 读取，写中文会变成乱码（例如「小满」变成「å°æ»¡」）；
如果再次出现，用后台「人设」页改名即可，或直接改 `.env` 让 `BOT_NAME` 生效。
## 10. 预算熔断

- 预算值在后台「设置」页的 `dailyBudget`（单位：元，0 表示不限制）
- 每次调用模型前会检查「今日已花 ≥ 预算」，超了就**直接不调**，回一句兜底话术
- 今日花费来自 `usage` 表，每次调用后累加
- 日志关键字：`今日预算已用尽`

## 11. 备份异地

`scripts\backup-db.bat` 会检测 `F:\` 是否存在，存在就把备份复制到 `F:\backup\qqbot\`：

```bat
E:\qqbot\scripts\backup-db.bat
:: 手动指定异地目录
E:\tools\python311\python.exe E:\qqbot\scripts\backup_db.py --mirror G:\backup\qqbot
```
---

## 多机器人账号（2026-10 起）

### 数据位置

```
deploy/linux/data/qqbot/
├── global.db     # 登录会话、账号列表
├── shared.db     # 知识库/表情包/话题屏蔽（公用）
└── bots/<id>.db  # 每个账号的业务数据
```

### 添加账号

后台 →「机器人账号」→「添加账号」→ 自动创建 `napcat-<id>` 容器（端口 `3000+id` / `6100+id`）→ 扫码 → 20~40 秒后自动上线。

- 登录成功后系统会自动补 `onebot11_<QQ>.json` 的 WebSocket 配置并重启一次；
- 该过程不要关闭页面。

### 下线 / 删除

| 操作 | 结果 |
|---|---|
| 下线 | 停止容器，暂停看门狗（不会自动拉起）；数据保留 |
| 删除 | 停连接 + 删容器 + 删 `bots/<id>.db`；默认账号不可删 |

### 排障

| 现象 | 检查 |
|---|---|
| 页面一直刷二维码 | 看 `docker logs napcat-<id>` 是否登录失败；确认扫码的是当前二维码 |
| 账号显示离线 | `docker logs qqbot \| grep napcat-<id>`，确认 WS 端口 3001 是否监听 |
| 内存不足 | 关于页看内存条；删除不用的账号；夜间解析低于 500MB 会自动暂停 |

### 备份

```bash
cd /opt/qqbot-src/deploy/linux/data/qqbot
tar czf /tmp/qqbot-backup-$(date +%F).tar.gz global.db shared.db bots/
```

建议每天备份 `global.db + shared.db + bots/` 三者，缺一不可。
