# 暖屿插件开发规范 v3.0

> 生效日期：2026-11-30
> 对应实现：`schemaVersion 4` / `apiVersion 3` / 宿主 `>= 1.2.0`
> 本文是**强制要求**，不是建议。标「必须」的条款在商店体检/宿主安装时校验，不通过不能上架或启用。
> 完整示例、字段解释和运维细节见《暖屿插件开发手册 v5.1》；两者冲突时，以手册的当前实现为准。

---

## 0. 先弄清楚插件是什么

插件是一个 **zip 声明包 + 可选的宿主托管服务**，不是注入宿主 JVM 的代码。

- 不能读宿主数据库、不能拿 QQ 凭据、不能自己发消息；
- 不能要求用户安装任意可执行文件；
- 只负责「给定 action + params，产出 audio / image / text」；
- 发不发、发给谁、发完记不记得，全部由宿主决定。

旧的 v2.3 规范已废弃。以下写法**不再接受**：

| 旧写法 | 现在 |
| --- | --- |
| `schemaVersion: 2` | 新插件必须 `schemaVersion: 4` |
| `type: "capability"` | 已移除，用 `intent` + `actions` 表达 |
| `runtime: { type: "manual", endpoint: ... }` | `runtime` 是字符串，地址放 `hosted` / `local` / `service` |
| `.wplugin` | 统一 `.zip` |
| `POST /invoke` | `POST /v1/invoke`，异步加 `GET /v1/tasks/{taskId}` |
| `minAppVersion` | `compat.minHostVersion` |

---

## 1. 最小合规插件

### 1.1 data 型（无服务）

```json
{
  "schemaVersion": 4,
  "id": "yourname.hello",
  "name": "打个招呼",
  "version": "1.0.0",
  "apiVersion": 3,
  "runtime": "data",
  "description": "返回一句问候语",
  "author": { "name": "your-name" },
  "license": "MIT",
  "tags": ["示例"],
  "compat": { "minHostVersion": "1.2.0" },
  "intent": {
    "id": "text.greet",
    "examples": ["跟我打个招呼", "说句你好", "问候我一下", "你好呀", "在吗"]
  },
  "actions": [{
    "name": "greet",
    "description": "向用户问好",
    "params": {},
    "returns": ["text"],
    "timeoutMs": 5000
  }],
  "catalog": {
    "key": "text",
    "entries": [
      { "value": "你好呀", "aliases": ["你好", "hello"], "file": "assets/hello.txt" }
    ]
  }
}
```

包内需要 `manifest.json`、`README.md`、`assets/hello.txt`（UTF-8 文本），以及 `catalog` 引用的素材。

### 1.2 service 型（宿主托管容器）

```json
{
  "schemaVersion": 4,
  "id": "yourname.cover",
  "name": "翻唱",
  "version": "1.0.0",
  "apiVersion": 3,
  "runtime": "service",
  "description": "用指定音色翻唱 30 秒",
  "author": { "name": "your-name" },
  "license": "MIT",
  "tags": ["音乐"],
  "compat": { "minHostVersion": "1.2.0" },
  "intent": {
    "id": "music.cover",
    "examples": ["用你的声音唱这首歌", "翻唱一下", "唱给我听", "来一段翻唱", "换你的音色唱"]
  },
  "actions": [{
    "name": "sing",
    "params": { "song": { "type": "string", "required": false } },
    "returns": ["audio"],
    "timeoutMs": 15000
  }],
  "voice": { "strategy": "audio" },
  "service": {
    "image": "ghcr.io/you/cover:1.0.0",
    "port": 34001,
    "health": "/health",
    "invoke": "/v1/invoke",
    "memoryMB": 2048,
    "cpus": 1.5,
    "assets": [{
      "name": "models/model.pth",
      "url": "https://store.example.com/api/v1/assets/12",
      "sha256": "64位十六进制",
      "size": 53477376
    }]
  },
  "permissions": {
    "localService": { "allow": true, "reason": "启动本机合成容器" }
  },
  "privacy": { "ephemeralAudio": true }
}
```

