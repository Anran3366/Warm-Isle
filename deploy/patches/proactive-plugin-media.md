# 主动插件媒体 / 翻唱异步链路（host 1.1.0）

## 新增能力

- manifest `proactive: { action, cooldownHours }`：任何插件声明后，宿主主动消息 tick 可调用它。
- manifest `privacy.ephemeralAudio: true`：插件音频只发送，不写宿主 `voices/`。
- `PluginGateway.invokeProactive(botId, qqId, plugin, action)`：支持同步结果和 pending 长任务。
- `ProactivePluginService`：每个插件/用户按 cooldown 冷却、每人每天 1 次、7 天活跃、DND/免打扰过滤。
- `POST /api/proactive/plugin/test?qqId=&pluginId=&botId=`：手动触发一次主动媒体。
- `ProactiveService.tickUser` 在 DND 判断后接入插件媒体通道。

## 部署环境

```yaml
- PLUGIN_ASYNC_MAX_SECONDS=600
- HOST_VERSION=1.1.0
```

## 兼容性

- 新字段旧宿主会忽略；插件需声明 `compat.minHostVersion: "1.1.0"`。
- `recordHistory` 的 ack 记录用于让模型知道自己说过「我最近学了一首歌…」。

## 情绪/生日引子（1.1.0 增补）

- `ProactiveComposer.composeSongIntro(qqId, occasion)`：结合最近用户消息，用 LLM 生成 1-2 句引子。
- `ProactivePluginService.detectOccasion`：最近 10 条用户消息含「生日」→ birthday；含难过/累/哭等 → sad；否则 random。
- `invokeProactive` 新增 params：`lead`、`occasion`、`song_hint`（生日传「生日快乐」；曲库有同名歌就用本地，否则热歌榜）。
- `plugin_runs.params` 只落 `occasion`，不落引子原文。
- `finishPending`：异步任务收尾把 pending 行更新为 ok/error，不再重复插行。
- 调试接口：`POST /api/proactive/plugin/test?qqId=&pluginId=&occasion=birthday&lead=...`。

## 2026-11-30 增补

- manifest `requirements`：商店详情展示运行环境/体积；`compat.minHostVersion` 需 1.1.0。
- 商店预览 DTO 增加 `requirements / compat / local / permissions / config`；后台「插件商店 → 详情」显示。
- `PluginGateway.invokeProactive` 记录 ack 到历史（`kind=proactive`）；`finishPending` 把异步 pending 行更新为 ok/error。
- `ProactivePluginService` 支持宿主生成 `lead / occasion / song_hint`，生日/难过文案由 `ProactiveComposer.composeSongIntro` 生成。
- `plugin_runs.params` 只落 `occasion`，不落引子原文。
- 测试接口：`POST /api/proactive/plugin/test?qqId=&pluginId=&occasion=birthday`。
- 商店包限制仍是 50MB zip / 120MB 解压 / 10MB 单文件；模型不进包，local 服务单独部署。
