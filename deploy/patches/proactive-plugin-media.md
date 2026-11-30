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
