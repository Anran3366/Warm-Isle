# 暖屿 · 小满 SaaS 化完整方案（评审稿）

> 版本：v1.0（2026-10-25）
> 状态：待评审，未开工
> 范围：多客户托管版（不含支付、不含发票）

---

## 0. 决策摘要

| 项 | 决策 |
|---|---|
| 每个客户机器人数量 | **先限制 1 个** |
| 客户账号 | 后台登录账号，由管理员手动创建；和 QQ 机器人账号是两回事 |
| 计费方式 | **按月套餐：30 天有效期 + 固定模型额度** |
| 默认套餐 | 天数由管理员填写，模型额度可配置，不自动续费 |
| 到期处理 | 停容器，账号只读，可登录查看 |
| 未用额度 | **仅套餐到期时**按剩余金额人工退款 |
| 到期后数据 | 只读保留 **30 天**，之后自动删除 |
| 邮件发件人 | 暖屿 · 小满 |
| 到期提醒 | 配置 QQ 邮箱，到期前发邮件 |
| 聊天导出 | 客户可导出自己的聊天记录（JSON/CSV） |
| 客户删除机器人后数据保留 | **立即删除，不保留、不恢复**（备份按备份周期自然过期） |
| 服务器扩容 | **暂不扩容**，先按现有 3.6G 跑 |
| NapCat 镜像 | **固定版本/摘要**，不用 latest |
| 平台表情 | 默认全部启用；新增平台表情自动启用 |
| 客户上传表情 | 客户自负版权；平台可下架 |
| 客户人设 | 每个客户独立副本，平台模板只读 |
| 客户成本 | 只看自己的；管理员看全部 |

### 容量结论（重要）

当前服务器：

```
总内存 3.6G
已用   2.2G
可用   1.45G
```

单个 NapCat 约 230MB，多一个机器人还会增加 qqbot 约 50–80MB。

**不扩容的前提下，最多再加 3 个客户机器人**，建议：

```
首批客户上限：3 个
预留 300MB 余量给峰值
超过 3 个 → 提示排队/扩容
```

---

## 1. 目标与非目标

### 目标

1. 客户用自己的账号密码登录后台
2. 客户扫码绑定自己的 QQ 机器人
3. 客户只能看到自己的数据
4. 客户可以设置自己机器人的人设
5. 客户可以启用/禁用平台表情、上传自己的表情
6. 客户可以查看自己机器人的成本和用量

### 非目标（本阶段不做）

- 在线支付、发票
- 客户自定义域名
- 客户上传知识库
- 一个客户多个机器人
- 客户端 SDK
- 自动化客服/工单

---

## 2. 现状与差距

| 现状 | 问题 | 改造 |
|---|---|---|
| 单个管理员密码 | 无法区分客户 | 多用户 + 角色 |
| 无机器人归属 | 客户可看/操作别人的 | `owner_user_id` + 403 |
| 人设全局共享 | 改一个影响全部 | 模板 + 私有副本 |
| 表情全局共享 | 同上 | 平台/私有双库 + 启用开关 |
| qqbot 挂 docker.sock | 客户可间接操作容器 | 拆 provisioner |
| 单机 SQLite | 可接受，先不动 | 维持，加备份 |
| 成本按机器人 | 客户看不到汇总 | 按客户聚合 |
| 无额度 | 模型费用不可控 | 每客户每日预算 |
| 无审计 | 不知道谁改了什么 | audit_log |

---

## 3. 总体架构

```
公网
 │
Caddy（域名 / HTTPS）
 ├── /                → qqbot:8080（多用户后台）
 ├── /home /xiaoman   → 静态页
 │
内网 ai-companion_default
 ├── qqbot              （无 docker.sock）
 ├── provisioner:8090   （只被 qqbot 调用）
 ├── docker-proxy:2375  （白名单 Docker API）
 ├── wsproxy:3002
 └── napcat-<botId>     （每个客户一个）
```

### 运行时选择

- **1 个 qqbot 进程服务所有客户**（多机器人，按库隔离）
- 每个客户一个 NapCat 容器（协议端无法共用）
- 理由：qqbot 再按客户拆容器会翻倍占用内存

### 为什么拆 provisioner

现在 qqbot 挂载 `/var/run/docker.sock`，等于宿主机 root。

客户只要能调用后台接口，就可能：

