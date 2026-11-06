# warm-isle-blog · 官网「相关文章」服务

论坛式文章板块，挂在官网 `https://web.mziran.cn/blog/` 下（Caddy 反代到本服务）。

## 功能

- **文章列表**：论坛式列表（标题 / 摘要 / 标签 / 阅读量 / 阅读时长），按日期倒序
- **文章阅读**：Markdown 渲染（GFM 表格、代码块），上一/下一篇导航，面包屑
- **上传**：`/blog/upload` 管理页，密码保护；`.md` 文件自动解析
  - 支持 YAML front-matter：`title` / `slug` / `date` / `tags` / `summary`
  - 没写 front-matter 时：标题取正文第一个 `# 一级标题`，摘要取正文首段，slug 取文件名
  - slug 相同即覆盖（更新文章）
- **阅读量**：同 IP 同日去重（哈希存储，不留存 IP），列表与文章页实时显示
- **SEO**：全量 SSR、canonical、Open Graph / Twitter Card、JSON-LD（Blog + BlogPosting + BreadcrumbList）、
  `sitemap.xml`、`rss.xml`；根 `robots.txt` 已指向本服务 sitemap

## 配置（环境变量）

| 键 | 说明 | 示例 |
|---|---|---|
| `PORT` / `HOST` | 监听地址（只听本机，由 Caddy 反代） | `3300` / `127.0.0.1` |
| `DATA_DIR` | 数据目录（文章 + meta.json） | `/opt/warm-isle-blog/data` |
| `APP_PASSWORD` | 上传密码（**必须**，未设置则上传接口全部拒绝） | 见服务器 `/etc/warm-isle-blog.env` |
| `SESSION_SECRET` | 会话/IP 哈希密钥 | 随机串 |
| `BASE_URL` | 官网地址，用于 canonical / 链接生成 | `https://web.mziran.cn` |

## 数据布局

```
$DATA_DIR/
├── articles/     # 所有 .md 文章（文件名 = slug，front-matter 里也可写 slug）
└── meta.json     # 阅读量与去重记录
```

## 本地开发

```bash
npm install
APP_PASSWORD=xxx BASE_URL=http://localhost:3300 npm start
# 打开 http://localhost:3300/blog/
```

## 部署（服务器）

```bash
# 1) 代码与数据
sudo mkdir -p /opt/warm-isle-blog/data
sudo rsync -a site/blog-app/ /opt/warm-isle-blog/app/   # 在私有仓根目录执行
sudo cp site/blog-app/seed/*.md /opt/warm-isle-blog/data/articles/

# 2) 依赖（只装生产依赖）
cd /opt/warm-isle-blog/app && sudo npm ci --omit=dev

# 3) 环境变量 /etc/warm-isle-blog.env（root:600），键见上表

# 4) systemd
sudo cp deploy/warm-isle-blog.service /etc/systemd/system/
sudo systemctl daemon-reload && sudo systemctl enable --now warm-isle-blog

# 5) Caddyfile 的 web.mziran.cn 块加 /blog/* 反代（见 deploy/ 片段），然后
sudo docker exec caddy caddy reload --config /etc/caddy/Caddyfile
```

## 安全

- 服务只监听 `127.0.0.1`，公网仅经 Caddy；
- 上传接口密码 + 每 IP 10 分钟 15 次限流；
- Markdown 渲染后剥离 `<script>` 与内联事件属性；
- systemd 加固模板与 `car-file-library` 一致（ProtectSystem=strict 等）。