`service` 需要 `minHostVersion >= 1.2.0`，且必须声明 `permissions.localService`。

---

## 2. 包规范

### 2.1 结构

```
<id>-<version>.zip
├── manifest.json          必须，UTF-8，≤64KB
├── README.md              必须，商店详情渲染
├── CHANGELOG.md           建议
├── icon.png               可选，256×256，≤200KB
├── preview.png            可选，1200×630，≤300KB
├── SETUP.md               仅 local 型必须
├── assets/                可选，data 型素材
├── prompts/               可选，prompt 型模板
├── data/                  可选，prompt 型数据
└── migrations/            可选，storage/imports 迁移
```

**压的是目录里的文件，不是外层目录本身。** 解压后不能出现 `<id>/manifest.json` 这种多一层。

### 2.2 硬限制

| 项 | 限制 |
| --- | --- |
| zip 大小 | 商店 50MB；实例后台可能 30MB |
| 解压后总大小 | ≤120MB |
| 单文件 | ≤10MB |
| zip 条目 | ≤300 |
| 音频单文件 | ≤1MB |
| 图片单文件 | ≤5MB |
| README / manifest | UTF-8；manifest ≤64KB |

模型、索引、镜像不进 zip；用 `service.assets` 或 Docker 镜像单独分发。

### 2.3 允许与禁止

允许的扩展名：

```
.json .md .txt .csv .yaml .yml .wav .mp3 .ogg .m4a .flac
.png .jpg .jpeg .webp .gif .svg .ttf .otf .woff .woff2
```

禁止：

- 任何可执行文件/脚本：`.sh .exe .dll .so .jar .class .py .js .bat .cmd .ps1` 等，**local / service 型也不例外**；
- 符号链接、硬链接、路径穿越（`..`）、绝对路径、中文/乱码路径；
- 加密 zip、zip 炸弹、嵌套压缩包；
- 带 `<script>` / `onload` / `javascript:` 的 SVG；
- 从包内加载任意代码/动态库。

商店上传会做扩展名 + 魔数 + ClamAV + 结构校验；**上传不会执行包内任何内容**。

---

## 3. manifest 必填字段

| 字段 | 必须 | 规则 |
| --- | --- | --- |
| `schemaVersion` | 是 | 新插件必须 `4` |
| `id` | 是 | `^[a-z0-9][a-z0-9._-]{2,48}$`，发布后不可改 |
| `name` | 是 | 2–20 字，商店内不重名 |
| `version` | 是 | 严格 semver；已上架版本不能覆盖 |
| `apiVersion` | 是 | 必须 `3` |
| `runtime` | 是 | `data` / `prompt` / `hosted` / `local` / `service` |
| `description` | 是 | ≤80 字 |
| `author.name` | 是 | 署名；联系方式只给审核看 |
| `license` | 是 | SPDX 标识 |
| `tags` | 是 | 1–6 个 |
| `compat.minHostVersion` | 是 | 严格 semver；service 型 ≥`1.2.0` |
| `intent` | 聊天型必须 | `id` + 至少 5 个 `examples`；import-only 可无 |
| `actions` | 聊天型必须 | 至少 1 个 |
| `permissions` | 是 | 缺省 = 不授权任何联网/写记忆/本机服务 |
| `voice.strategy` | 发音频必须 | `audio` 或 `lyrics` |
| `hosted` | hosted 必须 | `endpoint` 必须 HTTPS，域名在 permissions |
| `local` | local 必须 | `endpointHint` / `health` / `invoke` / `setup` |
| `service` | service 必须 | `image` / `port` / `health` / `invoke` / `memoryMB` / `cpus` |
| `prompt` | prompt 必须 | `system` 模板路径 / `maxTokens` / `temperature` |
| `catalog` | data 必须 | 素材表 |

可选字段：`memory`、`quota`、`config`、`storage`、`schedules`、`imports`、`proactive`、`privacy`、`requirements`、`icon`、`preview`。