- 停掉别人的机器人
- 停掉 caddy/qqbot，导致全平台不可用
- 最坏情况挂载宿主机目录，读走所有数据

拆开后：

- qqbot 只能调 provisioner 的有限接口
- provisioner 只允许操作 `napcat-*` 且带 label 的容器
- provisioner 只连 docker-proxy，不直接碰 socket

---

## 4. 角色与权限

### 角色

| 角色 | 说明 |
|---|---|
| owner | 平台管理员（你） |
| customer | 客户 |

### 权限矩阵

| 功能 | owner | customer |
|---|---|---|
| 查看所有机器人 | ✅ | ❌ |
| 添加/删除机器人 | ✅ | ✅（限 1） |
| 人设 | 全部 | 自己的 |
| 聊天记录 | 全部 | 自己的 |
| 成本 | 全部 | 自己的 |
| 平台表情 | 管理 | 启用/禁用 |
| 私有表情 | 管理 | 上传/删除自己的 |
| 知识库 | 可改 | 只读 |
| 系统状态/容器 | ✅ | ❌ |
| 全局设置/模型 Key | ✅ | ❌ |
| 日志/备份 | ✅ | ❌ |

### 接口校验规则

每个请求：

```
session → user
X-Bot-Id → bot
if (user.role == customer && bot.owner_user_id != user.id) → 403
```

owner 跳过归属校验。

---

## 5. 数据模型

### 5.1 app_users

```sql
CREATE TABLE app_users(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  username TEXT UNIQUE NOT NULL,
  password_hash TEXT NOT NULL,
  role TEXT NOT NULL DEFAULT 'customer',   -- owner / customer
  status TEXT NOT NULL DEFAULT 'active',   -- active / disabled
  daily_budget REAL NOT NULL DEFAULT 3.0,  -- 每日模型额度（元）
  created_at TEXT
);
```

### 5.2 bot_accounts 扩展

```sql
ALTER TABLE bot_accounts ADD COLUMN owner_user_id INTEGER DEFAULT 0;
ALTER TABLE bot_accounts ADD COLUMN status TEXT DEFAULT 'active';
-- active / provisioning / expired / deleted
```

### 5.3 personas 隔离

```sql
ALTER TABLE personas ADD COLUMN scope TEXT DEFAULT 'system';   -- system / tenant
ALTER TABLE personas ADD COLUMN owner_user_id INTEGER DEFAULT 0;
ALTER TABLE personas ADD COLUMN template_id INTEGER DEFAULT 0;
```

规则：

- 平台模板：`scope=system, owner_user_id=0`，客户只读
- 客户首次开通：复制一份 `scope=tenant`
- 客户可改自己的，可恢复默认

### 5.4 emoji 双库

```sql
ALTER TABLE emoji ADD COLUMN scope TEXT DEFAULT 'system';       -- system / tenant
ALTER TABLE emoji ADD COLUMN owner_user_id INTEGER DEFAULT 0;
ALTER TABLE emoji ADD COLUMN uploaded_by INTEGER DEFAULT 0;
ALTER TABLE emoji ADD COLUMN source TEXT DEFAULT 'platform';    -- platform / upload

CREATE TABLE emoji_enabled(
  bot_id INTEGER,
  emoji_id INTEGER,
  enabled INTEGER NOT NULL DEFAULT 1,
  PRIMARY KEY(bot_id, emoji_id)
);
```

规则：

- 无记录 = 默认启用
- 平台新增表情 = 自动启用
- 客户关闭 = 写 `enabled=0`
- 客户上传 = `scope=tenant, owner=自己, uploaded_by=自己`
- 客户只能看/删自己的私有表情
- 管理员可下架任何表情

### 5.5 审计

```sql
CREATE TABLE audit_log(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER,
  action TEXT,          -- emoji.upload / emoji.disable / persona.update / bot.delete
  target TEXT,
  detail TEXT,
  created_at TEXT
);
```

### 5.6 租户用量汇总（可选）

```sql
CREATE TABLE tenant_usage(
  user_id INTEGER,
  month TEXT,
  messages INTEGER DEFAULT 0,
  tokens INTEGER DEFAULT 0,
  cost REAL DEFAULT 0,
  PRIMARY KEY(user_id, month)
);
```

---

## 6. 核心流程

### 6.1 客户首次登录

