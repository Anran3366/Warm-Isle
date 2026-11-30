# 商店上传安全边界

插件商店是唯一会被「开发者上传内容」碰到的服务，按**不执行、白名单、隔离、扫描、只读审核**做。

## 1. 上传链路

```
开发者 zip
  → 大小/文件数/解压炸弹检查
  → 扩展名白名单 + 魔数检查（ELF/PE/Mach-O/脚本/嵌套 zip）
  → 路径穿越/软链/重复路径/SVG 脚本检查
  → ClamAV zINSTREAM 扫描
  → MinIO quarantine 桶（pending/rejected）
  → 所有者审核
  → 通过后 copy 到 approved 桶
  → 宿主只能下载 approved 桶
```

任何一步失败都直接拒绝，不会落库、不会进索引。

## 2. 不执行

- 商店进程只做 zip 解析和 JSON 读取，**从不执行包内文件**；
- 包内禁止任何可执行文件（扩展名 + 魔数双检）；
- `.svg` 拒绝 `<script>`、事件属性、`javascript:`、外链；
- 软链/目录穿越/重复路径/高压缩比直接拒绝；
- 商店进程以 `storeapp` 运行，systemd 已启用 `NoNewPrivileges`、`ProtectSystem=strict`、`ProtectHome`、`PrivateTmp`、内存上限。

## 3. MinIO 隔离

- `nuanyu-quarantine`：待审/驳回包；
- `nuanyu-approved`：审核通过、允许下载的包；
- 两个桶都是私有的，MinIO 只绑 `127.0.0.1:9000/9001`，不经过 Caddy；
- 下载接口只从 approved 桶读，未通过审核的包拿不到下载 URL；
- 商店使用专用 MinIO 用户 `storeapp`，策略只允许这两个桶的 List/Get/Put/Delete；root 凭据只用于初始化/运维，不写进商店进程。

## 4. ClamAV

- 独立容器，`clamd` 只绑 `127.0.0.1:3310`；
- 商店用 `zINSTREAM` 扫内存里的 zip，不落临时文件；
- `CLAMAV_REQUIRED=true` 时扫描服务不可用会**拒绝上传**（fail closed）；
- 签名库每天更新，定期检查容器健康。

## 5. 部署

```bash
docker compose -f deploy/security-stack.yml up -d
```

商店环境变量：

```ini
MINIO_ENDPOINT=127.0.0.1
MINIO_PORT=9000
MINIO_USE_SSL=false
MINIO_ACCESS_KEY=...
MINIO_SECRET_KEY=...
MINIO_BUCKET_QUARANTINE=nuanyu-quarantine
MINIO_BUCKET_APPROVED=nuanyu-approved

CLAMAV_HOST=127.0.0.1
CLAMAV_PORT=3310
CLAMAV_REQUIRED=true
CLAMAV_TIMEOUT_MS=45000
```

## 6. 边界

- 这套边界保护的是**商店服务器**，不是用户机器。宿主安装插件后仍在自己的机器上运行插件；
- 未来如果支持「服务型插件」运行 Docker 镜像，镜像必须在**隔离扫描机**里用 Trivy/ClamAV 检查，禁止在商店主机上 `docker load/run` 开发者镜像；
- 没有绝对安全：依赖库漏洞、ClamAV 漏报仍可能发生，需要定期更新依赖/签名库并保留审核与吊销能力。
