# 未完成事项（给下一个 AI / 开发者）

更新时间：2026-11-17 13:20（记忆自进化 v3 已上线；开源快照待同步）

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
- [x] GitHub 开源镜像同步流程（2026-11-05 已通过 Gitee「仓库镜像 Push」自动同步，本地不直连 GitHub）
- [ ] Gitee `main` 分支保护
- [ ] 语音 4 小时冷却可配（目前硬编码在 `ChatVoiceReplier`，后台只能配每日上限）
- [ ] `qqbot-autodeploy.timer` 恢复或废弃决策（2026-11-06 复核仍为 inactive，当前依赖手动部署）

### 2.3 记忆系统 v2（P1–P3 已上线，详见 docs/memory-design.md §11）

已完成：memories/episodes 表、facts 迁移与双写、检索注入、00:05 夜间整理、主动回忆接入主动消息、
记忆强度（连续遗忘曲线 / 复习回满 / 生日钉住）、记忆星图（三旋臂 + 全部用户）、语义向量召回
（2026-11-04，`imageguard /embed` + `MemoryVectorService`，与关键词融合）。
剩余：

- [ ] P4：知识库上传用途新增「设定」→ 写入 `memories(type=world)`
- [x] P5：向量检索（2026-11-04 已上线；`EmbeddingClient` 强制 HTTP/1.1，每 10 分钟对账补向量，cos<0.45 视为噪声）
- [ ] facts 停写（双写已满一周，**评估窗口 2026-11-04 已到，等所有者决定**；停写前确认回滚方案）
- [ ] 后台记忆管理页（列表/编辑/删除/「这个别记」）——星图页 `/memory/star` 已有，memories 的列表/编辑仍只有 API
- [x] 免打扰时段已改为 `00:30–07:00`（2026-10-28，所有者操作）
- [x] 可行动性阈值校准：2026-10-28 已从 0.7 下调到 0.65（宁可多问一句），继续观察误报
- [ ] 主动回忆真实链路验收：让用户说一句「加班到十点」（或类似高情绪事件），等夜间整理打出 ≥0.65 的 follow_up，次日 21:30 前后应收到关心
- [ ] `world` 类型目前没有写入来源，等 P4 才有用
- [ ] 记忆块收敛后的副作用观察：语义召回更容易带出旧负面事件（已用旧事降权 + 不翻旧账规则缓解，仍需线上跟踪）

### 2.4 已知问题

- [ ] NapCat 偶尔掉线后需要扫码；看门狗只能发二维码邮件，不能自动扫码
- [ ] SnowLuma 为截图扫码，稳定性依赖远程桌面
- [ ] 内存偏紧（imageguard 约 1.2G）

## 2.4 插件 imports v4 后续（2026-11-18）

已完成：imports 上传/解析/提取/审核/应用；按 QQ 人设绑定；DeepSeek 导入插件；后台导入记录。

还没做：

- [ ] 用户网站上传（服务层已按 API-first 设计，登录/配额/审核队列待做）
- [ ] 多角色候选选择、多文件批量导入
- [ ] 导入记录删除/保留期清理
- [ ] 导入 prompt 的安装时注入扫描（主 prompt 已扫，imports prompt 待补）
- [ ] 角色卡 PNG/JSON 解析
- [ ] 导入事实的回滚/撤销

## 2.4 插件框架 v3 后续（2026-11-18）

已完成：config 自动表单、每插件独立 SQLite 建表、数据列表/详情、schedules 定时、生成后 save 映射、周报插件。

还没做：

- [ ] `tools` + 模型 tool calling（现在只支持 intent 路由与定时）
- [ ] `context` / `turn` 钩子（外部记忆注入/写回）
- [ ] 表结构迁移（加列/改索引）；第一版只建表
- [ ] 群聊 / 朋友圈（`target=dm` 之外）
- [ ] 数据导出、保留期自动清理
- [ ] hosted/local 的存储 Hook API
- [ ] 插件开发手册 v3 示例工程

## 2.5 记忆自进化后续（2026-11-17）

已完成并上线：L0 常驻画像、四路召回、每日反思、记忆巩固、成长档案、表达方式、人物档案、观测台、星图证据/矛盾边。

还没做：

- [ ] 插件契约 `memory.enrich` / `memory.audit`（新增 `memory.read` 权限，只给脱敏 recall_slice）
- [ ] 外部记忆适配器（mem0 / MemOS）作为 hosted/local 插件
- [ ] 人格包 / 表达包 / 记忆导入器（麦麦 / SillyTavern / 旧暖屿）
- [ ] 观测台支持手工补记、删除单条事件
- [ ] 反思质量评估：回放 100 段对话，统计洞察采纳率与误报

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
