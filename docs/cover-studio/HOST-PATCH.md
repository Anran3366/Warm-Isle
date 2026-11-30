# 暖屿宿主侧补丁（为「AI 翻唱」这类分钟级插件）

这两处改动在 `/opt/qqbot-src`，不影响原有插件；改完需重新打 jar、重建 qqbot 镜像、重启 qqbot。

## 1. 异步轮询窗口可配置（默认仍是 90 秒）

原实现把 `PendingTask` 的截止时间写死为 90 秒，翻唱首唱要 3~4 分钟，必超时。

| 文件 | 改动 |
| --- | --- |
| `src/main/java/com/qqbot/plugin/PluginProperties.java` | 新增 `asyncMaxSeconds = 90` + getter/setter |
| `src/main/resources/application.yml` | 新增 `plugin.async-max-seconds: ${PLUGIN_ASYNC_MAX_SECONDS:90}` |
| `src/main/java/com/qqbot/plugin/remote/HostedExecutor.java` | `PendingTask` 截止时间改为 `asyncDeadlineMs()`，限制 30~3600 秒 |
| `deploy/linux/docker-compose.yml` | qqbot 环境变量 `PLUGIN_ASYNC_MAX_SECONDS=600` |

## 2. 插件 HTTP 客户端强制 HTTP/1.1

Java `HttpClient` 默认 HTTP/2；对明文 `http://172.17.0.1:34001` 会先发 h2c Upgrade，
uvicorn 不支持，导致 `POST /v1/invoke` 的 **body 变成空**（服务端报 JSON 解析失败）。

给四处 `HttpClient.newBuilder()` 加 `.version(HttpClient.Version.HTTP_1_1)`：

- `plugin/remote/HostedExecutor.java`
- `plugin/remote/PluginTaskRunner.java`
- `plugin/remote/RemoteFetch.java`
- `plugin/local/LocalEndpointTester.java`

## 重新构建

源码目录里的测试文件有权限限制，用 `-Dmaven.test.skip=true` 跳过测试编译：

```bash
cd /opt/qqbot-src
mvn -q -Dmaven.test.skip=true package

cd deploy/linux
docker compose build qqbot
docker compose up -d --no-deps qqbot
```

## 回滚

备份在 `/opt/cover-studio/backup/`：

```
PluginProperties.java
HostedExecutor.java
application.yml
docker-compose.yml
qqbot.jar.bak        # 改动前的 125M jar
```

回滚：

```bash
cd /opt/qqbot-src
sudo cp /opt/cover-studio/backup/PluginProperties.java src/main/java/com/qqbot/plugin/
sudo cp /opt/cover-studio/backup/HostedExecutor.java src/main/java/com/qqbot/plugin/remote/
sudo cp /opt/cover-studio/backup/application.yml src/main/resources/
sudo cp /opt/cover-studio/backup/docker-compose.yml deploy/linux/
sudo cp /opt/cover-studio/backup/qqbot.jar.bak target/qqbot.jar
cd deploy/linux && docker compose build qqbot && docker compose up -d --no-deps qqbot
```

注意：回滚 compose 会同时去掉 `PLUGIN_ASYNC_MAX_SECONDS`，异步窗口回到 90 秒。

## 3. 主动插件媒体 / 隐私 / 商店详情（host 1.1.0，2026-11-30）

### 3.1 manifest 新字段

| 字段 | 作用 |
| --- | --- |
| `proactive.action` + `proactive.cooldownHours` | 主动消息里调用插件的 action，按小时冷却（默认 72，范围 1~720） |
| `privacy.ephemeralAudio` | 插件音频只发送，不写宿主 `voices/`；历史只留 caption |
| `requirements` | 商店详情「运行环境」展示的文本（镜像/模型/内存/部署方式） |

### 3.2 宿主文件

| 文件 | 改动 |
| --- | --- |
| `plugin/model/PluginManifest.java` | 增加 `proactive` / `privacy` / `requirements` 及 `supportsProactive()` / `ephemeralAudio()` |
| `plugin/manifest/ManifestValidator.java` | 校验 `proactive.action` 已声明、cooldown 范围 |
| `plugin/PluginGateway.java` | `invokeProactive(botId, qqId, plugin, action, params)`；ack 写入 `messages(kind=proactive)`；`finishPending` 更新异步状态 |
| `proactive/ProactivePluginService.java` | 新文件：冷却、每日 1 次、7 天活跃、DND 过滤；检测生日/难过并生成 `lead/occasion/song_hint` |
| `proactive/ProactiveService.java` | tick 里接入 `pluginMedia.maybeSend` |
| `proactive/ProactiveComposer.java` | `composeSongIntro(qqId, occasion)` 用 LLM 生成引子 |
| `api/ProactiveController.java` | `POST /api/proactive/plugin/test`，支持 `occasion/lead` |
| `api/PluginStoreController.java` / `api/PluginController.java` | 预览/安装详情 DTO 增加 `requirements/compat/local/permissions/config` |
| `web/src/views/PluginsView.vue` | 商店列表「详情」；显示运行环境/最低宿主/本机服务/可配置项 |
| `deploy/linux/docker-compose.yml` | `PLUGIN_ASYNC_MAX_SECONDS=600`、`HOST_VERSION=1.1.0` |

### 3.3 行为

- 主动媒体不记用户消息、不占点歌额度；每人每天最多 1 次；
- pending 时先发 ack 并写历史，再轮询结果；异步窗口仍用 `PLUGIN_ASYNC_MAX_SECONDS`；
- 生日会优先搜《生日快乐》；难过只影响引子文案，选歌仍以中文热歌/本地曲库为主；
- 商店包限制仍是 50MB zip / 120MB 解压 / 10MB 单文件，模型不进包；
- 服务型 runtime（宿主自动拉镜像/起容器/填地址）尚未实现，当前 `local` 仍需部署者自己起服务、自己填地址。

### 3.4 调试

```bash
# 手动触发一次主动媒体（可选 occasion=birthday|sad）
curl -b /tmp/cj -X POST \
  "http://127.0.0.1:8080/api/proactive/plugin/test?qqId=444119999&pluginId=nuanyu.cover&occasion=birthday"
```

`plugin_runs.params` 只落 `occasion`，不落引子原文。
