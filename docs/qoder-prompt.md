# 给 Qoder 的前端开发任务书

## 背景

这是一个 **QQ 陪聊机器人** 的本地管理后台。后端是 Java（Spring Boot），前端是 Vue 3。后台只在内网使用，单用户，密码登录。

- 目标用户：项目所有者本人（一个人）
- 使用场景：每天打开看看机器人状态、调人设、改记忆、传表情包
- 视觉风格：**温暖、柔和、有人情味**，不要冷冰冰的运维控制台。主色建议暖灰/米白底，强调色用一个柔和的暖色（如 #E8927C 或类似）

## 你的任务

仓库里的 `web/` 已经搭好**基建**，但**页面内容全部是占位**，需要你实现：

### 已就绪（不要重写）

| 文件 | 作用 |
|---|---|
| `src/main.ts` | 应用入口、Element Plus、图标、主题 |
| `src/router/index.ts` | 9 条路由（含登录守卫），**不要改路径** |
| `src/layouts/MainLayout.vue` | 侧栏 + 顶栏布局骨架 |
| `src/api/client.ts` | 统一请求封装 + Mock 开关 |
| `src/api/types.ts` | 全部接口类型，**字段名以它为准** |
| `src/mock/index.ts` | 覆盖所有接口的 Mock 数据 |
| `src/styles/theme.css` | 颜色/圆角/阴影变量 |
| `vite.config.ts` / `tsconfig.json` / `package.json` | 构建配置，勿改 `base` 与代理 |

### 待你实现

`src/views/` 下除 `LoginView.vue`（已可登录）之外的 8 个页面都是占位组件：

```
DashboardView / PersonaView / MemoryView / EmojiView
VoiceView / PushView / SettingsView / LogsView
```

每个占位文件里都写了 TODO 和接口指引。你的工作就是**把这 8 个页面实现出来**，并统一视觉。

### 必须完成

1. **视觉统一**：定义一套配色（CSS 变量）、字体层级、圆角与阴影规范，全局一致
2. **布局**：左侧导航 + 顶栏（显示机器人状态、当前人设、今日花费）+ 内容区
3. **9 个页面**按 `docs/api-contract.md` 的接口全部接上（先用 Mock，`VITE_USE_MOCK=true`）
4. **状态处理**：加载骨架屏、空状态（带插画或图标 + 引导文案）、错误提示（可重试）
5. **响应式**：≥1280 桌面为主，≥768 平板可用；手机不强制
6. **仪表盘**用 ECharts 画“近 7 天花费/消息量”折线图
7. **记忆页**：事实卡按类别分组（标签页或侧栏），支持搜索、编辑、删除、状态标记
8. **人设页**：Markdown 编辑 + 实时预览；切换人设；展示 `prompt/preview` 的分段 token 占比
9. **表情包页**：网格展示、上传拖拽、标签编辑、试发按钮
10. `npm run build` 必须通过，产物体积 < 2MB（gzip 后）

### 绝对不要做

- ❌ 不要修改 `src/`、`docs/`、`pom.xml`、`PLAN.md`
- ❌ 不要改接口路径与字段名（以 `docs/api-contract.md` 和 `web/src/api/types.ts` 为准）
- ❌ 不要引入新的 UI 框架（只用 Element Plus + 自定义 CSS）
- ❌ 不要改 `vite.config.ts` 的 `base`（必须是 `./`）和 `/api` 代理
- ❌ 不要加登录注册、多用户、权限角色——这是单人后台
- ❌ 不要把 Mock 逻辑写死在页面里，统一走 `src/api/client.ts`

## 技术约定

| 项 | 约定 |
|---|---|
| 框架 | Vue 3 `<script setup>` + TypeScript |
| UI | Element Plus（按需引入可保留） |
| 状态 | Pinia（只在需要全局状态时用，页面内状态用 ref） |
| 路由 | vue-router 4，路由表已存在，只加页面内容 |
| 请求 | `src/api/client.ts` 的 `api<T>()`，不要自己写 fetch |
| 样式 | scoped CSS + 全局变量文件 `src/styles/theme.css` |
| 图标 | `@element-plus/icons-vue` |
| 图表 | ECharts（按需引入） |

## 验收清单

- [ ] 登录页能进（Mock 密码任意）
- [ ] 9 个页面都能打开、无控制台报错
- [ ] 每个页面有加载态、空状态、错误态
- [ ] 仪表盘图表能渲染
- [ ] 记忆页可搜索/编辑/删除（Mock 下本地生效）
- [ ] 人设页 Markdown 预览正常
- [ ] 表情包页可上传预览（Mock 下本地）
- [ ] `npm run build` 通过
- [ ] 1280 / 768 两个宽度下布局不崩