```
管理员创建客户账号（或客户注册）
  ↓
客户登录 → 只看到「添加机器人」
  ↓
点击添加 → 二维码
  ↓
扫码 → 状态变 online
  ↓
自动复制平台人设模板到该客户
  ↓
进入后台
```

### 6.2 扫码绑定

```
POST /api/bots
  → 校验：客户已有 1 个则拒绝
  → 校验：容量（内存/端口）
  → 写 bot_accounts（status=provisioning）
  → 调 provisioner 创建 napcat-<id>
  → 返回 botId

前端每 2 秒：
GET /api/bots/{id}/status
  → provisioning / waiting_scan / online / expired

二维码：
GET /api/bots/{id}/qrcode
  → 代理 provisioner 返回图片

超时 10 分钟：
  → provisioner 停容器
  → 状态 expired
  → 客户可删除重试
```

### 6.3 重新登录

```
客户点「重新登录」
  → POST /api/bots/{id}/relogin
  → provisioner 重启容器、清二维码
  → 前端重新轮询
```

### 6.4 删除机器人

```
客户点删除
  → 二次确认
  → POST /api/bots/{id}/stop
  → bot_accounts.status=deleted
  → 7 天后定时任务调用 provisioner purge
```

### 6.5 表情使用

```
EmojiPicker 候选：
  scope=system 且 (无记录 或 enabled=1)
  OR scope=tenant 且 owner_user_id=当前客户
```

### 6.6 成本查看

```
GET /api/usage/summary
  → 当前客户所有机器人的今日/本月汇总
GET /api/usage/daily?days=30
  → 每日曲线
GET /api/usage/quota
  → 每日额度、已用比例
```

额度检查在聊天前：

```
今天已花 >= daily_budget → 返回额度提示，不调模型
```

---

## 7. 后端改造清单

| 模块 | 改动 |
|---|---|
| AuthController | 用户名+密码登录，BCrypt，返回角色 |
| AuthInterceptor | session 绑定 user_id/role |
| 新增 TenantService | 客户、机器人归属、额度 |
| BotContextFilter | 增加归属校验，403 |
| BotController | 创建/删除/重登/二维码/状态 |
| AccountService | 删除 docker 调用，改走 ProvisionerClient |
| PersonaService | 模板复制、按 owner 过滤 |
| EmojiStore/EmojiPicker | scope + enabled + owner 过滤 |
| EmojiController | 上传写 owner/uploaded_by，列表分 scope |
| UsageController | 客户维度汇总 |
| 新增 AuditService | 记录关键操作 |
| 新增 CleanupJob | 过期 provisioning 回收、失败容器清理 |

### 新增接口

```
POST   /api/auth/login
POST   /api/auth/logout
GET    /api/auth/me

GET    /api/bots
POST   /api/bots
GET    /api/bots/{id}/status
GET    /api/bots/{id}/qrcode
POST   /api/bots/{id}/relogin
POST   /api/bots/{id}/stop
DELETE /api/bots/{id}

GET    /api/personas
POST   /api/personas
PUT    /api/personas/{id}
POST   /api/personas/{id}/activate
POST   /api/personas/{id}/reset

GET    /api/emoji?scope=system|mine
POST   /api/emoji
PUT    /api/emoji/{id}/enabled
DELETE /api/emoji/{id}

GET    /api/usage/summary
GET    /api/usage/daily
GET    /api/usage/quota
```

---

## 8. 前端改造清单

### 登录页

- 用户名 + 密码
- 错误提示区分「账号不存在/密码错误/已禁用」

### 菜单

| 菜单 | 客户 |
|---|---|
| 仪表盘 | 自己的 |
| 机器人账号 | 自己的（1 个） |
| 人设 | 自己的 |
| 聊天记录 | 自己的 |
| 成本 | 自己的 |
| 表情包 | 平台（开关）+ 我的 |
| 关系/心情 | 自己的 |
| 记忆 | 自己的 |
| 知识库 | 只读 |
| 系统状态 | 隐藏 |
| 设置 | 仅个人偏好 |
| 日志/备份 | 隐藏 |

### 页面

**机器人页**

- 未绑定：添加按钮 + 二维码弹窗 + 状态提示
- 已绑定：在线状态、重新登录、删除

**表情页**

- Tab「平台表情」：网格 + 开关 + 全选/全不选
- Tab「我的表情」：上传、编辑标签、删除
- 每条显示上传人、上传时间

**成本页**

