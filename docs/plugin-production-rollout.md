# 插件版生产上线记录（2026-11-10）

> 与 `plugin-staging-deploy.md` 的区别：本文记录**直接上生产**的实际步骤。
> staging 方案已建但未启用（`/opt/qqbot-staging` 保留，容器已停）。

## 1. 上线方式

不新开测试账号，直接用现有 QQ 账号（小满）测。做法是把插件版 jar 换进生产镜像，
`PLUGIN_ENABLED=true` 打开链路，其余配置一律不动。

- 只重建并重启 `qqbot` 一个容器；`napcat` / `snowluma-1` / `wsproxy` / `caddy` 未重启
- 停机窗口约 10 秒，期间事件由 `wsproxy` 缓冲，恢复后补发，不丢消息
- `docker compose up -d qqbot` 会顺带重启 `guard`（`depends_on` 导致），无用户可见影响

## 2. 实际执行步骤

```bash
# 0. 备份（必须）
cd /opt/qqbot-src
sudo cp target/qqbot.jar target/qqbot.jar.pre-plugin
sudo cp deploy/linux/.env deploy/linux/.env.pre-plugin

# 1. 换 jar（本地构建产物）
scp target/qqbot.jar ubuntu@<server>:/tmp/qqbot-new.jar
sudo cp /tmp/qqbot-new.jar /opt/qqbot-src/target/qqbot.jar

# 2. 打开插件开关（.env 被 qqbot 服务 env_file 引用）
sudo tee -a /opt/qqbot-src/deploy/linux/.env <<'EOF'

# ── 插件（M1 data 型）────────────────────────────────
PLUGIN_ENABLED=true
PLUGIN_DIR=/app/data/plugins
EOF

# 3. 重建并只重启 qqbot
cd /opt/qqbot-src/deploy/linux
sudo docker compose build qqbot && sudo docker compose up -d qqbot
```

启动日志应出现：`插件注册表已加载: 0 个，意图索引 0 条`（此时还没装包）。

## 3. 装包与启用

```bash
# 登录拿 Cookie（后台是 httpOnly Cookie，不是 Bearer token）
PW=$(sudo grep '^ADMIN_PASSWORD=' /opt/qqbot-src/deploy/linux/.env | cut -d= -f2-)
curl -s -c /tmp/pj.txt -X POST -H 'Content-Type: application/json' \
  -d "{\"password\":\"$PW\"}" http://127.0.0.1:8080/api/auth/login

# 安装 → 启用（botId=1 是小满）
curl -s -b /tmp/pj.txt -X POST -F "file=@menran.sing-1.0.0.zip" \
  http://127.0.0.1:8080/api/plugins/install
curl -s -b /tmp/pj.txt -X POST \
  "http://127.0.0.1:8080/api/plugins/menran.sing/enable?botId=1"
```

成功标志：日志 `插件注册表已加载: 1 个，意图索引 6 条`，
落盘 `/opt/qqbot-src/deploy/linux/data/qqbot/plugins/menran.sing/1.0.0/`。

## 4. 回滚（1 分钟内）

```bash
cd /opt/qqbot-src
sudo cp target/qqbot.jar.pre-plugin target/qqbot.jar
sudo cp deploy/linux/.env.pre-plugin deploy/linux/.env
cd deploy/linux && sudo docker compose build qqbot && sudo docker compose up -d qqbot
```

只想停插件、不想回滚：后台把插件开关关掉即可（行为立刻回到改造前），
或把 `.env` 里 `PLUGIN_ENABLED` 改成 false 后 `up -d qqbot`。

## 5. 必须知道的坑

1. **自动部署会覆盖这次上线**。`qqbot-autodeploy.timer` 每 5 分钟检查 Gitee，
   一旦 main 有新提交就用源码重建生产——那份源码里**没有插件代码**，插件会消失
   （`PLUGIN_ENABLED=true` 仍在，但所有插件类不存在，链路空转，不影响聊天）。
   要长期保留，必须把 `feat/plugin-store` 合并进 Gitee main 再推。
2. **`seedDefaultAccount()` 硬编码过 `ws://napcat:3001`**。多实例部署时新实例会连到
   生产的 NapCat，已改为读 `NAPCAT_CONTAINER` / `NAPCAT_INNER_WS_URL`（默认值不变）。
3. **音频走 base64**，不依赖 qqbot 与 NapCat 共享卷；单条约 2.3MB，`wsproxy` 128m 够用。
4. 插件语音与日常语音**共用**每日 3 条额度，且执行前预占，失败释放。