## 交付方式

1. 在 `web/` 目录内开发；
2. `npm install && npm run dev` 本地预览（Mock 默认开启）；
3. 完成后 `npm run build`，确认无报错；
4. 提交并推送（见下节 Git 协作约定）；
5. 推送后告诉项目所有者，由他验收。

---

## Git 协作约定（重要）

### 你在哪个目录

```text
~/Documents/ai_companion-qoder     ← Qoder 专用克隆，只在这个目录工作
```

**不要**打开或修改另一个目录 `default-workspace`（那是后端开发用的工作区），两边同时改会冲突。

### 你的分支

| 角色 | 分支 | 说明 |
|---|---|---|
| Qoder（前端） | **`feat/web`** | 你只在这个分支上提交 |
| 后端开发 | `feat/m1-core` | 由另一侧负责 |
| 项目所有者 | `main` | 只做验收与合并 |

**绝对不要直接 push 到 `main`。** 也不要执行 `git push -f`、`git reset --hard`、`git rebase` 等会改写历史的命令。

### 每次交付的标准动作

```bash
git status                  # 确认只改了 web/
git add -A
git commit -m "feat(web): 实现 8 个管理页面"
git push origin feat/web
```

推送已配置免密（SSH Host 别名 `gitee-ai`），不需要输入账号密码。

### 提交信息规范

| 前缀 | 用途 |
|---|---|
| `feat(web):` | 新页面/新功能 |
| `style(web):` | 纯视觉调整 |
| `fix(web):` | 修复问题 |
| `docs(web):` | 文档/注释 |

一次提交只做一件事，不要把「改页面」和「改构建配置」混在一起。

### 合并前自检

- [ ] `git status` 显示只改动了 `web/` 下的文件
- [ ] `npm run build` 通过
- [ ] 没有把 `node_modules/`、`dist/`、`.env.local` 提交进去（已在 `.gitignore`）
- [ ] 当前分支是 `feat/web`（`git branch --show-current` 确认）

### 如果推送失败

| 报错 | 处理 |
|---|---|
| `Permission denied (publickey)` | SSH key 未生效，告诉项目所有者，不要自己生成新 key |
| `rejected (non-fast-forward)` | 远端有新提交，先 `git pull --rebase origin feat/web` 再推 |
| `protected branch` | 你推到了 `main`，切回 `feat/web` |

### 禁止事项

- ❌ 不要改 `main` 分支
- ❌ 不要 force push
- ❌ 不要删远端分支
- ❌ 不要提交密钥、`.env`、数据库文件

## 设计参考

- 参考 Notion / Linear 的克制感，但更柔和；
- 卡片圆角 12–16px，阴影很轻；
- 数字（花费、消息数）用大字号、等宽数字；
- 语气文案可以带一点拟人感（例如空状态：“还没有记忆，聊几句她就会记住你了”）。

---

## 后续任务 P1.5：图片理解配置（待做）

背景：产品新增「图片理解」能力（发图能看懂、敏感图不送模型、表情包自动入库）。契约已更新，类型与 Mock 已就绪。

### 任务一：设置页新增「图片理解」分组

在 `SettingsView.vue` 的现有表单下方，新增一张卡片，包含：

| 控件 | 字段 | 说明 |
|---|---|---|
| 开关 | `vision.enabled` | 是否启用图片理解 |
| 数字输入 1–9 | `vision.maxPerMessage` | 单条消息最多几张图，默认 3 |
| 数字输入 512–2048 | `vision.maxSize` | 压缩后长边像素，默认 1024 |
| 数字输入 0–200 | `vision.dailyLimit` | 每日解析上限，默认 30，0 表示不限制 |
| 开关 | `vision.emojiAutoImport` | 聊天中收到的表情包自动入库 |

保存时把整个 `vision` 对象一起 `PUT /api/settings`。加一句小字提示：**「图片会先在本地做敏感检测，命中证件/私密内容则不会上传」**。

### 任务二：表情包页增加来源维度

1. 每张表情包显示来源角标：`upload` → 「手动上传」，`auto` → 「聊天入库」；
2. 顶部筛选增加一项：全部 / 手动 / 自动（按 `source` 过滤）；
3. 上传按钮旁加提示：「聊天里收到的表情包会自动入库」。

### 注意

- 类型已存在：`Settings.vision`、`Emoji.source`（`web/src/api/types.ts`），**直接用，不要改**
- Mock 已包含示例数据，无需自己造
- 开工前先 `git fetch origin && git merge origin/main`（你的分支落后一个文档提交）

