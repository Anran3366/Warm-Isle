'use strict';
/*
 * 暖屿官网 · 相关文章（blog 服务）
 * - 论坛式文章列表 + 文章阅读页（Markdown 解析渲染）
 * - 密码保护的上传接口（.md 自动解析 front-matter：title/slug/date/tags/summary）
 * - 阅读量统计（同 IP 同日去重）
 * - SEO：SSR 全量 HTML / canonical / Open Graph / JSON-LD / sitemap.xml / rss.xml
 *
 * 环境变量（见 /etc/warm-isle-blog.env）：
 *   PORT / HOST / DATA_DIR / APP_PASSWORD / SESSION_SECRET / BASE_URL
 */

const express = require('express');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const matter = require('gray-matter');
const { marked } = require('marked');

const PORT = parseInt(process.env.PORT || '3300', 10);
const HOST = process.env.HOST || '127.0.0.1';
const DATA_DIR = process.env.DATA_DIR || path.join(__dirname, 'data');
const ARTICLES_DIR = path.join(DATA_DIR, 'articles');
const META_FILE = path.join(DATA_DIR, 'meta.json');
const APP_PASSWORD = process.env.APP_PASSWORD || '';
const SESSION_SECRET = process.env.SESSION_SECRET || 'dev-secret';
const BASE_URL = (process.env.BASE_URL || 'https://web.mziran.cn').replace(/\/+$/, '');
const BLOG_URL = BASE_URL + '/blog';
const SITE_NAME = '暖屿 · 小满';
const AUTHOR = 'MenRan';
const DEFAULT_OG_IMAGE = BASE_URL + '/assets/xiaoman-female.webp';

if (!APP_PASSWORD) console.warn('[blog] 警告：未设置 APP_PASSWORD，上传接口将拒绝所有请求');

/* --------------------------------- 存储 --------------------------------- */

function ensureDirs() {
  fs.mkdirSync(ARTICLES_DIR, { recursive: true });
  if (!fs.existsSync(META_FILE)) {
    fs.writeFileSync(META_FILE, JSON.stringify({ views: {}, seen: {} }, null, 2));
  }
}

function readJson(file, fallback) {
  try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch { return fallback; }
}

// meta.json 原子写：临时文件 + rename
function writeMeta(meta) {
  const tmp = META_FILE + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(meta));
  fs.renameSync(tmp, META_FILE);
}

/* ------------------------------- 文章加载 ------------------------------- */

