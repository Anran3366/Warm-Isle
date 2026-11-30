# nuanyu-service-agent

宿主侧受限服务管理器。宿主（qqbot）不直接碰 `docker.sock`，只通过带 token 的 HTTP 调它。

- 只允许 `AGENT_IMAGE_ALLOW` 前缀的镜像；
- 只挂 `/opt/nuanyu-services/<pluginId>:/data`；
- 固定 `CapDrop ALL`、`no-new-privileges`、无 privileged/host network；
- 内存/CPU/PIDs 上限；
- 随机宿主端口 + `/health` 健康检查，返回 endpoint；
- 只管理带 `nuanyu.managed=true` 标签的容器。

## 启动

```bash
cp .env.example .env   # 填 AGENT_TOKEN
docker compose up -d --build
curl http://172.17.0.1:3600/healthz
```

宿主环境变量：

```ini
PLUGIN_SERVICE_AGENT_URL=http://172.17.0.1:3600
PLUGIN_SERVICE_AGENT_TOKEN=<与 AGENT_TOKEN 相同>
```