- 今日/本月卡片
- 30 天曲线
- 额度进度条
- 超额度提示

**人设页**

- 显示来源「平台模板 / 我的」
- 恢复默认按钮

---

## 9. Provisioner 设计（摘要）

详细版见单独文档，要点：

### 组件

```
qqbot → provisioner → docker-proxy → Docker
```

### 接口

```
GET  /health
GET  /capacity
POST /bots
GET  /bots/{id}/status
GET  /bots/{id}/qrcode
POST /bots/{id}/relogin
POST /bots/{id}/stop
DELETE /bots/{id}?purge=1
```

### 安全

- 不对外暴露端口
- qqbot 调用带 HMAC 签名 + 时间戳
- 只操作 `napcat-*` 且带 `qqbot.managed=true` label 的容器
- 容器禁止 privileged，cap_drop ALL
- 只挂载该机器人自己的 config/cache
- docker-proxy 只放行 create/start/stop/inspect/logs/remove

### 目录

```
/data/napcat-accounts/<botId>/config
/data/napcat-accounts/<botId>/cache
```

### 端口

```
wsPort = 30000 + botId*2
uiPort = 30000 + botId*2 + 1
仅 127.0.0.1
```

---

## 10. NapCat 镜像为什么要固定版本

Docker 镜像有 tag，比如：

```
mlikiowa/napcat-docker:latest
```

`latest` 是“最新版”的别名，会变。

问题：

- 今天拉的是 4.18.41
- 下周重启，可能拉到 4.19.0
- 新版本可能改登录流程、配置格式、接口字段
- 结果：昨天好好的，重启后登录失败

固定版本就是写死：

```
mlikiowa/napcat-docker:v4.18.41
```

更稳的是固定摘要（digest）：

```
mlikiowa/napcat-docker@sha256:b101b896...
```

当前线上正是这个摘要，建议写进配置。

以后升级流程：

1. 手动拉新版本
2. 测试登录、收发、语音
3. 确认没问题再改配置
4. 重启

**好处**：可控、可回滚，不会“莫名其妙坏了”。

---

## 11. 容量与资源

### 当前

```
总内存 3.6G
已用   2.2G
可用   1.45G
```

### 单个客户新增占用

```
NapCat        ~230MB
qqbot 增量     ~50-80MB
合计          ~300MB
```

### 结论

- 首批最多 **3 个客户**
- 每个客户 1 个机器人
- 预留 300MB 应对峰值
- 超过后提示“暂满”，或后续扩容

### 开通前检查

```
可用内存 > 400MB
可用端口 > 2
当前客户数 < 3
```

---

## 12. 安全设计

| 项 | 措施 |
|---|---|
| 密码 | BCrypt，登录限流 5 次/分钟/IP |
| 会话 | HttpOnly Cookie 或 Bearer，7 天过期 |
| 越权 | 每个接口校验 bot 归属 |
| Docker | qqbot 不再挂 socket；provisioner 走白名单代理 |
| 容器 | 非 privileged、cap_drop、内存限制 |
| 密钥 | 只存服务端 env，不下发前端 |
| 上传 | 图片类型/大小校验，imageguard 检查 |
| 审计 | 关键操作写 audit_log |
| 备份 | 每日备份，保留 7 天 |

---

## 13. 合规

1. 隐私说明：补充「客户上传图片版权由客户负责」
2. 用户协议：禁止转售、禁止违法内容、服务可中止
3. AI 生成标识：已有
4. 未成年人：不面向未成年人
5. QQ 协议风险：付费服务前评估，账号封禁会影响客户
6. 商标：「暖屿 · 小满」商用前查 9/42 类

---

## 14. 实施阶段

| 阶段 | 内容 | 工期 | 验收 |
|---|---|---|---|
| 1 | app_users + 登录 + 角色 | 2 天 | 管理员/客户能分别登录 |
| 2 | 机器人归属 + 403 | 3 天 | 客户改 botId 返回 403 |
| 3 | 人设隔离 | 2 天 | 两个客户人设互不影响 |
| 4 | 成本/用量页 | 2 天 | 客户只看到自己的 |
| 5 | 表情双库 + 开关 | 4 天 | 客户可启停平台表情、上传私有 |
| 6 | provisioner + 扫码开通 | 5 天 | 客户能自己扫码绑定 |
| 7 | 容量 + 额度 + 回收 | 2 天 | 超限被拒绝，10 分钟回收 |
| 8 | 菜单裁剪 + 联调 | 3 天 | 客户看不到管理员功能 |

