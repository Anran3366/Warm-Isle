# 开源发布规则（双仓库）

> 现状：主仓库私有；计划另建 **Gitee 开源仓** 与 **GitHub 开源仓**。
> 原则：**任何一次向开源仓的推送，都必须经仓库所有者明确同意后才可执行。**

## 1. 仓库划分

| 仓库 | 用途 | 可见性 | 谁能推 |
|---|---|---|---|
| 主仓（当前 `ai_companion`） | 生产代码、运维数据、商业方案 | 私有 | 所有者 + 授权会话 |
| 开源仓（Gitee） | 对外展示的干净版本 | 公开 | **仅所有者手动推送** |
| 开源仓（GitHub） | 同上，国际镜像 | 公开 | **仅所有者手动推送** |

> 开源仓不是主仓的远程分支，而是**独立的一次性快照 + 后续手动同步**。
> 不设置自动部署、不设置 mirror/CI 自动推送。

## 2. 硬性规则

1. **禁止自动推送**：任何脚本、定时任务、CI 都不得向开源仓 push；
2. **禁止直接 add remote 后顺手 push**：开源仓的 remote 只在同步时临时使用；
3. 每次同步前必须：
   - 跑 `scripts/sanitize-oss.sh` 生成脱敏副本；
   - 人工检查 diff；
   - **获得所有者口头/文字确认**；
   - 才执行 push。
4. 所有者未确认时，宁可不同步，也不推。

## 3. 不能进入开源仓的内容

| 类别 | 具体 |
|---|---|
| 密钥 | `.env`、API Key、邮箱授权码、后台密码、NapCat token、SMTP 密码 |
| 数据 | `data/`、`*.db`、聊天记录、人设、表情包素材、日志、二维码 |
| 隐私 | 服务器 IP、域名、QQ 号、邮箱、主机名、真实姓名 |
| 商业 | `docs/saas-plan.md`（定价与商业策略） |
| 版权 | 小说/剧本文本、第三方表情包、受版权保护的素材 |
| 内部 | `docs/HANDOFF.md`（含生产地址与运维细节）、`deploy/linux/.env*` 的真实值 |

## 4. 脱敏替换表（同步时必做）

| 原值 | 替换为 |
|---|---|
| `110.42.203.207` | `203.0.113.10`（文档示例 IP） |
| `1526792601`、`444119999` 等真实 QQ | `100000000` |
| `root@`、`ubuntu@` | `user@` |
| `/opt/qqbot-src` | `/srv/qqbot` |
| 真实邮箱、授权码、token | `REDACTED` |
| 服务器主机名 `VM-0-17-ubuntu` | `your-server` |

## 5. 同步流程（每次）

```bash
# 1) 生成脱敏快照到临时目录
bash scripts/sanitize-oss.sh /tmp/ai-companion-oss

# 2) 人工检查
cd /tmp/ai-companion-oss
git status
grep -rnE "110\.42\.203\.207|444119999|sk-[a-zA-Z0-9]{10,}" . | head

# 3) 确认无误后（所有者同意）再推送
git remote add gitee git@gitee.com:<owner>/<oss-repo>.git
git push gitee main --force

git remote add github git@github.com:<owner>/<oss-repo>.git
git push github main --force
```

## 6. 贡献与版权

- 采用 **AGPL-3.0**：修改后通过网络提供服务，也必须公开源码；
- 保留版权声明；外部贡献建议要求签署 **CLA**（贡献者许可协议），
  否则所有者无法对自己的 SaaS 版本进行商业授权（双许可）；
- 不接受纯 AI 生成的大段代码，避免版权来源不明。

## 7. 首次开源前检查清单

- [ ] 所有线上密钥已轮换（旧 key 作废）
- [ ] 历史中无真实密钥（建议新建干净仓库，不带历史）
- [ ] `docs/saas-plan.md`、`docs/HANDOFF.md` 未包含在开源快照
- [ ] 文档中无真实 IP / QQ / 邮箱 / 主机名
- [ ] `LICENSE`（AGPL-3.0）已放好
- [ ] README 含免责声明与平台合规说明
- [ ] 无版权素材
