# 项目现状（2026-10-22）

> 这份文件回答三个问题：**现在能干什么、哪些还是半成品、下一步做什么**。
> 详细方案见 `PLAN.md`，运维操作见 `docs/runbook.md`。

## 1. 一句话

一个跑在 Windows 上的私人 QQ 陪聊机器人：能聊天、记得住你、看得懂图、会主动关心你，配一个能用的管理后台。
**主流程已经跑通并在用**，剩下的是锦上添花的部分。

## 2. 运行架构

```
QQ ←→ NapCat(3001) ←→ 机器人服务 qqbot(8080) ←→ SQLite(data/qqbot.db)
                              │
                              ├─ DeepSeek API（聊天 / 抽记忆）
                              ├─ MiMo TTS API（语音）
                              └─ imageguard(8081) ← 本地 GPU 图片预筛（NSFW/CLIP/OCR）
浏览器 ── http://<局域网IP>:8080 ──→ 管理后台（Vue 3 打包在 jar 里）
```

| 组件 | 端口 | 启动方式 | 状态 |
|---|---|---|---|
| `qqbot`（Spring Boot） | 8080 | Windows 服务，开机自启 | ✅ |
| `imageguard`（Python + ONNX DirectML） | 8081 | Windows 服务，开机自启 | ✅ |
| NapCat + QQ | 3001 / 6099 | 计划任务，登录后扫码 | ✅ |
| 前端 | 打包进 jar | `mvn package` 时构建 `web/` | ✅ |

## 3. 功能清单

### 3.1 已上线（能用的）

| 模块 | 能力 | 备注 |
|---|---|---|
| 聊天 | 私聊回复、人设、语气 | DeepSeek，10 轮上下文 |
| 记忆 | 对话落库、事实卡、每日摘要、重启不失忆 | 每天 12:00 抽取，36h 补跑 |
| 图片 | 看图说话（≤3 张/条、30 张/天） | 云端视觉模型 |
| 图片安全 | 本地 GPU 预筛：NSFW / 证件银行卡 / 私密照，命中不上传 | DirectML，单张约 30ms |
| 主动消息 | 早安/晚安/沉默型/跟进型（感冒、面试…）+ 二次追问 + 不回就停手 + 被冷落抱怨 | 参数可后台调 |
| 表情包 | 上传、列表、改标签、删除、试发到 QQ | 素材库 |
| 语音 | MiMo TTS 合成、试听、发语音条到 QQ | 音色可选 9 种 |
| 后台 | 登录、仪表盘、记忆、人设、表情、语音、主动消息、设置、日志、话题屏蔽 | 11 页 |
| 运维 | 服务自启、日志轮转、每日备份 + 异地复制、恢复脚本、预算熔断 | 备份 03:00，保留 14 天，F 盘镜像 |

### 3.2 半成品（能用但不完整）

| 模块 | 现状 | 缺什么 |
|---|---|---|
| 表情包 | 已支持聊天中按情绪发表（8 条限频）、用户表情自动入库（保留 GIF）、模型打标签 | 选图策略还比较朴素 |
| 语音 | 后台试听 + 聊天中发语音（明确要求时必发；21 点后 20% 概率；限频 4 小时/3 条每天） | 语音转文字（ASR）没做 |
| 话题屏蔽 | 已生效：命中不走模型，支持 refuse/deflect/silent | 命中时不触发主动消息状态更新 |
| 图片预筛 | 模型能跑 | 阈值没校准过；OCR 层还在 CPU |
| 主动消息 | 跟进/日程/沉默都有 | 「早晚安」的时间窗是固定模板，文案靠模型生成，偶有泛化 |

### 3.3 没做

| 项 | 说明 |
|---|---|
| M6 免扫码登录 | 现在每次重启 NapCat 要扫一次码（要存 QQ 密码才行，有风控风险） |
| 备份异地 | 只写 `E:\backup`，没同步到别的盘/网盘 |
| 表情包智能选图 | 需要「情绪 → 标签匹配 + 频率限制」 |
| 本地 CLIP 阈值调优 | 需要真实样本跑一轮 |
| GPU 版视觉预筛 | 现在是 ONNX DirectML（可用），没走 CUDA |

## 4. 后台接口一览（全部已实现）

