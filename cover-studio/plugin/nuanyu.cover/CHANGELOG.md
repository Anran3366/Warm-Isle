## 2.1.0

- 改为 release bundle：一个 zip 内含 manifest/checksums/models/image.tar，agent 一次下载解包。

## 2.0.4

- imageAsset 需要宿主 1.3+；旧部署不再误装。

## 2.0.3

- 镜像也作为商店资产：其他机器启用时自动下载 cover-studio:0.2 tar、校验 sha、docker load，再起容器。

## 2.0.2

- 用户点歌本地没有时，`sing` 自动联网搜网易云预览并截 30 秒。
- 精确歌名优先，原版不可用才退到同名的可用版本。

## 2.0.1

- 增加模型 License NOTICE：个人非商业，模型不适用 MIT。

# 1.0.0

- 首个版本：30 秒 AI 翻唱（demucs 分离 → RVC v2 40k → ffmpeg 合轨）。
- 默认 +12 半音，男声转 MayanoTopGun 女声；可用 `pitch` 覆盖。
- 异步任务 + `taskId` 轮询，首次调用立即回一句 ack。
- 本地 `cover-studio` 服务，音频不出内网；插件包不含可执行代码。

# 1.0.1

- `song` 改为可选：不写歌名时用曲库第一首，避免宿主抽不到参数时反问。
- 支持书名号正则 `《歌名》`，例如「翻唱《晴天》」。

# 1.0.2

- `start` 支持“从第 20 秒开始”这类说法（正则抽取）。

# 1.0.3

- SETUP 改为从 https://example.com/cover-src/cover-studio-src.tar.gz 取源码。
- 文档补充宿主 `PLUGIN_ASYNC_MAX_SECONDS` 要求（首唱 3~4 分钟）。

# 1.0.4

- 移除聊天层的 `start` / `pitch` 参数：30 秒截取位置与变调由曲库 `library.json` 的
  `start` / `pitch` 决定，避免模型自行编造秒数导致缓存不命中。

# 1.0.5

- 配额提高到每人每天 50 次、全实例每小时 30 次（默认 5 次对调试和日常都偏紧）。

# 1.0.6

- 意图示例增加「再唱一遍」「再唱一次」：4 字示例走 L2 包含匹配，
  重复点歌在 LLM 之前就被路由到插件，不再依赖模型自行调工具。

# 1.0.7

- 强化 action 描述：任何点歌都必须先调用插件；曲库没有时返回可唱列表，禁止模型编造「唱了」。

# 1.0.8

- ack 文案改为「你先等等哈，我给你唱，好了就发你」。
- 意图示例扩到 10 条，覆盖「唱首歌 / 来一首 / 想听你唱 / 再唱一遍」等高频说法。

# 1.0.9

- 新增 proactive action：宿主主动消息可调用它，插件自己挑歌并返回 30 秒翻唱。
- manifest 声明 `privacy.ephemeralAudio=true`：宿主不把插件音频写进 voices/。
- `compat.minHostVersion` 提到 1.1.0（需要宿主的主动媒体能力）。

# 1.0.10

- 加 icon.svg / preview.svg，商店详情页有图。
- `icon` 字段指向 icon.svg。

# 1.0.11

- manifest 增加 `requirements`：商店详情显示运行环境/资源要求。
- 生日场景优先搜索《生日快乐》官方试听，过滤纯音乐/伴奏。

# 1.0.12

- `requirements` 改为实际体积：镜像约 3GB，模型/索引约 1GB。
- 生日搜索优先歌名含「生日快乐」的版本。

# 1.0.13

- README/SETUP 更新：镜像/模型实际体积、10 分钟 TTL、主动唱歌/生日搜索、商店详情与手动地址说明。
