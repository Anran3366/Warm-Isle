# cover-studio 部署说明

这个插件本身只有 manifest 和说明，翻唱能力由部署者本机的 `cover-studio` 提供。
下面命令以 Ubuntu 24.04+ / 2 核 3G 的机器为例，全程不需要 GPU，也不需要公网域名。

## 1. 依赖

| 依赖 | 版本 | 说明 |
| --- | --- | --- |
| Docker | 24+ | 带 `docker compose` 子命令 |
| CPU | 2 核 | 推理会 `nice 19` + `ionice -c3`，不抢宿主 |
| 内存 | 3G+ | 峰值约 1.5~2G；容器限制 2.5G |
| 磁盘 | 8G+ | 镜像约 3GB + 模型/索引约 1GB + 曲库/输出 |

```bash
docker --version
docker compose version
```

## 2. 放代码

```bash
sudo mkdir -p /opt/cover-studio
sudo chown -R "$USER":"$USER" /opt/cover-studio
cd /opt/cover-studio

curl -L -o /tmp/cover-studio-src.tar.gz \
  https://example.com/cover-src/cover-studio-src.tar.gz
tar -xzf /tmp/cover-studio-src.tar.gz -C /opt/cover-studio
```

解压后应能看到 `Dockerfile`、`app/`、`docker-compose.yml`、`requirements.txt`。

## 3. 放模型

```bash
cd /opt/cover-studio
mkdir -p models input output jobs work torch

# 音色模型（RVC v2 / 40k / RMVPE，53M pth + 168M index）
curl -L -o /tmp/mayano.zip \
  https://hf-mirror.com/maryishi/IshiMary_RVC_Models/resolve/main/MayanoTopGun_RMVPE_600Epochs.zip
unzip -o /tmp/mayano.zip -d models/

# ContentVec 与 RMVPE
curl -L -o models/hubert_base.pt \
  https://hf-mirror.com/lj1995/VoiceConversionWebUI/resolve/main/hubert_base.pt
curl -L -o models/rmvpe.pt \
  https://hf-mirror.com/lj1995/VoiceConversionWebUI/resolve/main/rmvpe.pt

ls -lh models/
```

期望看到：

```
MayanoTopGun_RMVPE_600Epochs.pth                        53M
added_IVF1426_Flat_nprobe_1_MayanoTopGun_..._v2.index  168M
hubert_base.pt                                         181M
rmvpe.pt                                               173M
# 合计约 575M；转换缓存/其他文件会让 models/ 接近 1GB
```

## 4. 放歌

把要翻唱的歌放进 `input/`，文件名就是歌名（也可以写 `input/library.json` 配别名和起始秒）：

```bash
cp ~/晴天.mp3 input/qingtian.mp3
```

可选 `input/library.json`：

```json
{
  "songs": [
    { "file": "qingtian.mp3", "title": "晴天", "aliases": ["周杰伦"], "start": 42 }
  ]
}
```

`start` 是默认从第几秒开始截 30 秒；不写就是 0。

## 5. 启动

```bash
cd /opt/cover-studio
docker compose up -d --build
docker compose logs -f --tail=50
```

首次启动会下载 demucs 权重（约 80MB）并做一次 HuBERT 转换，约 1~2 分钟。

验证（在宿主机上）：

```bash
curl http://127.0.0.1:34001/health
# {"ok":true,"version":"1.0.0","songs":1,...}
```

服务端口只绑在 Docker 网桥 `172.17.0.1:34001`，公网网卡不可达。

## 6. 在暖屿后台填地址

- qqbot 跑在 Docker 里（和本服务同一台机器）：填 `http://172.17.0.1:34001`
- qqbot 直接跑在宿主机：填 `http://127.0.0.1:34001`

后台路径：插件商店 → 已安装 → AI 翻唱 → 本地服务地址 → 测试连接 → 保存。

> 商店详情会显示 `endpointHint`，但宿主仍然不会替你启动服务、不会分配端口；
> 地址要你填。服务型 runtime（自动拉镜像/起容器/填地址）在规划中，尚未实现。
宿主的连接测试会请求 `GET /health`，3 秒内 200 就算通过。

如果 qqbot 容器在自定义网络里、访问不到 `172.17.0.1`，把本服务加入同一网络，
或给 qqbot 加 `extra_hosts: ["host.docker.internal:host-gateway"]` 后填
`http://host.docker.internal:34001`。

## 6.5 宿主异步窗口（重要）

第一次唱一首新歌要 3~4 分钟，宿主默认只等 90 秒。给 qqbot 加：

```
PLUGIN_ASYNC_MAX_SECONDS=600
```

然后重启 qqbot。缓存命中后 1 秒内返回，不改也能用，只是第一次会超时。

## 7. 验证一次翻唱

在 QQ 里说：

```
用你的声音唱《晴天》
```

预期：先收到「你先等等哈，我给你唱」，3~5 分钟后收到一条 30 秒语音。
宿主异步轮询上限 600 秒（需设置 `PLUGIN_ASYNC_MAX_SECONDS=600`），正常能赶上；
如果超时，任务其实还在跑，等 1 分钟再点同一首会命中 10 分钟临时缓存。

## 8. 升级 / 卸载 / 数据

```bash
# 升级：替换代码后重建，模型/曲库/输出不动
cd /opt/cover-studio && docker compose up -d --build

# 看日志
docker compose logs -f --tail=100

# 停止
docker compose down

# 彻底删除（会删模型、曲库、输出）
cd / && sudo rm -rf /opt/cover-studio
```

数据位置：

```
/opt/cover-studio/input/    曲库
/opt/cover-studio/output/   生成结果（mp3 + json，10 分钟后自动清理）
/opt/cover-studio/jobs/     任务状态（24 小时后自动清理）
/opt/cover-studio/models/   RVC / ContentVec / RMVPE
/opt/cover-studio/torch/    demucs 权重缓存
```

## 9. 常见问题

**`/health` 连不上**
`docker compose ps` 看容器是否 Up；`docker compose logs` 看端口/模型错误。
端口必须绑 `172.17.0.1`，如果你改过 Docker 网桥网段，把 compose 里的绑定地址改成
`docker network inspect bridge` 里的 Gateway。

**第一次特别慢**
demucs 还在下权重，或 HuBERT 正在转换；看日志里 `HuBERT converted` 之后就好了。

**收到「这个做得有点久」**
宿主只等 90 秒。先确认机器不是 1 核；第二次点同一首歌会命中缓存，秒回。

**想换音色**
把 `models/` 里的 `.pth` / `.index` 换成别的 RVC v2 40k 模型，文件名随意，重启容器即可。