### 3.1 id、版本、兼容

- `id` 用 `作者.能力`，发布后不可改；记忆 key、权限记录依赖它；
- 版本严格 `x.y.z`；内容变化必须升版本；
- `minHostVersion` 是硬门槛：低于该版本的实例在商店看不到/装不上；
- service 型必须 `minHostVersion >= 1.2.0`。

---

## 4. intent 与 actions

### 4.1 intent

```json
"intent": {
  "id": "music.cover",
  "examples": ["用你的声音唱这首歌", "翻唱一下", "唱给我听", "来一段翻唱", "换你的音色唱"],
  "exclusive": false
}
```

- `examples` 至少 5 条，写用户真实会说的话，不要写命令；
- `exclusive: true` 表示同一意图只允许一个插件启用；
- `id` 一旦发布不要改，路由和统计依赖它。

### 4.2 actions

```json
"actions": [{
  "name": "sing",
  "description": "唱 30 秒；用户点到歌名必须调用本工具",
  "params": {
    "song": { "type": "string", "required": false, "description": "歌名" }
  },
  "returns": ["audio"],
  "timeoutMs": 15000
}]
```

- `name` 只能 `^[a-z][a-z0-9_]{1,31}$`；
- `params` 类型支持 `string` / `number` / `integer` / `boolean`；
- `returns` 只能是 `audio` / `image` / `text`；
- `timeoutMs` 不得超过宿主同步上限（默认 20s）；长任务用 pending；
- 参数不合法必须返回 `BAD_PARAMS`，不要自己编造结果。

---

## 5. runtime 与 HTTP 契约

| runtime | 谁执行 | 是否需要 HTTP |
| --- | --- | --- |
| `data` | 宿主查 `catalog` | 否 |
| `prompt` | 宿主调模型 + 模板 | 否 |
| `hosted` | 作者服务器 | 是，HTTPS |
| `local` | 部署者自建服务 | 是，私网/本机 |
| `service` | 宿主 service-agent 容器 | 是，随机端口 |

hosted / local / service 的接口契约完全一致：

```
GET  /health
POST /v1/invoke
GET  /v1/tasks/{taskId}      （仅异步需要）
```

### 5.1 /health

- 3 秒内返回 200；
- JSON 至少 `{"ok": true}`；
- 建议带 `version`，宿主要用它比对服务端版本；
- 不要依赖数据库/模型初始化完成才返回；未就绪请返回 503。

### 5.2 POST /v1/invoke

请求头：

```
Content-Type: application/json
X-Plugin-Protocol: 1
X-Install-Id: <安装 UUID，与 QQ 号无映射>
```

请求体：

```json
{
  "apiVersion": 1,
  "invokeId": "9f2c1e6a-...",
  "pluginId": "yourname.cover",
  "pluginVersion": "1.0.0",
  "action": "sing",
  "intentId": "music.cover",
  "params": { "song": "七里香" },
  "context": {
    "locale": "zh-CN",
    "timezone": "Asia/Shanghai",
    "time": "2026-11-30T14:00+08:00",
    "timeoutMs": 15000,
    "output": { "kinds": ["audio"], "maxBytes": 1048576 }
  }
}
```

宿主**不会**发送：QQ 号、昵称、群号、聊天原文、历史消息、精确到秒的调用时间。

### 5.3 同步响应

```json
{
  "ok": true,
  "outputs": [{
    "kind": "audio",
    "mime": "audio/mpeg",
    "durationMs": 30000,
    "dataBase64": "..."
  }],
  "caption": "唱了《七里香》",
  "memory": { "vars": { "song": "七里香", "duration": 30 } }
}
```

| 字段 | 规则 |
| --- | --- |
| `outputs[].kind` | `audio` / `image` / `text` |
| `outputs[].url` | HTTPS；域名在 permissions；宿主 SSRF 校验，15s / 5MB |
| `outputs[].dataBase64` | 内联；音频 ≤1MB，图片 ≤5MB |
| `outputs[].text` | **宿主不读取**；纯文本用 `caption`，或 `kind:"text"` + `dataBase64` |
| `caption` | 必须描述机器人做了什么；不能写用户的事实 |
| `memory.vars` | 只回填模板变量；不能自带 key/importance |