---

## 后续任务 P2：体验打磨（可选，按优先级从高到低）

> 前置：先 `git fetch origin && git merge origin/main`（main 已合入 P1.5）。

### P2-1 空状态与插画（优先）

- 新建 `web/src/components/EmptyState.vue`：props `title`、`desc`、`illustration`、插槽 `action`
- 在 `web/src/assets/illustrations/` 自绘 4 张 SVG（无记忆 / 无表情包 / 无日志 / 无主动消息记录），风格与主题一致（暖灰、细线、圆角）
- 各页面用 `EmptyState` 替换现有 `el-empty`，文案带一点拟人感

### P2-2 Mock 边界数据（优先）

- 支持场景切换：URL `?mock=extreme` 或 `localStorage.setItem('mock-scenario','extreme')`
- 覆盖场景：
  - 超长文本（2000 字消息、超长事实卡）
  - 空列表（事实卡/表情包/日志/主动消息）
  - 接口错误：500、401（跳登录）、超时
  - 图片 404（表情包加载失败占位）
  - 标签极多（10+ 个）、分页 200 条
- 验收：以上场景下 UI 不破版，错误态有明确提示与重试按钮

### P2-3 PWA

- 用 `vite-plugin-pwa`（或手写 manifest + service worker）
- manifest：`name`、`short_name`、`theme_color`、`background_color`、192/512 图标
- 静态资源离线缓存；**API 请求不缓存**
- 注意 `base: './'` 与 hash 路由，Service Worker 的 scope 用相对路径
- 验收：Chrome DevTools → Application → 可安装；断网后可打开已访问过的页面

### P2-4 动效与细节

- 数字滚动（今日消息、花费）
- 图表入场动画
- 页面切换过渡统一 120ms
- 按钮 loading 态统一
- 时间显示统一（今天 HH:mm / 昨天 HH:mm / MM-DD）
- 关键字段加“复制”按钮（如事实卡内容、prompt 预览）

### P2-5 可访问性

- 图标按钮补 `aria-label`
- 弹窗焦点管理（打开时聚焦第一个可操作元素、关闭后返回）
- 暗色主题对比度 ≥ 4.5:1
- Tab 键可完整走完主要操作

### 约束

- 仍**只改 `web/`**
- 不引入重依赖（PWA 插件除外）
- 构建后 gzip 总量 < 600KB
- 一个功能一个提交：`feat(web):` / `fix(web):` / `style(web):`
- 分支仍是 `feat/web`，**不动 `main`**

### 验收

- `npm run build` 通过
- 375px / 768px / 1280px 三档不破版
- 亮色、暗色都检查
- 每项完成后推送，由项目所有者验收

---

## 后续任务 P3：功能增强（P2 完成后再做）

> 这些是纯前端增强，能用现有 Mock 实现；不需要等后端。

| 编号 | 任务 | 说明 |
|---|---|---|
| P3-1 | 表情包批量操作 | 多选、批量删除、批量改标签、拖拽排序 |
| P3-2 | 记忆批量与视图 | 事实卡多选删除、按类别折叠、时间线视图（按 firstSeen 分组） |
| P3-3 | 聊天记录增强 | 全文搜索高亮、按日期分组、点击跳转到上下文 |
| P3-4 | Token 占用可视化 | Prompt 预览页用饼图/条形图显示人设/事实/回忆/历史各占多少 token |
| P3-5 | 数据导出 | 事实卡、用量记录导出 CSV / JSON（前端生成，无需后端） |
| P3-6 | 键盘快捷键 | `/` 聚焦搜索、`g d` 去仪表盘、`Esc` 关弹窗、`?` 打开快捷键帮助 |
| P3-7 | 表格体验 | 列排序、密度切换（紧凑/标准）、固定表头 |
| P3-8 | 表单防护 | 有未保存修改时离开页面提示；必填校验 |
| P3-9 | 图表增强 | 7 天 / 30 天切换；消息量与花费双轴；空数据占位 |
| P3-10 | 主题增强 | 跟随系统（prefers-color-scheme）、主题色可选（暖色/冷色） |
| P3-11 | 关于页面 | 版本号、构建时间、仓库地址、运行环境信息（只读展示） |
| P3-12 | 单元测试 | Vitest 覆盖 3–5 个关键组件（EmptyState、StatCard、格式化函数） |

### P3 约束

- 仍然只改 `web/`，接口字段不变
- 单个功能 ≤ 1 天，做完一个提交一个
- 测试类（P3-12）可加 devDependency，但不要引入测试框架以外的东西
- 构建 gzip 总量仍控制在 600KB 内