合计约 **3 周**。

---

## 15. 风险清单

| 风险 | 影响 | 应对 |
|---|---|---|
| 服务器内存不足 | 新客户开通失败/整机 OOM | 限 3 个，监控，后续扩容 |
| QQ 账号被封 | 客户服务中断 | 提前告知，协议免责，可退款 |
| 模型费用超支 | 你亏钱 | 每客户每日额度，超额停 |
| 客户上传侵权图 | 平台被投诉 | 协议约定客户自负，管理员可下架 |
| Docker 越权 | 数据泄露 | provisioner + 白名单代理 |
| 客户数据泄露 | 信任崩塌 | 归属校验 + 审计 + 加密备份 |
| NapCat 升级破坏 | 登录失败 | 固定镜像摘要 |

---

## 16. 待确认

1. 客户账号是你手动创建，还是开放注册？
2. 套餐价格与每日额度定多少？
3. 客户删除机器人后 7 天，是否要邮件/站内通知？
4. 是否保留「客户导出自己数据」功能？
5. 是否需要客户微信/QQ 联系方式字段？

---

## 17. 上线检查清单

- [ ] 客户 A 无法访问客户 B 的机器人
- [ ] 客户改 X-Bot-Id 返回 403
- [ ] 客户看不到系统状态/容器/日志
- [ ] 平台表情关闭后机器人不再发
- [ ] 客户私有表情其他客户不可见
- [ ] 新平台表情默认启用
- [ ] 客户人设修改不影响别人
- [ ] 扫码 10 分钟不扫自动回收
- [ ] 删除机器人 7 天后目录被清理
- [ ] 额度用尽后不调模型
- [ ] qqbot 容器内没有 docker.sock
- [ ] provisioner 无法被公网访问
- [ ] 备份可恢复
- [ ] 隐私说明包含客户上传版权条款
---

## 18. 评审补充（2026-10-25）

### 18.1 客户账号 ≠ 机器人账号

两个完全不同的东西：

| | 客户账号 | 机器人账号 |
|---|---|---|
| 是什么 | 登录后台的用户名/密码 | 一个真实 QQ 号 |
| 存哪 | `app_users` | `bot_accounts` + NapCat 容器 |
| 谁创建 | 管理员后台创建 | 客户扫码绑定 |
| 数量 | 一个客户一个 | 一个客户先绑一个 |
| 用途 | 看数据、改人设、管表情 | 在 QQ 上聊天 |

流程：

```
管理员创建客户账号（用户名/密码）
  ↓
客户登录后台
  ↓
客户扫码绑定自己的 QQ（机器人账号）
  ↓
两个账号关联：bot_accounts.owner_user_id = app_users.id
```

客户不需要知道服务器、容器、数据库。

### 18.2 模型额度后台配置

- 管理员在「客户管理」里给每个客户设每日额度
- 字段：`app_users.daily_budget`
- 默认 3 元/天，可改
- 客户在成本页能看到：额度、已用、剩余
- 超额后：不调模型，返回提示；管理员可临时提高

建议后台显示：

```
客户 A   今日已用 1.2 / 3.0 元   本月 18.6 元
客户 B   今日已用 0.4 / 5.0 元   本月 6.2 元
```

### 18.3 删除机器人保留 7 天是什么意思

指**数据**，不是容器。

客户点删除后：

```
1. 立即：停止容器，客户后台看不到这个机器人
2. 数据仍留在服务器：
   - bots/<id>.db
   - data/napcat-accounts/<id>/
3. 7 天内：管理员可以恢复（重新启动容器 + 关联客户）
4. 7 天后：定时任务物理删除数据库和目录
```

客户侧：

- 删除后**不能**自己恢复
- 需要恢复要联系管理员

如果你想给客户「回收站」功能，也可以做，但会增加复杂度。当前方案是**管理员可恢复，客户不可**。

### 18.4 客户导出聊天记录

新增：

```
GET /api/export/messages?format=json|csv
```

规则：

- 只能导出自己机器人的记录
- 字段：时间、角色（用户/机器人）、类型、内容
- 不包含其他客户数据
- 导出文件带客户标识，便于审计

前端：

- 聊天记录页加「导出」按钮
- 选择时间范围
- 下载 JSON 或 CSV

隐私说明里补一句：

