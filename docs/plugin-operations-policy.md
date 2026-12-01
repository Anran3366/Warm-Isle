# 暖屿插件系统运维策略 v1

生效：2026-11-30
适用范围：service 型插件、商店资产、cover-studio。

## 1. 镜像扫描策略

**决定：默认 advisory，不自动阻断；人工审核 + 镜像白名单 + digest 固定。**

- `AGENT_SCAN_REQUIRED=false`（默认）：Trivy 扫描结果作为审核信息；
- 设为 `true` 时，扫描 exit != 0 会拒绝启动；
- 不默认阻断的原因：基础镜像（node/torch/ffmpeg）常有 HIGH/CRITICAL，直接阻断会让正常服务无法上线；
- 上线前人工看 `POST /api/plugins/{id}/scan` 结果，确认风险可接受；
- 服务镜像建议用 `image@sha256:...`，不要依赖可变 tag。

## 2. 模型资产访问

**决定：公开只读下载，不做 token 鉴权。**

- 插件要“装上即用”，任何部署实例都需要能下载模型；
- 资产 URL 是公开的，靠 License/README/审核约束，不搞“加个 token 就安全”的假安全；
- 当前限制：单文件 ≤4GB、上传 ≤2GB、分片 64MB、上传会话 24h 清理；
- 镜像 tar 也作为 assets 分发：其他机器启用时下载 + `docker load`；需要宿主 1.3+；
- 镜像 tar 展开 3GB，首次启用慢；大规模仍建议 registry。
- 如果以后要私有化，再做签名 URL + 部署方 token，不在本期。

## 3. 模型 License

**决定：插件代码 MIT；模型个人非商用；包内加 `NOTICE.md`。**

- Cygames / MayanoTopGun 模型仅限个人、非商业；
- 不得转售、不得用于商业服务；
- 模型不适用 MIT；
- 商用需自行取得权利方授权；
- 商店包只放 manifest/文档，模型走 `service.assets`，下载即表示同意 NOTICE。

## 4. 回滚

**决定：宿主回滚 + 旧 local 服务启动，提供脚本。**

```bash
QQBOT_COOKIE='...' ./scripts/rollback-cover.sh
```

脚本会：
1. `docker start cover-studio`（旧 1.0.13 的 local 服务）；
2. 调宿主 `/api/plugins/nuanyu.cover/rollback`，最多退三级到 1.0.x；
3. 打印最终版本。

## 5. 测试

- `service-agent/test/smoke.sh`：start/status/logs/restart/stop/purge；
- `scripts/test-plugin-system.sh`：宿主状态、日志、代理、资产；
- 手工 E2E：cover `/try sing` 产出 30s mp3；
- 当前没有完整 CI，发版前跑以上脚本 + 后台试跑。

## 6. 数据生命周期

- 卸载默认保留 `/opt/nuanyu-services/<id>`；
- `?purgeData=true` 才删除；
- 备份包含用户 input，不包含可重下的 models/torch/output；
- 每个 service 每分钟校正 endpoint；Docker 重启端口漂移自动写回。

## 6. 资产原子性（2026-12-01）

service 插件的模型和镜像不是“可随手删的散文件”，而是版本的一部分：

- 发布时校验 `service.assets` / `service.imageAsset` 的资产 id、size、sha256；
  缺资产返回 `ASSET_MISSING`，不再允许“先发布、启用时才 404”；
- 被任一插件版本引用的资产禁止删除，返回 `ASSET_IN_USE`，并列出 `plugin@version`；
- 删除资产前必须先下架/换版本，避免删掉后安装/启用才报错；
- 后续大版本可以把模型+镜像打成单个 bundle 资产，插件包只留 manifest。
