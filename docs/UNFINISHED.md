# 未完成事项（给下一个 AI / 开发者）

更新时间：2026-10-28（记忆 v2 P1–P3 已上线）

> 先读：`AGENTS.md` → `docs/HANDOFF.md` → `docs/STATUS.md` → 本文件。
>
> 当前主分支 `main` 是生产分支；SaaS 开发在 `feat/saas`，**没有合并**。

## 1. 当前线上是什么

- 机器人：NapCat / SnowLuma 两种接入方式
- 后台：`bot.mziran.cn`
- 官网：`web.mziran.cn`
- 个人主页：`mziran.cn`
- 备案：宁ICP备2026004264号-1

## 2. 没做完的事

### 2.1 SaaS 化（分支 feat/saas）

后端已做了一部分，前端和联调没做：

- [x] 多用户登录、客户管理
- [x] 机器人归属、403
- [x] 人设隔离
- [x] 成本额度、1.5 倍计费
- [x] 表情双库
- [x] provisioner 骨架、创建/状态/停止/删除/二维码
- [x] 到期只读、自动下线
- [ ] 客户扫码开通页面（前端）
- [ ] 开通状态轮询（provisioning / waiting_scan / online / expired）
- [ ] 客户菜单裁剪（隐藏系统状态、日志、备份、全局设置）
- [ ] 成本页套餐额度卡片
- [ ] 表情页「平台 / 我的」两个 Tab
- [ ] 到期前 7 天真实发邮件（现在只写 `reminder_log` + 日志）
- [ ] 到期 30 天清理的端到端验证
- [ ] 合并 main 后的 SnowLuma + SaaS 创建流程联调

入口：`docs/saas-plan.md`、`docs/saas-status.md`（在 feat/saas 分支）。

### 2.2 基础设施

- [ ] 每日备份 cron（命令在 `docs/runbook.md`）
- [ ] NapCat 镜像钉到 digest（`NAPCAT_IMAGE`）
- [ ] GitHub 开源镜像同步流程（Gitee 手动 push 后同步）
- [ ] Gitee `main` 分支保护

### 2.3 记忆系统 v2（P1–P3 已上线，详见 docs/memory-design.md §11）

已完成：memories/episodes 表、facts 迁移与双写、检索注入、00:05 夜间整理、主动回忆接入主动消息。
剩余：

- [ ] P4：知识库上传用途新增「设定」→ 写入 `memories(type=world)`
- [ ] P5：向量检索（可选，先看关键词召回够不够）
- [ ] facts 停写（双写一周后，最早 2026-11-04 评估；停写前确认回滚方案）
- [ ] 后台记忆管理页（列表/编辑/删除/「这个别记」），现在只有 `/api/memories*`
- [x] 免打扰时段已改为 `00:30–07:00`（2026-10-28，所有者操作）
- [x] 可行动性阈值校准：2026-10-28 已从 0.7 下调到 0.65（宁可多问一句），继续观察误报
- [ ] 主动回忆真实链路验收：让用户说一句「加班到十点」（或类似高情绪事件），等夜间整理打出 ≥0.65 的 follow_up，次日 21:30 前后应收到关心
- [ ] `world` 类型目前没有写入来源，等 P4 才有用

### 2.4 已知问题

- [ ] NapCat 偶尔掉线后需要扫码；看门狗只能发二维码邮件，不能自动扫码
- [ ] SnowLuma 为截图扫码，稳定性依赖远程桌面
- [ ] 内存偏紧（imageguard 约 1.2G）

## 3. 域名与备案（2026-10-27 已上线）

| 域名 | 用途 |
|---|---|
| `mziran.cn` | 个人主页 |
| `web.mziran.cn` | 暖屿·小满官网 |
| `bot.mziran.cn` | 管理后台 |

备案号：**宁ICP备2026004264号-1**

要求：三个站点页脚都必须展示备案号，并链接到 `https://beian.miit.gov.cn/`。

## 4. 接手建议

1. 先跑 `mvn test` 和 `npm run build`
2. 从 `feat/saas` 的客户扫码前端开始
3. 每步提交并更新 `CHANGELOG.md`
4. 不要自动 push 开源仓（见 `docs/open-source-policy.md`）