> 你可以随时导出自己的聊天记录。

### 18.5 容量处理

不设死“3 个客户”，改成**按实际内存判断**：

```
开通前检查：
  可用内存 >= 400MB
  可用端口 >= 2
  当前客户数 < 配置上限（默认 10）
不满足 → 返回“暂时无法开通，请联系管理员”
```

这样不会因为写死数字导致能开却开不了，也不会把服务器撑爆。
---

## 19. 按月套餐与有效期（2026-10-25 追加）

### 19.1 配置方式

管理员新增客户时填写：

```
用户名：customer_a
密码：******
QQ 邮箱：customer@qq.com
套餐天数：30
模型额度：10 元
```

系统生成：

```
生效时间：创建时刻
到期时间：创建时刻 + 填写天数
本期额度：10 元
```

“token 10 元”按**模型费用**计算，不是 token 数量：

```
10 元 ≈ 多少 token 取决于模型价格
后台显示：已用 3.2 元 / 10 元
```

### 19.2 数据结构

`app_users` 增加：

```sql
ALTER TABLE app_users ADD COLUMN plan_name TEXT DEFAULT 'monthly';
ALTER TABLE app_users ADD COLUMN period_start TEXT;
ALTER TABLE app_users ADD COLUMN period_end TEXT;
ALTER TABLE app_users ADD COLUMN period_budget REAL DEFAULT 10.0;
```

新增套餐历史表：

```sql
CREATE TABLE subscriptions(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL,
  start_at TEXT NOT NULL,
  end_at TEXT NOT NULL,
  budget REAL NOT NULL,          -- 本期模型额度（元）
  used REAL DEFAULT 0,           -- 本期已用（元）
  status TEXT DEFAULT 'active',  -- active / expired / exhausted
  created_by INTEGER,
  created_at TEXT
);
```

### 19.3 用量计算

- 客户每笔模型调用仍记在机器人库 `usage`
- 汇总时按 `subscriptions.start_at ~ end_at` 过滤
- 不按自然月，按客户的 30 天周期
- 中途续费：新周期从旧周期结束时间开始（不重叠）

### 19.4 到期行为

建议：

```
到期前 3 天：后台提醒 + 可给客户发一条 QQ 提醒
到期当天：停止该客户所有机器人容器
到期后：客户仍能登录看历史，但不能聊天
续费后：自动重启容器
```

不自动扣费、不自动续期，避免纠纷。

### 19.5 额度用尽行为

```
本期已用 >= 10 元
  → 停止调用模型
  → 机器人仍在线，但回复统一为“我这会儿有点卡，等下再回你哈”
  → 后台给管理员提醒
  → 客户成本页显示“额度已用完，请联系管理员续费”
```

不建议直接停容器，避免用户以为“机器人坏了”。

### 19.6 管理员后台

新增「客户管理」页：

| 列 | 内容 |
|---|---|
| 客户 | 用户名 |
| 状态 | 正常 / 即将到期 / 已到期 / 额度用尽 |
| 到期时间 | 2026-11-24 |
| 剩余天数 | 12 天 |
| 本期额度 | 10 元 |
| 已用 | 3.2 元 |
| 操作 | 续费 30 天 / 调整额度 / 停用 / 删除 |

操作：

- **续费 30 天**：`period_end = max(now, period_end) + 30d`，额度重置为设定值
- **调整额度**：只改本期 `budget`
- **停用**：禁止登录，停容器
- **删除**：删账号与全部数据（不可恢复）

### 19.7 客户侧显示

```
套餐：30 天
到期：2026-11-24（还剩 12 天）
额度：10 元
已用：3.2 元（32%）
```

到期或额度用尽时，页面顶部显示提示。

### 19.8 待确认

1. 10 元额度**用不完是否结转到下期**？（建议不结转）
2. 到期后是**停容器**，还是仅停止模型回复？（建议停容器）
3. 续费时长是否固定 30 天，还是可选 30/90/365？
4. 到期前是否自动给客户发 QQ 提醒？
---

## 20. 套餐、到期、退款与邮件提醒（最终口径，2026-10-25）

> 本节与第 19 节冲突时，以本节为准。

### 20.1 账号字段