**纯文本两种合规写法：**

```json
{ "ok": true, "caption": "今天适合休息，别硬撑。" }
```

```json
{
  "ok": true,
  "outputs": [{
    "kind": "text",
    "dataBase64": "5LuK5aSp6YCC5ZCI5LyR5oGv77yM5Yir56Gs5pKR44CC"
  }],
  "caption": "说了一句关心的话"
}
```

不要返回 `{"kind":"text","text":"..."}`；宿主会判 `BAD_OUTPUT`。

### 5.4 异步响应

同步上限 20 秒；更长任务必须 pending：

```json
{ "ok": true, "pending": true, "taskId": "t_123", "ackText": "好，等我一下" }
```

宿主立刻发 ack，然后每 2 秒 `GET /v1/tasks/t_123`。任务完成返回与同步响应相同的结构：

```json
{
  "ok": true,
  "outputs": [{ "kind": "audio", "mime": "audio/mpeg", "durationMs": 30000, "dataBase64": "..." }],
  "caption": "唱完了"
}
```

- 异步默认上限 90 秒；实例可配置到 600 秒（`PLUGIN_ASYNC_MAX_SECONDS`，最大 3600）；
- 任务失败返回 `{"ok":false,"error":{...}}`；
- 同一个 `taskId` 必须可重复查询，不能第一次查询后就删结果；
- 不要用 pending 绕过同步超时做小任务。

### 5.5 错误响应

```json
{
  "ok": false,
  "error": {
    "code": "BAD_PARAMS",
    "message": "不支持的曲风",
    "userHint": "这首我唱不好，换一首？",
    "retryable": false
  }
}
```

| code | 含义 | 计熔断 |
| --- | --- | --- |
| `BAD_PARAMS` | 参数不合法 | 否 |
| `NOT_FOUND` | 资源不存在 | 否 |
| `UNAVAILABLE` | 依赖服务不可用 | 是 |
| `TIMEOUT` | 超时 | 是 |
| `RATE_LIMITED` | 作者侧限流 | 否 |
| `INTERNAL` | 代码异常 | 是 |
| `UNSUPPORTED` | 不支持该 action | 否 |
| `OUTPUT_TOO_LARGE` | 结果超体积 | 否 |

### 5.6 硬性要求

- **幂等**：同一个 `invokeId` 重复调用必须返回同一结果，不能重复扣费/生成；
- **不跳转**：不允许 302 到未声明域名；
- **内容类型**：只认 `audio/*`、`image/*`、`text/plain`；不收 HTML/脚本；
- **体积**：响应 ≤5MB；音频 ≤1MB；图片 ≤5MB；URL 拉取 15s / 5MB；
- **无状态**：不要依赖进程内缓存做跨用户状态；要持久化用 `storage`。

---

## 6. service 型专项

### 6.1 manifest

```json
"service": {
  "image": "ghcr.io/you/cover:1.0.0",
  "port": 34001,
  "health": "/health",
  "invoke": "/v1/invoke",
  "memoryMB": 2048,
  "cpus": 1.5,
  "env": { "COVER_KEEP_SECONDS": "600" },
  "assets": []
}
```

- `image` 必须命中部署方 `AGENT_IMAGE_ALLOW` 前缀；建议固定 tag/digest；
- `port` 是容器内端口，宿主端口随机；
- `memoryMB` 128–4096，`cpus` 0.1–2；agent 还会加 PIDs 限制；
- 只挂 `/opt/nuanyu-services/<pluginId>:/data`，不能要求任意宿主路径；
- 禁止 privileged、host network、额外 capabilities；
- 需要 `permissions.localService.allow=true`。

### 6.2 assets

```json
"assets": [{
  "name": "models/model.pth",
  "url": "https://store.example.com/api/v1/assets/12",
  "sha256": "64位十六进制",
  "size": 53477376
}]
```