// slug 安全化：只保留字母数字 - _ 以及中日韩文字
function safeSlug(s) {
  return String(s || '').trim().replace(/[^\w\u4e00-\u9fa5-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 80);
}

function loadArticles() {
  const meta = readJson(META_FILE, { views: {}, seen: {} });
  const posts = [];
  for (const name of fs.readdirSync(ARTICLES_DIR)) {
    if (!/\.md$/i.test(name)) continue;
    let raw;
    try { raw = fs.readFileSync(path.join(ARTICLES_DIR, name), 'utf8'); } catch { continue; }
    let parsed;
    try { parsed = matter(raw); } catch { continue; }
    const fm = parsed.data || {};
    const body = parsed.content.trim();
    // 标题：front-matter > 正文第一个 # 标题 > 文件名
    let title = fm.title;
    if (!title) {
      const m = body.match(/^#\s+(.+)\s*$/m);
      title = m ? m[1].trim() : name.replace(/\.md$/i, '');
    }
    // 摘要：front-matter > 正文第一段普通文本（去引用/代码/标题/列表标记）
    let summary = fm.summary;
    if (!summary) {
      const plain = body
        .replace(/^#.*$/gm, '').replace(/^>.*$/gm, '').replace(/```[\s\S]*?```/g, '')
        .replace(/\|.*\|/g, '').replace(/^[*-]\s+/gm, '').replace(/[#*`[\]()!]/g, '')
        .replace(/\s+/g, ' ').trim();
      summary = plain.slice(0, 110);
    }
    // slug：front-matter > 文件名（去扩展名）
    const slug = safeSlug(fm.slug || name.replace(/\.md$/i, '')) || ('post-' + posts.length);
    const date = fm.date ? new Date(fm.date) : fs.statSync(path.join(ARTICLES_DIR, name)).mtime;
    const tags = Array.isArray(fm.tags) ? fm.tags.map(String) : (typeof fm.tags === 'string' && fm.tags ? fm.tags.split(/[,，]\s*/).map(s => s.trim()).filter(Boolean) : []);
    posts.push({
      slug,
      file: name,
      title,
      summary: String(summary || ''),
      date,
      tags,
      words: body.replace(/\s/g, '').length,
      views: (meta.views && meta.views[slug]) || 0,
    });
  }
  posts.sort((a, b) => b.date - a.date);
  // slug 冲突检查（后加载的加后缀）
  const seen = new Set();
  for (const p of posts) {
    while (seen.has(p.slug)) p.slug += '-2';
    seen.add(p.slug);
  }
  return posts;
}

function findPost(posts, slug) {
  return posts.find(p => p.slug === slug) || null;
}

/* ------------------------------- 阅读计数 ------------------------------- */

function clientHash(req) {
  const day = new Date().toISOString().slice(0, 10);
  const ip = req.ip || req.socket.remoteAddress || '';
  return crypto.createHash('sha256').update(ip + '|' + day + '|' + SESSION_SECRET).digest('hex').slice(0, 16);
}

function countView(slug, req) {
  const meta = readJson(META_FILE, { views: {}, seen: {} });
  meta.views = meta.views || {};
  meta.seen = meta.seen || {};
  const h = clientHash(req);
  const today = new Date().toISOString().slice(0, 10);
  const seenSet = new Set(meta.seen[slug] || []);
  if (seenSet.has(h)) return false; // 同 IP 同日只计一次
  seenSet.add(h);
  meta.seen[slug] = [...seenSet].slice(-2000);
  meta.views[slug] = (meta.views[slug] || 0) + 1;
  // 清理 7 天前的去重记录
  for (const [key, arr] of Object.entries(meta.seen)) {
    if (!Array.isArray(arr)) continue;
    // seen 里没有日期，直接按容量截断即可（防膨胀）
    meta.seen[key] = arr.slice(-2000);
  }
  writeMeta(meta);
  return true;
}

function viewsMap() {
  const meta = readJson(META_FILE, { views: {} });
  return meta.views || {};
}

/* -------------------------------- Markdown ------------------------------- */

marked.setOptions({ gfm: true, breaks: false });

function renderMarkdown(md) {
  let html = marked.parse(md, { async: false });
  // 内容只由所有者上传，仍做一层保险：去掉 script 与内联事件
  html = html
    .replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi, '')
    .replace(/\son[a-z]+\s*=\s*("[^"]*"|'[^']*')/gi, '');
  return html;
}

function plainText(md, n) {
  return md.replace(/```[\s\S]*?```/g, ' ').replace(/[#>*`|[\]()-]/g, ' ')
    .replace(/\s+/g, ' ').trim().slice(0, n);
}

function esc(s) {
  return String(s == null ? '' : s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

function readingMinutes(words) { return Math.max(1, Math.round(words / 400)); }
function fmtDate(d) {
  const x = new Date(d);
  return `${x.getFullYear()}-${String(x.getMonth() + 1).padStart(2, '0')}-${String(x.getDate()).padStart(2, '0')}`;
}

/* --------------------------------- 鉴权 --------------------------------- */

function adminToken() {
  return crypto.createHmac('sha256', SESSION_SECRET).update('blog-admin').digest('hex').slice(0, 32);
}

function isAdmin(req) {
  const c = (req.headers.cookie || '').match(/blog_admin=([a-f0-9]+)/);
  return !!(c && c[1] === adminToken());
}

function passwordOk(p) {
  if (!APP_PASSWORD) return false;
  const a = Buffer.from(String(p || ''));
  const b = Buffer.from(APP_PASSWORD);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

/* ------------------------------- 限流（内存） ---------------------------- */

const attempts = new Map(); // ip -> {count, reset}
function rateLimit(req, max, windowMs) {
  const key = req.ip || 'unknown';
  const now = Date.now();
  let e = attempts.get(key);
  if (!e || now > e.reset) { e = { count: 0, reset: now + windowMs }; attempts.set(key, e); }
  e.count++;
  return e.count <= max;
}

/* --------------------------------- 页面骨架 ------------------------------ */

function layout(req, { title, description, canonical, keywords, ogType = 'website', extraHead = '', body, jsonLd = null, breadcrumbs = [] }) {
  const nav = breadcrumbs.map((b, i) => {
    const last = i === breadcrumbs.length - 1;
    return last ? `<span aria-current="page">${esc(b.name)}</span>`
      : `<a href="${esc(b.url)}">${esc(b.name)}</a><span class="crumb-sep">/</span>`;
  }).join('');
  const ld = jsonLd ? `<script type="application/ld+json">${JSON.stringify(jsonLd)}</script>` : '';
  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width, initial-scale=1"/>
<title>${esc(title)}</title>
<meta name="description" content="${esc(description)}"/>
${keywords ? `<meta name="keywords" content="${esc(keywords)}"/>` : ''}
<meta name="robots" content="index,follow,max-image-preview:large"/>
<meta name="author" content="${esc(AUTHOR)}"/>
<link rel="canonical" href="${esc(canonical)}"/>
<link rel="alternate" hreflang="zh-CN" href="${esc(canonical)}"/>
<link rel="alternate" type="application/rss+xml" title="${esc(SITE_NAME)} · 相关文章" href="${BLOG_URL}/rss.xml"/>
<link rel="icon" type="image/svg+xml" href="https://mziran.cn/favicon.svg"/>
<meta property="og:type" content="${ogType}"/>
<meta property="og:site_name" content="${esc(SITE_NAME)}"/>
<meta property="og:title" content="${esc(title)}"/>
<meta property="og:description" content="${esc(description)}"/>
<meta property="og:url" content="${esc(canonical)}"/>
<meta property="og:image" content="${DEFAULT_OG_IMAGE}"/>
${ogType === 'article' ? '<meta property="og:locale" content="zh_CN"/>' : ''}
<meta name="twitter:card" content="summary_large_image"/>
<meta name="twitter:title" content="${esc(title)}"/>
<meta name="twitter:description" content="${esc(description)}"/>
<meta name="twitter:image" content="${DEFAULT_OG_IMAGE}"/>
<meta name="theme-color" content="#f7f4f0"/>
${ld}
${extraHead}
<style>
:root{--bg:#f7f4f0;--card:rgba(255,253,251,.86);--line:#ecdcd3;--text:#3a2f2a;--muted:#8b7268;
  --accent:#e8927c;--accent2:#d9738f;}
*{box-sizing:border-box}
html{scroll-behavior:smooth}
body{margin:0;background:var(--bg);color:var(--text);
  font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Hiragino Sans GB","Microsoft YaHei",sans-serif;
  -webkit-font-smoothing:antialiased;overflow-x:hidden}
.blob{position:fixed;border-radius:50%;filter:blur(90px);opacity:.5;z-index:0;pointer-events:none}
.a{width:520px;height:520px;background:#f7cbb8;top:-160px;right:-140px}
.b{width:460px;height:460px;background:#f3c3d8;bottom:-180px;left:-140px}
.wrap{position:relative;z-index:2;max-width:900px;margin:0 auto;padding:0 24px}
header{position:sticky;top:0;z-index:10;backdrop-filter:blur(14px);
  background:rgba(247,244,240,.72);border-bottom:1px solid rgba(236,220,211,.7)}
.nav{display:flex;align-items:center;justify-content:space-between;height:64px}
.logo{display:flex;align-items:center;gap:10px;font-weight:700;color:var(--text);text-decoration:none}
.logo i{width:34px;height:34px;border-radius:11px;display:grid;place-items:center;color:#fff;font-style:normal;
  background:linear-gradient(135deg,var(--accent),var(--accent2));box-shadow:0 6px 18px rgba(232,146,124,.35)}
.nav-right{display:flex;align-items:center;gap:18px}
.nav-right a{color:var(--muted);text-decoration:none;font-size:14px}
.nav-right a:hover{color:var(--accent)}
.crumbs{padding:26px 0 0;font-size:13px;color:var(--muted)}
.crumbs a{color:var(--muted);text-decoration:none}
.crumbs a:hover{color:var(--accent)}
.crumb-sep{margin:0 8px;color:#d8c3b8}
main{padding-bottom:56px}
.hero{padding:34px 0 8px}
.tag{display:inline-flex;align-items:center;gap:8px;padding:6px 13px;border-radius:999px;
  background:#fff6f1;border:1px solid #f3d9cc;color:#b8573f;font-size:12.5px}
h1{font-size:clamp(26px,4.6vw,40px);line-height:1.25;margin:14px 0 10px;letter-spacing:-.5px}
.grad{background:linear-gradient(120deg,var(--accent),var(--accent2) 55%,#c96a55);
  -webkit-background-clip:text;background-clip:text;color:transparent}
.lead{font-size:15.5px;line-height:1.9;color:var(--muted);max-width:640px;margin:0}
/* 论坛式列表 */
.postlist{margin-top:26px;border:1px solid var(--line);border-radius:18px;background:var(--card);
  backdrop-filter:blur(10px);overflow:hidden;box-shadow:0 20px 50px rgba(180,130,110,.12)}
.row{display:flex;align-items:center;gap:16px;padding:18px 22px;border-bottom:1px solid rgba(236,220,211,.65);
  text-decoration:none;color:inherit;transition:background .2s}
.row:last-child{border-bottom:none}
.row:hover{background:rgba(255,246,241,.75)}
.row-main{flex:1;min-width:0}
.row-title{font-size:15.5px;font-weight:600;margin:0 0 5px;line-height:1.5}
.row:hover .row-title{color:#c2603f}
.row-sum{margin:0;font-size:13px;color:var(--muted);line-height:1.7;
  display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.row-meta{flex:none;display:flex;flex-direction:column;align-items:flex-end;gap:5px;font-size:12px;color:#b09487}
.stat{display:inline-flex;align-items:center;gap:4px;white-space:nowrap}
.stat svg{width:14px;height:14px;fill:none;stroke:currentColor;stroke-width:1.6;stroke-linecap:round;stroke-linejoin:round}
.chips{display:flex;flex-wrap:wrap;gap:6px;margin-top:2px}
.chip{font-size:11.5px;color:#b8573f;background:#fff6f1;border:1px solid #f3d9cc;border-radius:999px;padding:2px 9px}
.list-foot{margin-top:18px;display:flex;justify-content:space-between;align-items:center;color:#b8a59a;font-size:13px}
.list-foot a{color:#c96a55;text-decoration:none}
/* 文章页 */
.article-card{margin-top:14px;background:var(--card);border:1px solid var(--line);border-radius:20px;
  padding:34px clamp(20px,4.5vw,46px) 40px;backdrop-filter:blur(10px);box-shadow:0 24px 60px rgba(180,130,110,.14)}
.art-meta{display:flex;flex-wrap:wrap;align-items:center;gap:12px;color:#b09487;font-size:13px;margin-top:6px}
.art-meta .stat svg{width:15px;height:15px}
.md{margin-top:26px;font-size:15px;line-height:2.05;color:#43362f;overflow-wrap:break-word}
.md h1,.md h2,.md h3,.md h4{line-height:1.45;color:var(--text);letter-spacing:-.2px}
.md h1{font-size:24px;margin:34px 0 14px;padding-bottom:10px;border-bottom:1px solid rgba(236,220,211,.9)}
.md h2{font-size:20px;margin:32px 0 12px;padding-left:11px;border-left:4px solid var(--accent)}
.md h3{font-size:16.5px;margin:26px 0 10px;color:#6b4f43}
.md p{margin:12px 0}
.md a{color:#c2603f;text-decoration:underline;text-underline-offset:3px;word-break:break-all}
.md strong{color:#4a382f}
.md blockquote{margin:16px 0;padding:10px 16px;border-left:4px solid #f0c9b8;background:#fff8f4;
  border-radius:0 12px 12px 0;color:#8b7268;font-size:14px}
.md code{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:.88em;
  background:#f6ebe4;border:1px solid #eedcd0;border-radius:6px;padding:1.5px 6px;color:#a5492f}
.md pre{margin:18px 0;padding:16px 18px;border-radius:14px;background:#332a26;color:#f3e6dd;overflow-x:auto;
  border:1px solid #4a3c35;box-shadow:inset 0 0 0 1px rgba(255,255,255,.03)}
.md pre code{background:none;border:none;color:inherit;padding:0;font-size:13px;line-height:1.75}
.md ul,.md ol{padding-left:24px;margin:12px 0}
.md li{margin:5px 0}
.md table{border-collapse:collapse;margin:18px 0;width:100%;font-size:13.5px}
.md th,.md td{border:1px solid #e8d3c7;padding:8px 12px;text-align:left}
.md th{background:#fdf1ea;color:#6b4f43}
.md tr:nth-child(even) td{background:rgba(255,248,244,.6)}
.md hr{border:none;border-top:1px solid rgba(236,220,211,.9);margin:28px 0}
.md img{max-width:100%;border-radius:12px}
.pn{display:flex;justify-content:space-between;gap:14px;margin-top:34px}
.pn a{flex:1;min-width:0;text-decoration:none;color:inherit;border:1px solid var(--line);border-radius:14px;
  padding:13px 16px;background:rgba(255,255,255,.55);transition:.2s}
.pn a:hover{transform:translateY(-2px);box-shadow:0 10px 24px rgba(180,130,110,.14)}
.pn .dir{display:block;font-size:11.5px;color:#b8a59a;margin-bottom:4px}
.pn .t{display:block;font-size:13.5px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.pn .next{text-align:right}
/* 上传页 */
.upload-card{margin-top:26px;background:var(--card);border:1px solid var(--line);border-radius:20px;
  padding:30px clamp(20px,4.5vw,40px);backdrop-filter:blur(10px);box-shadow:0 24px 60px rgba(180,130,110,.14)}
.upload-card label{display:block;font-size:13.5px;color:#6b554a;margin:16px 0 7px;font-weight:600}
.upload-card input[type=password],.upload-card input[type=text]{width:100%;padding:11px 14px;border-radius:11px;
  border:1px solid var(--line);background:rgba(255,255,255,.8);font-size:14px;color:var(--text)}
.upload-card input:focus{outline:2px solid rgba(232,146,124,.35);border-color:var(--accent)}
.file-drop{margin-top:6px;border:2px dashed #e8d3c7;border-radius:14px;padding:26px;text-align:center;
  color:var(--muted);font-size:13.5px;background:rgba(255,255,255,.5);cursor:pointer;transition:.2s}
.file-drop:hover,.file-drop.over{border-color:var(--accent);background:#fff6f1}
.file-drop input{display:none}
.upload-card .btn{display:inline-flex;align-items:center;justify-content:center;margin-top:20px;
  padding:12px 26px;border-radius:12px;border:none;cursor:pointer;font-size:14.5px;color:#fff;
  background:linear-gradient(135deg,var(--accent),var(--accent2));box-shadow:0 10px 26px rgba(232,146,124,.35);
  transition:.2s}
.upload-card .btn:hover{transform:translateY(-2px)}
.upload-card .btn[disabled]{opacity:.6;cursor:not-allowed;transform:none}
.hint{margin-top:16px;font-size:12.5px;color:#b8a59a;line-height:1.9}
.result{margin-top:16px;padding:13px 16px;border-radius:12px;font-size:13.5px;display:none;line-height:1.8}
.result.ok{display:block;background:#f3faf1;border:1px solid #cfe6c6;color:#3f6b34}
.result.err{display:block;background:#fdf1ef;border:1px solid #f3cdc4;color:#a5492f}
.result a{color:#c2603f}
footer{padding:38px 0 54px;color:#b8a59a;font-size:12.5px;border-top:1px solid rgba(236,220,211,.8);
  margin-top:40px;text-align:center;line-height:2}
footer a{color:#c96a55;text-decoration:none}
.notfound{text-align:center;padding:90px 0}
.notfound h1{font-size:56px;margin:10px 0}
@media(max-width:640px){
  .row{padding:14px 16px;gap:10px;flex-direction:column;align-items:stretch}
  .row-meta{flex-direction:row;justify-content:flex-end;align-items:center}
  .article-card{padding:24px 18px 30px}
}
</style>
</head>
<body>
<div class="blob a"></div><div class="blob b"></div>
<header>
  <div class="wrap nav">
    <a class="logo" href="${BASE_URL}/"><i>暖</i> 暖屿 · 小满</a>
    <nav class="nav-right">
      <a href="${BASE_URL}/#features">功能</a>
      <a href="${BASE_URL}/#memory">记忆</a>
      <a href="${BLOG_URL}/">相关文章</a>
      <a href="${BASE_URL}/#faq">问答</a>
      <a href="https://mziran.cn/">个人主页</a>
    </nav>
  </div>
</header>
<main class="wrap">
  ${breadcrumbs.length ? `<nav class="crumbs" aria-label="面包屑">${nav}</nav>` : ''}
  ${body}
</main>
<footer>
  © ${new Date().getFullYear()} ${esc(SITE_NAME)}　|　<a href="${BASE_URL}/">官网首页</a>　|　<a href="https://mziran.cn/">个人主页</a>　|　
  <a href="https://gitee.com/menran/warm_isle" target="_blank" rel="noopener">Gitee</a>　|　
  <a href="https://github.com/Anran3366/Warm-Isle" target="_blank" rel="noopener">GitHub</a><br/>
  <a href="https://beian.miit.gov.cn/" target="_blank" rel="noopener">宁ICP备2026004264号-1</a>
</footer>
</body>
</html>`;
}

const EYE = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12Z"/><circle cx="12" cy="12" r="3"/></svg>';
const DOC = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 3.5h8L19 8.5V20a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 20V5A1.5 1.5 0 0 1 6.5 3.5Z"/><path d="M13.5 3.5V9H19"/></svg>';

/* --------------------------------- 页面 --------------------------------- */

function listPage(req, posts) {
  const rows = posts.map(p => `
    <a class="row" href="${BLOG_URL}/post/${encodeURIComponent(p.slug)}">
      <div class="row-main">
        <p class="row-title">${esc(p.title)}</p>
        <p class="row-sum">${esc(p.summary)}</p>
        <div class="chips">${p.tags.slice(0, 3).map(t => `<span class="chip">${esc(t)}</span>`).join('')}</div>
      </div>
      <div class="row-meta">
        <span class="stat" title="阅读量">${EYE}${p.views}</span>
        <span class="stat" title="阅读时长">${DOC}${readingMinutes(p.words)} 分钟</span>
        <time datetime="${fmtDate(p.date)}">${fmtDate(p.date)}</time>
      </div>
    </a>`).join('');

  const body = `
  <section class="hero">
    <span class="tag">开发手记 · 掘金连载</span>
    <h1>相关<span class="grad">文章</span></h1>
    <p class="lead">拆开讲暖屿每个子系统的技术手记：长期记忆、遗忘曲线、记忆星图、提示词工程、语音链路……所有数字都来自仓库里的真实代码。</p>
  </section>
  <div class="postlist">${rows || '<div class="row"><div class="row-main"><p class="row-sum">还没有文章。</p></div></div>'}</div>
  <div class="list-foot">
    <span>共 ${posts.length} 篇 · 持续更新</span>
    <span><a href="${BLOG_URL}/rss.xml">RSS 订阅</a></span>
  </div>`;

  const jsonLd = {
    '@context': 'https://schema.org', '@type': 'Blog',
    name: `${SITE_NAME} · 相关文章`, url: BLOG_URL + '/',
    description: '暖屿 QQ AI 陪伴机器人的开发手记连载：长期记忆、遗忘曲线、记忆星图、提示词工程等。',
    author: { '@type': 'Person', name: AUTHOR, url: 'https://mziran.cn/' },
    blogPost: posts.slice(0, 20).map(p => ({
      '@type': 'BlogPosting', headline: p.title, url: `${BLOG_URL}/post/${encodeURIComponent(p.slug)}`,
      datePublished: fmtDate(p.date),
    })),
  };
  return layout(req, {
    title: `相关文章 · 开发手记连载 | ${SITE_NAME}`,
    description: `暖屿（Warm Isle）QQ AI 陪伴机器人开发手记连载，共 ${posts.length} 篇：长期记忆与遗忘曲线、记忆星图、本地 embedding、提示词压缩、主动消息、多账号隔离、表情包与语音链路。`,
    keywords: '暖屿,Warm Isle,QQ机器人,DeepSeek,NapCat,长期记忆,遗忘曲线,记忆星图,embedding,提示词工程,掘金连载',
    canonical: BLOG_URL + '/',
    body, jsonLd,
    breadcrumbs: [{ name: '官网首页', url: BASE_URL + '/' }, { name: '相关文章', url: BLOG_URL + '/' }],
  });
}

function postPage(req, posts, p, idx) {
  const raw = fs.readFileSync(path.join(ARTICLES_DIR, p.file), 'utf8');
  const parsed = matter(raw);
  // 正文去掉第一个 H1（页面标题已经有了，避免重复）
  const bodyMd = parsed.content.replace(/^\s*#\s+[^\n]*\n?/, '').trim();
  const html = renderMarkdown(bodyMd);
  const prev = posts[idx + 1] || null; // posts 按时间倒序：idx+1 是更早一篇
  const next = posts[idx - 1] || null;
  const url = `${BLOG_URL}/post/${encodeURIComponent(p.slug)}`;
  const desc = p.summary || plainText(bodyMd, 110);

  const body = `
  <article>
    <div class="article-card">
      <h1>${esc(p.title)}</h1>
      <div class="art-meta">
        <time datetime="${fmtDate(p.date)}">${fmtDate(p.date)}</time>
        <span class="stat">${EYE}${p.views} 次阅读</span>
        <span class="stat">${DOC}约 ${readingMinutes(p.words)} 分钟</span>
        <span class="chips">${p.tags.map(t => `<span class="chip">${esc(t)}</span>`).join('')}</span>
      </div>
      <div class="md">${html}</div>
      <div class="pn">
        ${prev ? `<a href="${BLOG_URL}/post/${encodeURIComponent(prev.slug)}" rel="prev"><span class="dir">← 上一篇</span><span class="t">${esc(prev.title)}</span></a>` : '<span></span>'}
        ${next ? `<a class="next" href="${BLOG_URL}/post/${encodeURIComponent(next.slug)}" rel="next"><span class="dir">下一篇 →</span><span class="t">${esc(next.title)}</span></a>` : '<span></span>'}
      </div>
    </div>
  </article>`;

  const jsonLd = {
    '@context': 'https://schema.org', '@type': 'BlogPosting',
    headline: p.title, description: desc,
    datePublished: fmtDate(p.date), dateModified: fmtDate(p.date),
    author: { '@type': 'Person', name: AUTHOR, url: 'https://mziran.cn/' },
    publisher: { '@type': 'Organization', name: SITE_NAME },
    mainEntityOfPage: { '@type': 'WebPage', '@id': url },
    image: DEFAULT_OG_IMAGE, keywords: p.tags.join(','),
    wordCount: p.words, inLanguage: 'zh-CN',
  };
  const breadcrumbLd = {
    '@context': 'https://schema.org', '@type': 'BreadcrumbList',
    itemListElement: [
      { '@type': 'ListItem', position: 1, name: '官网首页', item: BASE_URL + '/' },
      { '@type': 'ListItem', position: 2, name: '相关文章', item: BLOG_URL + '/' },
      { '@type': 'ListItem', position: 3, name: p.title, item: url },
    ],
  };
  const extraHead = `<script type="application/ld+json">${JSON.stringify(breadcrumbLd)}</script>`;

  return layout(req, {
    title: `${p.title} | ${SITE_NAME}`,
    description: desc,
    keywords: p.tags.join(',') + ',暖屿,Warm Isle,QQ机器人',
    canonical: url,
    ogType: 'article',
    extraHead,
    body, jsonLd,
    breadcrumbs: [
      { name: '官网首页', url: BASE_URL + '/' },
      { name: '相关文章', url: BLOG_URL + '/' },
      { name: p.title, url },
    ],
  });
}

function uploadPage(req, errOrOk) {
  const body = `
  <section class="hero">
    <span class="tag">仅限管理员</span>
    <h1>上传<span class="grad">文章</span></h1>
    <p class="lead">上传 Markdown 文件（.md），系统自动解析标题、摘要、标签与发布日期。支持 YAML front-matter：<code>title / slug / date / tags / summary</code>。</p>
  </section>
  <div class="upload-card">
    <form id="upform">
      <label for="pw">管理密码</label>
      <input type="password" id="pw" autocomplete="current-password" placeholder="输入上传密码"/>
      <label for="file">Markdown 文件</label>
      <div class="file-drop" id="drop">
        点击选择或把 .md 文件拖到这里
        <input type="file" id="file" accept=".md,.markdown,text/markdown"/>
        <div id="fname" style="margin-top:6px;color:#c2603f;font-weight:600"></div>
      </div>
      <button class="btn" id="btn" type="submit">解析并发布</button>
    </form>
    <div class="result" id="result"></div>
    <p class="hint">
      · 正文第一个 <code># 一级标题</code> 会作为文章标题（可用 front-matter 覆盖）；<br/>
      · 没有写 slug 时默认用文件名，建议在 front-matter 里写英文 slug（对 SEO 更友好）；<br/>
      · 上传同名文件（相同 slug）会覆盖原文。
    </p>
  </div>
  <script>
  (function(){
    var drop=document.getElementById('drop'),file=document.getElementById('file'),
        fname=document.getElementById('fname'),btn=document.getElementById('btn'),
        result=document.getElementById('result');
    drop.addEventListener('click',function(){file.click()});
    drop.addEventListener('dragover',function(e){e.preventDefault();drop.classList.add('over')});
    drop.addEventListener('dragleave',function(){drop.classList.remove('over')});
    drop.addEventListener('drop',function(e){e.preventDefault();drop.classList.remove('over');
      if(e.dataTransfer.files.length){file.files=e.dataTransfer.files;show()}});
    file.addEventListener('change',show);
    function show(){fname.textContent=file.files.length?file.files[0].name:''}
    document.getElementById('upform').addEventListener('submit',function(e){
      e.preventDefault();
      var pw=document.getElementById('pw').value;
      if(!file.files.length){result.className='result err';result.textContent='请先选择 .md 文件';return}
      var fr=new FileReader();
      fr.onload=function(){
        btn.disabled=true;btn.textContent='发布中…';result.className='result';
        fetch('${BLOG_URL}/api/upload',{method:'POST',
          headers:{'Content-Type':'application/json'},
          body:JSON.stringify({password:pw,filename:file.files[0].name,content:fr.result})})
        .then(function(r){return r.json().then(function(j){return {status:r.status,j:j}})})
        .then(function(res){
          if(res.status===200&&res.j.ok){
            result.className='result ok';
            result.innerHTML='已发布：<a href="'+res.j.url+'">'+(res.j.title||res.j.slug)+'</a>（'+res.j.date+'）';
          }else{
            result.className='result err';result.textContent=res.j.error||('失败（'+res.status+'）');
          }
        })
        .catch(function(){result.className='result err';result.textContent='网络错误，请重试'})
        .finally(function(){btn.disabled=false;btn.textContent='解析并发布'});
      };
      fr.readAsText(file.files[0]);
    });
  })();
  </script>`;
  return layout(req, {
    title: `上传文章 | ${SITE_NAME}`,
    description: '暖屿官网文章管理入口：上传 Markdown 文档并自动解析发布。',
    canonical: BLOG_URL + '/upload',
    body,
    breadcrumbs: [{ name: '官网首页', url: BASE_URL + '/' }, { name: '相关文章', url: BLOG_URL + '/' }, { name: '上传文章', url: BLOG_URL + '/upload' }],
  });
}

function notFoundPage(req) {
  const body = `<div class="notfound"><span class="tag">404</span><h1>页面不见了</h1>
  <p class="lead" style="margin:0 auto">这篇文章可能还没写出来，或者链接不对。</p>
  <p style="margin-top:22px"><a class="btn primary" style="display:inline-flex;padding:12px 22px;border-radius:12px;color:#fff;text-decoration:none;background:linear-gradient(135deg,var(--accent),var(--accent2))" href="${BLOG_URL}/">回到文章列表</a></p></div>`;
  return layout(req, {
    title: `404 · 页面不存在 | ${SITE_NAME}`,
    description: '页面不存在', canonical: BLOG_URL + '/404', body,
    breadcrumbs: [{ name: '官网首页', url: BASE_URL + '/' }, { name: '相关文章', url: BLOG_URL + '/' }],
  });
}

/* --------------------------------- 路由 --------------------------------- */

const app = express();
app.disable('x-powered-by');
app.set('trust proxy', true);
app.use(express.json({ limit: '2mb' }));

// 基础安全响应头
app.use((req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('X-Frame-Options', 'SAMEORIGIN');
  next();
});

app.get('/blog/healthz', (req, res) => res.json({ ok: true, posts: loadArticles().length }));

app.get(['/blog', '/blog/'], (req, res) => {
  res.setHeader('Cache-Control', 'public, max-age=60');
  res.send(listPage(req, loadArticles()));
});

app.get('/blog/post/:slug', (req, res) => {
  const posts = loadArticles();
  const idx = posts.findIndex(p => p.slug === req.params.slug);
  if (idx < 0) return res.status(404).send(notFoundPage(req));
  if (countView(posts[idx].slug, req)) posts[idx].views++; // 仅真正新访客时 +1，保证显示与统计一致
  res.setHeader('Cache-Control', 'no-cache');
  res.send(postPage(req, posts, posts[idx], idx));
});

app.get('/blog/upload', (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  res.send(uploadPage(req));
});

// 登录（可选，存 cookie 后上传页可以少输一次密码）
app.post('/blog/api/login', (req, res) => {
  if (!rateLimit(req, 10, 10 * 60 * 1000)) return res.status(429).json({ error: '尝试次数过多，请 10 分钟后再试' });
  if (!passwordOk(req.body && req.body.password)) return res.status(401).json({ error: '密码不正确' });
  res.setHeader('Set-Cookie', `blog_admin=${adminToken()}; HttpOnly; SameSite=Lax; Path=/blog; Max-Age=86400`);
  res.json({ ok: true });
});

// 上传：JSON {password, filename, content}；slug 相同则覆盖
app.post('/blog/api/upload', (req, res) => {
  if (!rateLimit(req, 15, 10 * 60 * 1000)) return res.status(429).json({ error: '尝试次数过多，请 10 分钟后再试' });
  const { password, filename, content } = req.body || {};
  if (!passwordOk(password)) return res.status(401).json({ error: '密码不正确' });
  if (typeof content !== 'string' || !content.trim()) return res.status(400).json({ error: '内容为空' });
  if (content.length > 512 * 1024) return res.status(413).json({ error: '文件太大（上限 512KB）' });

  let parsed;
  try { parsed = matter(content); } catch (e) { return res.status(400).json({ error: 'front-matter 解析失败：' + e.message }); }
  const fm = parsed.data || {};
  const firstHeading = (parsed.content.match(/^#\s+(.+)\s*$/m) || [])[1];
  const title = String(fm.title || firstHeading || '').trim() || String(filename || '').replace(/\.md$/i, '');
  if (!title) return res.status(400).json({ error: '无法确定标题：请在 front-matter 写 title 或正文用 # 一级标题' });

  const posts = loadArticles();
  let slug = safeSlug(fm.slug || String(filename || '').replace(/\.md$/i, ''));
  if (!slug) slug = 'post-' + Date.now().toString(36);
  const dup = posts.find(p => p.slug === slug && p.title !== title);
  if (dup) slug = slug + '-' + Date.now().toString(36); // 同名不同文，避免误覆盖

  const name = slug.replace(/[\\/\u0000-\u001f]/g, '_') + '.md';
  fs.mkdirSync(ARTICLES_DIR, { recursive: true });
  fs.writeFileSync(path.join(ARTICLES_DIR, name), content, 'utf8');
  console.log(`[blog] 上传发布：${name}（${title}）`);
  res.json({ ok: true, slug, title, url: `${BLOG_URL}/post/${encodeURIComponent(slug)}`, date: fmtDate(new Date()) });
});

app.get('/blog/sitemap.xml', (req, res) => {
  const posts = loadArticles();
  const urls = [
    { loc: BLOG_URL + '/', lastmod: posts[0] ? fmtDate(posts[0].date) : fmtDate(new Date()), pri: '0.9' },
    ...posts.map(p => ({ loc: `${BLOG_URL}/post/${encodeURIComponent(p.slug)}`, lastmod: fmtDate(p.date), pri: '0.8' })),
  ];
  const xml = `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
${urls.map(u => `  <url><loc>${esc(u.loc)}</loc><lastmod>${u.lastmod}</lastmod><priority>${u.pri}</priority></url>`).join('\n')}
</urlset>`;
  res.type('application/xml').send(xml);
});

app.get('/blog/rss.xml', (req, res) => {
  const posts = loadArticles();
  const items = posts.map(p => `    <item>
      <title>${esc(p.title)}</title>
      <link>${BLOG_URL}/post/${encodeURIComponent(p.slug)}</link>
      <guid isPermaLink="true">${BLOG_URL}/post/${encodeURIComponent(p.slug)}</guid>
      <pubDate>${new Date(p.date).toUTCString()}</pubDate>
      <description>${esc(p.summary)}</description>
    </item>`).join('\n');
  const xml = `<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0"><channel>
    <title>${esc(SITE_NAME)} · 相关文章</title>
    <link>${BLOG_URL}/</link>
    <description>暖屿（Warm Isle）QQ AI 陪伴机器人开发手记</description>
    <language>zh-CN</language>
${items}
</channel></rss>`;
  res.type('application/xml').send(xml);
});

app.use('/blog', (req, res) => res.status(404).send(notFoundPage(req)));

// 启动
ensureDirs();
app.listen(PORT, HOST, () => {
  console.log(`[blog] 相关文章服务已启动 http://${HOST}:${PORT}/blog/（文章目录 ${ARTICLES_DIR}）`);
});
