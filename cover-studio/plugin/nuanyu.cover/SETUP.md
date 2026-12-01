# cover-studio 部署说明（service runtime）

2.0.0 起 `nuanyu.cover` 使用 `runtime: "service"`：

- 宿主通过受限 service-agent 自动拉取 `cover-studio:0.1` 镜像；
- 自动下载 `service.assets` 里的模型/索引到 `/opt/nuanyu-services/nuanyu.cover`；
- 自动分配端口、健康检查、写回 endpoint，不需要手填地址；
- 首次启用需要拉镜像 + 下载约 4GB，之后重启复用；
- 想唱指定歌：打开插件详情里的服务地址 + `/`，在服务页上传 mp3；热歌搜索不需要上传。

回滚：商店安装回 1.0.13（local 型），按旧 SETUP 手动起服务。
