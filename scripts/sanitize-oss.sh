#!/usr/bin/env bash
# 生成用于开源仓的脱敏快照（不推送，只落盘）
# 用法：bash scripts/sanitize-oss.sh /tmp/ai-companion-oss
set -euo pipefail
cd "$(dirname "$0")/.."

OUT="${1:-/tmp/ai-companion-oss}"
rm -rf "$OUT"
mkdir -p "$OUT"

echo "▸ 导出受版本控制的文件…"
git archive HEAD | tar -x -C "$OUT"

echo "▸ 删除内部文档与配置…"
rm -rf "$OUT/docs/saas-plan.md" "$OUT/docs/HANDOFF.md" "$OUT/docs/qoder-prompt.md"
rm -f  "$OUT/deploy/linux/.env" "$OUT/.env" "$OUT/watermark_removed.png"
rm -f  "$OUT/PLAN.md" "$OUT/AGENTS.md"

# 站点源码（个人主页 + 官网）不进入开源仓
rm -rf "$OUT/site"

# SaaS 商业代码：不得开源
rm -rf "$OUT/saas" "$OUT/deploy/linux/provisioner" "$OUT/docs/saas-plan.md" "$OUT/docs/saas-status.md"
rm -f "$OUT/deploy/linux/docker-compose.saas.yml" "$OUT/src/main/java/com/qqbot/account/ProvisionerClient.java"
rm -rf "$OUT/src/main/java/com/qqbot/billing"

echo "▸ 调整开源版 README 说明…"
sed -i '' 's/本仓为私有主仓，包含生产配置与商业方案，\*\*请勿公开\*\*。/本仓为开源版本，遵循 AGPL-3.0，欢迎 Fork。/' "$OUT/README.md" 2>/dev/null || true

echo "▸ 改写开源版 README（去掉生产运维细节）…"
python3 - "$OUT/README.md" <<'PYEOF'
import re, sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read()
new_section = """## 部署要求

| 项 | 建议 |
|---|---|
| 系统 | Linux（Ubuntu 22.04+ / Debian 12+） |
| 内存 | ≥ 2G（每多一个机器人账号约 +250M） |
| 磁盘 | ≥ 20G（guard 模型约 900M） |
| 依赖 | Docker + Docker Compose |
| 公网 | 需要 80/443（后台与扫码登录） |

详细步骤见 [docs/deploy-guide.md](docs/deploy-guide.md)。

"""
# 开源版里没有 PLAN.md / AGENTS.md，去掉对应链接避免死链
text = text.replace(" ｜ 完整方案见 [PLAN.md](PLAN.md)", "")
text = text.replace("- [AGENTS.md](AGENTS.md) — 多会话协作约定（改代码前务必读）\n", "")
text, n = re.subn(r"## 当前形态.*?(?=\n## )", new_section, text, count=1, flags=re.S)
if n == 0:
    text = new_section + text
open(path, "w", encoding="utf-8").write(text)
print("  当前形态段落已替换为部署要求")
PYEOF

echo "▸ 脱敏替换…"
cd "$OUT"
# 真实 IP / 主机名
grep -rl "110\.42\.203\.207" . 2>/dev/null | xargs -I{} sed -i '' 's/110\.42\.203\.207/203.0.113.10/g' {} 2>/dev/null || true
grep -rl "VM-0-17-ubuntu" . 2>/dev/null | xargs -I{} sed -i '' 's/VM-0-17-ubuntu/your-server/g' {} 2>/dev/null || true
# 真实 QQ 号
for qq in 1526792601 444119999; do
  grep -rl "$qq" . 2>/dev/null | xargs -I{} sed -i '' "s/$qq/100000000/g" {} 2>/dev/null || true
done
# 路径与用户
grep -rl "/opt/qqbot-src" . 2>/dev/null | xargs -I{} sed -i '' 's#/opt/qqbot-src#/srv/qqbot#g' {} 2>/dev/null || true
grep -rlE "root@110|ubuntu@110" . 2>/dev/null | xargs -I{} sed -i '' 's/\(root\|ubuntu\)@110/用户@203/g' {} 2>/dev/null || true
# 仓库地址：私仓 -> 开源仓
grep -rl "menran/ai_companion" . 2>/dev/null | xargs -I{} sed -i '' 's#menran/ai_companion#menran/warm_isle#g' {} 2>/dev/null || true

# 常见密钥形态兜底
grep -rlE "sk-[A-Za-z0-9]{20,}" . 2>/dev/null | xargs -I{} sed -i '' -E 's/sk-[A-Za-z0-9]{20,}/sk-REDACTED/g' {} 2>/dev/null || true

echo "▸ 自检：仍可能敏感的片段"
grep -rnE "110\.42\.203\.207|1526792601|444119999|sk-[A-Za-z0-9]{20,}" . 2>/dev/null | head -10 || true

echo
echo "完成：$OUT"
echo "下一步：人工检查后，在确认无误的前提下手动 push 到开源仓。"
