# cover-studio

30 秒 AI 翻唱的本地服务：demucs 分离 → RVC v2 40k → 合轨 → mp3，
配套暖屿插件 `plugin/nuanyu.cover/`。

- 部署：`plugin/nuanyu.cover/SETUP.md`
- 宿主补丁：`HOST-PATCH.md`
- 服务代码：`app/`
- 模型/曲库/输出/任务不进 git（见 `.gitignore`）

```bash
docker compose up -d --build
curl http://127.0.0.1:34001/health
```