- `name` 是不含 `..` 的相对路径，落到 `/data/<name>`；
- agent 启动前下载，已存在且 size+sha 匹配则跳过；
- 单文件 ≤4GB；sha 不匹配不启动容器；
- URL 必须命中 `AGENT_ASSET_ALLOW`；
- 大文件优先走内网 store；上传支持 64MB 分片 + 断点续传，下载支持 Range 续传；
- 不要把模型打进 zip。

### 6.3 镜像扫描

- 宿主后台可触发 `POST /api/plugins/{id}/scan`（service 插件），由 service-agent 起 Trivy 扫描；结果作为审核信息；
- 扫描在独立容器内进行，不在商店主机执行开发者镜像；商店上架审核目前人工参考扫描结果；
- HIGH/CRITICAL 不自动阻断（基础镜像误杀），但作者应处理或说明；
- 上线前建议固定 digest，避免 tag 漂移。

---

### 6.4 运维与数据生命周期

- 宿主提供 `GET /api/plugins/{id}/service/status`、`GET .../logs`、`POST .../restart`；
- 卸载默认保留 `/opt/nuanyu-services/<id>`，只有显式 `purgeData=true` 才删除；插件必须在 README 说明数据位置；
- 服务页通过宿主 `/api/plugins/{id}/service/` 代理访问，不要求插件把端口暴露公网；
- 变更 `service.env` / 资源会重建容器；镜像升级建议用 digest，避免同 tag 漂移；
- 模型资产可删除；删除后引用它的 manifest 会下载失败，作者必须重新上传并更新 URL；
- 新上架包必须 `schemaVersion: 4`；旧包只保留历史安装，不再接受新提交。

### 6.5 imageAsset：镜像随插件分发

`service.imageAsset` 让商店同时分发服务镜像 tar：

```json
"imageAsset": {
  "url": "https://store.example.com/api/v1/assets/16",
  "sha256": "64位十六进制",
  "size": 699203072
}
```

- 本地已有 `service.image` 时跳过；
- 没有则 agent 下载 tar、校验 sha/size、`docker load`，再下载 `service.assets`、起容器；
- 仍然要求 `AGENT_IMAGE_ALLOW` 前缀；
- 需要宿主 `>= 1.3.0`（service-agent 支持 `/images/load`）；
- tar 展开 3GB，首次启用慢；正式大规模分发仍建议 registry。

## 7. 权限、隐私、记忆

### 7.1 permissions

```json
"permissions": {
  "network": { "outbound": ["api.example.com"] },
  "memory": { "write": true },
  "localService": { "allow": true, "reason": "连接本机服务" }
}
```

- 没声明 = 不授权；
- hosted/URL 域名必须列在 `network.outbound`；
- 写记忆必须 `memory.write`，否则宿主拒绝；
- local/service 必须 `localService.allow`；
- 安装/启用时会弹权限确认，用户拒绝就不能用。

### 7.2 privacy

```json
"privacy": { "ephemeralAudio": true }
```

- 音频默认不落宿主 `voices/`；声明后更明确；
- 隐私模式下 hosted/local/service 不允许启用（宿主会提示）；
- 不要在日志/文件名里写 QQ 号、群号、聊天原文。

### 7.3 memory

```json
"memory": {
  "policy": "episodic",
  "type": "relation",
  "keyTemplate": "唱过:{song}",
  "valueTemplate": "给她翻了《{song}》，{duration} 秒",
  "importance": 0.85
}
```

- 只允许模板变量回填，不能直接写 key/value；
- 每人每天最多 5 条；
- 敏感信息不要写记忆。

---

## 8. 媒体输出

### 8.1 音频

- `kind: "audio"`，`mime` 建议 `audio/mpeg`；
- 30 秒左右，≤1MB；
- 必须真实可解码；不要返回空文件/静音占位；
- 宿主会剥元数据，不要依赖 ID3 传参；
- 翻唱/语音类建议 `voice.strategy: "audio"`。