```sql
ALTER TABLE app_users ADD COLUMN email TEXT;              -- QQ 邮箱
ALTER TABLE app_users ADD COLUMN period_start TEXT;
ALTER TABLE app_users ADD COLUMN period_end TEXT;
ALTER TABLE app_users ADD COLUMN period_budget REAL DEFAULT 10.0;
ALTER TABLE app_users ADD COLUMN period_used REAL DEFAULT 0;
ALTER TABLE app_users ADD COLUMN status TEXT DEFAULT 'active';
-- active / expired / disabled
```

套餐历史：

```sql
CREATE TABLE subscriptions(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL,
  start_at TEXT NOT NULL,
  end_at TEXT NOT NULL,
  budget REAL NOT NULL,
  used REAL DEFAULT 0,
  duration_days INTEGER NOT NULL,
  status TEXT DEFAULT 'active',   -- active / expired / refunded
  created_at TEXT
);
```

退款记录：

```sql
CREATE TABLE refunds(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER,
  subscription_id INTEGER,
  amount REAL NOT NULL,          -- 退款金额
  remaining REAL NOT NULL,       -- 到期时剩余额度
  note TEXT,
  created_by INTEGER,
  created_at TEXT
);
```

### 20.2 新增客户

管理员填写：

```
用户名
密码
QQ 邮箱
套餐天数（任意正整数）
模型额度（元）
```

系统：

```
period_start = now
period_end   = now + 天数
period_budget = 填写额度
period_used = 0
```

### 20.3 续费

管理员直接填天数：

```
续费天数：15 / 30 / 90 ...
```

计算：

```
新到期 = max(现在, 原到期) + 天数
新周期额度 = 新填写的额度
已用 = 0
```

续费后：

- 账号状态恢复 active
- 容器自动重启
- 客户可以继续聊

### 20.4 到期后的行为（重要）

**不做只停模型，也不做直接停用账号。**

到期后：

| 能力 | 是否可用 |
|---|---|
| 登录后台 | ✅ |
| 查看聊天记录 | ✅ |
| 导出聊天记录 | ✅ |
| 查看成本/额度 | ✅ |
| 修改人设 | ❌ |
| 修改表情 | ❌ |
| 绑定/重登机器人 | ❌ |
| 机器人收发消息 | ❌ |

同时：

- 停止该客户所有机器人容器
- 接口层统一返回 403 `SUBSCRIPTION_EXPIRED`
- 前端进入只读模式，顶部提示「套餐已到期，续费后恢复」

### 20.5 未用额度退款

到期时：

```
剩余额度 = period_budget - period_used
```

处理：

1. 系统在到期时生成一条「待退款」记录
2. 管理员线下退款（微信/支付宝）
3. 后台点「标记已退款」，填写金额和备注
4. 不自动打款（本阶段无支付系统）

规则：

- 只退**未使用**的模型额度
- 已用部分不退
- 退款记录永久保留
- 客户可在成本页看到「本期剩余额度」和「退款状态」

### 20.6 邮件提醒

配置：

```
SMTP_HOST=smtp.qq.com
SMTP_PORT=465
SMTP_USER=你的QQ邮箱
SMTP_PASS=QQ邮箱授权码
```

提醒时间：

| 时间 | 内容 |
|---|---|
| 到期前 7 天 | 第一次提醒 |
| 到期前 3 天 | 第二次提醒 |
| 到期前 1 天 | 最后一次提醒 |
| 到期当天 | 已到期通知 |

邮件内容：

```
标题：暖屿 · 小满套餐即将到期（还剩 3 天）

你好，你的暖屿 · 小满套餐将于 2026-11-24 到期。
本期额度 10 元，已用 3.2 元，剩余 6.8 元。
到期后机器人会暂停，后台仍可登录查看。
如需续费，请联系管理员。
```

实现：

- `@Scheduled` 每天 10:00 扫描
- 记录 `reminder_log(user_id, type, sent_at)` 防重复
- 发送失败重试 1 次，仍失败则记录

### 20.7 管理员客户管理页

| 列 | 内容 |
|---|---|
| 客户 | 用户名 |
| 邮箱 | QQ 邮箱 |
| 状态 | 正常 / 即将到期 / 已到期 / 已停用 |
| 到期 | 2026-11-24 |
| 剩余天数 | 12 |
| 额度 | 已用 3.2 / 10 元 |
| 退款 | 待退款 6.8 元 / 已退款 |
| 操作 | 续费 / 调额度 / 停用 / 删除 / 标记退款 |

### 20.8 待确认