| 模块 | 接口 |
|---|---|
| 认证 | `POST /api/auth/login`、`POST /api/auth/logout` |
| 状态 | `GET /api/status`、`GET /api/ping` |
| 用量 | `GET /api/usage?from&to` |
| 设置 | `GET/PUT /api/settings` |
| 记忆 | `GET/POST /api/facts`、`GET/PUT/DELETE /api/facts/{id}`、`GET /api/facts/pending`、`POST /api/facts/{id}/confirm\|reject`、`GET /api/summaries`、`GET /api/messages`、`POST /api/memory/extract` |
| 人设 | `GET/POST /api/personas`、`PUT/DELETE /api/personas/{id}`、`POST /api/personas/{id}/activate`、`GET /api/prompt/preview` |
| 表情 | `GET/POST /api/emoji`、`PUT/DELETE /api/emoji/{id}`、`GET /api/emoji/{id}/file`、`POST /api/emoji/{id}/test-send` |
| 语音 | `GET/PUT /api/voice/config`、`POST /api/voice/test`、`GET /api/voice/audio/{name}` |
| 主动消息 | `GET/PUT /api/push/config`、`GET /api/push/history`、`POST /api/push/test` |
| 日志 | `GET /api/logs?source&level&tail` |
| 话题屏蔽 | `GET/PUT /api/topic-block` |

除 `login`、`ping` 外，全部需要登录（HttpOnly cookie）。密码在 `E:\qqbot\.env` 的 `ADMIN_PASSWORD`。

## 5. 数据与文件

| 内容 | 位置 | 是否入库 |
|---|---|---|
| 数据库（消息/事实/摘要/用量/人设/表情记录/主动消息/会话） | `data/qqbot.db` | 否 |
| 表情图片 | `data/emoji/` | 否 |
| 语音文件 | `data/voice/` | 否 |
| 配置与密钥 | `.env` | 否 |
| 日志 | `logs/` | 否 |
| 备份 | `E:\backup\qqbot\` | 否 |

## 6. 构建与访问

后台已经打进 jar，**一个地址就能用**：

```bat
:: 一条命令：前端构建 → 复制到 static → 打包后端
scripts\build-all.bat
:: 然后重启服务
E:\tools\nssm-2.24\win64\nssm.exe restart qqbot
```

访问 `http://<局域网IP>:8080`，用 `.env` 里的 `ADMIN_PASSWORD` 登录。
生产构建默认 `VITE_USE_MOCK=false`（`web/.env.production`），读的是真实接口。

开发前端时仍可单独跑：`cd web && npm run dev -- --host`（默认走 Mock，除非 `.env.local` 里关掉）。

## 7. 已知问题

1. **语言/时区**：日志与数据库时间都是本机时区（Asia/Shanghai），没有做时区抽象。
2. **单用户假设**：接口基本不传 `qqId`，默认取白名单第一个号；多人用需要改造。
3. **esbuild 偶发权限错误**：已通过把 `TEMP` 指到项目内 `.tmp/` 规避。
4. **语音/表情/主动消息的历史记录**：已补上（kind=`voice`/`emoji`/`proactive`），但**用户发来的图片**仍记为普通文本。

## 8. 下一步候选（按价值排序）

| 优先级 | 任务 | 价值 | 预估 |
|---|---|---|---|
| 1 | 前端产物自动打进 jar + 默认关 Mock | 后台变成开箱即用的一个地址 | 1 小时 |
| 2 | 聊天中发表情包（自动入库 + 情绪选图 + 频率限制） | 最像人的一环 | 半天 |
| 3 | 话题屏蔽真正生效（命中就换话术） | 已有配置页，接线即可 | 2 小时 |
| 4 | 聊天中发语音（晚安/长句/被要求时） | 体验加分 | 半天 |
| 5 | 免扫码登录 + 备份异地 | 稳定性 | 视方案 |
## 更新日志（2026-10-22 晚间）

- **表情包**：用户发来的表情自动入库（保留 GIF、模型打情绪/场景标签）；聊天中每 8 条回复最多发一张，按情绪标签匹配
- **语音**：音色克隆（后台上传样本，走 MiMo voiceclone）；聊天中**全天按概率**发语音（后台可调 0–100%），频控 4 小时 / 3 条每天
- **话题屏蔽**：真正在聊天链路生效（命中不走模型，支持 refuse / deflect / silent）
- **多用户**：后台可管理白名单；右上角可切换查看不同 QQ 的聊天与记忆（数据按 qq_id 隔离，人设/表情/音色全局共享）
- **预算熔断**：默认关闭（dailyBudget=0），需要时后台设数值即生效
- **备份**：每日备份额外复制一份到 `F:\backup\qqbot`
- **修复**：`.env` 改 UTF-8 读取（人设名乱码）、`.gitignore` 误伤 logs 包、语音/表情/主动消息写入对话历史