### 8.2 图片

- `kind: "image"`，`mime` 只认 png/jpeg/webp/gif；
- ≤5MB；不要返回 SVG（商店包内 SVG 也会检查脚本）；
- 不要带 EXIF 隐私信息。

### 8.3 caption

- 写「机器人做了什么」，例如「唱了《七里香》」；
- 不要写「你说」「你刚」这类用户事实；
- 纯文本结果也必须给 caption。

---

## 9. 主动消息

```json
"proactive": {
  "action": "proactive",
  "cooldownHours": 72
}
```

- `action` 必须存在，且能独立完成一次产出；
- 主动消息由宿主调度，插件不能自己定时发 QQ；
- 没有 `proactive` 的插件不会被主动调用；
- 音频同样遵守 `privacy.ephemeralAudio`。

---

## 10. 安全红线

违反任一条直接拒绝上架/下架：

1. 包内出现可执行文件、脚本、动态库、符号链接；
2. 试图读宿主数据库、QQ 凭据、其他插件数据；
3. 试图访问云元数据地址、localhost 管理端口、未声明域名；
4. 在 manifest/README/日志里放密钥、token、QQ 号；
5. 返回 HTML/JS/可执行内容，或伪造 `audio` 实际是脚本；
6. service 镜像要求 privileged、host network、挂载宿主根目录/docker.sock；
7. 用 `local` 型绕过 service 的资源/镜像限制；
8. 上传 zip 后试图让商店主机执行包内内容。

---

## 11. 发布与审核

1. 打包 `.zip`，确认 `manifest.json` 在根目录；
2. 后台「插件商店 → 上架插件」上传，等待体检；
3. 体检检查：字段、semver、扩展名/魔数、ClamAV、zip 结构、权限声明；
4. 进入 A 的待审队列，人工审核通过后进入可下载桶；
5. 其他实例刷新商店，预览 → 安装 → 启用；
6. 已上架版本不可覆盖，改内容必须升版本；
7. 服务型插件审核时额外看：镜像来源、`AGENT_IMAGE_ALLOW`、资源需求、assets sha、扫描结果。

包体下载会比对签名索引里的 sha256；签名不通过不会安装。

---

## 12. 发布前检查清单

- [ ] `schemaVersion: 4`、`apiVersion: 3`、`runtime` 正确；
- [ ] `id` / `version` / `compat.minHostVersion` 合规；
- [ ] `intent.examples` ≥5 条，是用户真实说法；
- [ ] 每个 action 的 `params` / `returns` / `timeoutMs` 齐全；
- [ ] 包内无可执行文件、软链、`..`、加密 zip；
- [ ] README 写清触发、联网、记忆、素材许可证；
- [ ] hosted/local/service 的 `/health` 3 秒内 200；
- [ ] `/v1/invoke` 幂等，错误码正确；
- [ ] 长任务用 pending，`/v1/tasks/{id}` 可重复查；
- [ ] 音频 ≤1MB、图片 ≤5MB、响应 ≤5MB；
- [ ] 纯文本用 caption 或 `dataBase64`，没有 `outputs[].text`；
- [ ] service 型声明 `permissions.localService`，assets sha/size 正确；
- [ ] 没有密钥、QQ 号、聊天原文进入包或日志；
- [ ] 后台试跑 + 真实账号各跑一次。

---

## 13. 版本记录

| 版本 | 日期 | 变化 |
| --- | --- | --- |
| v3.0 | 2026-11-30 | 对齐 schema 4 / api 3；五类 runtime；service + assets；运维/数据生命周期；新 HTTP 契约；分片/续传；安全红线重写 |
| v2.3 | 2026-11-06 | 旧版：schema 2、`.wplugin`、runtime 对象、`/invoke` |

---

## 14. 参考

- 《暖屿插件开发手册 v5.1》：`docs/plugin-dev-manual-v5.md`
- 商店设计：`docs/plugin-store-design.md`
- 旧 IO 契约：`docs/plugin-io-contract.md`（v1，已过时，以本文为准）