1. 退款是退「剩余额度」，还是按剩余天数比例退？
2. 到期后是否需要保留 7 天再删数据？（当前：不删，只读）
3. 邮件发件人用什么名称？「暖屿 · 小满」还是「小满」？
---

## 21. 最终口径补充（2026-10-25）

### 21.1 退款只发生在「时间到期」

```
套餐到期
  ├── 有剩余额度 → 生成待退款记录 → 管理员线下退款
  └── 额度已用完 → 没有可退金额
```

以下情况**不退款**：

- 额度提前用完（服务仍保留到到期日，只是不再调模型）
- 客户提前删除机器人
- 客户主动放弃使用

退款金额：

```
剩余额度 = 本期额度 - 本期已用
```

只退未使用的模型额度，已用部分不退。

### 21.2 到期后数据保留 30 天

```
到期当天
  → 停容器，账号进入只读

到期后 0–30 天
  → 客户可登录、查看、导出聊天记录
  → 不能聊天、不能改配置

第 30 天
  → 定时任务物理删除：
     - bots/<botId>.db
     - data/napcat-accounts/<botId>/
     - 相关订阅与画像数据
```

删除前 7 天（到期第 23 天）给客户发一封邮件提醒：

```
你的暖屿 · 小满数据将在 7 天后删除，如需保留请尽快导出。
```

### 21.3 邮件发件人

```
发件人名称：暖屿 · 小满
发件邮箱：配置的 QQ 邮箱
标题示例：【暖屿 · 小满】套餐即将到期
```

所有提醒邮件统一用「暖屿 · 小满」，不用「小满」。
---

## 22. 商务与账号口径（2026-10-25 最终）

### 22.1 套餐价格的作用

系统**不靠价格运行**。真正控制服务的是：

```
套餐天数  → 什么时候到期
模型额度  → 能用多少模型
```

价格只是**记录和统计**用：

| 用途 | 是否必需 |
|---|---|
| 记录这单卖了多少钱 | 可选 |
| 统计月收入 | 可选 |
| 退款时参考 | 可选 |
| 自动扣费 | ❌ 不做 |
| 自动续费 | ❌ 不做 |

所以：

- 套餐价格字段可以选填
- 不填不影响开通
- 线下收款，后台只记「已收款/金额/备注」

### 22.2 支付方式

- 线下收款（微信/支付宝转账）
- 系统不接支付网关
- 后台只记录：金额、收款时间、备注
- 退款也线下操作，后台标记

### 22.3 客户注册

- 不开放注册
- 只有管理员能创建客户账号
- 客户拿到账号密码后登录

### 22.4 容量

- 不设固定客户数上限
- 开通前只做实时检查：可用内存 ≥ 400MB
- 不够就提示“暂时无法开通”
---

## 23. 客户侧费用计算（加价 50%）

### 23.1 规则

内部记录真实模型费用；客户看到的费用按 **1.5 倍**计算：

```
客户可见费用 = 真实费用 × 1.5
```

例：

```
真实费用 0.1000 元
客户可见 0.1500 元
```

### 23.2 存储

`usage` 表保留真实费用：

```
cost          -- 真实费用，内部统计用
```

客户侧不直接读 `cost`，由接口计算：

```
billed = round(cost * 1.5, 4)
```

### 23.3 额度扣减

额度按**客户可见费用**扣：

```
本期已用 += billed
```

例：

```
额度 10 元
真实花费 0.1 元 → 扣 0.15 元
额度剩 9.85 元
```

这样客户看到“已用”和额度能对上。

### 23.4 展示

客户成本页：

```
今日：真实消耗折算后 0.15 元
本月：3.20 元
额度：10 元
剩余：6.80 元
```

管理员后台可以同时看到：

```
真实费用：2.13 元
客户计费：3.20 元
毛利：1.07 元
```

### 23.5 配置

倍率是**全局配置**，所有客户统一，默认 1.5：

```
BILLING_MARKUP=1.5
```

以后可调成 1.2 / 2.0，不影响历史记录；不按客户单独设置。

### 23.6 退款

退款按客户计费口径：

```
剩余额度 = 本期额度 - 本期已用（计费口径）
```

### 23.7 最终口径

1. 倍率全局统一，默认 1.5，可配置
2. 客户页面**不显示“服务费/加价”字样**，只显示总费用和已用额度
3. 管理员后台可看到真实费用、计费金额与差额

