#!/bin/bash
# 打印配对码与服务地址（兼容 FPK / systemd / 源码目录）
set -euo pipefail
PORT="${AURORA_PORT:-8791}"
CANDIDATES=()
[ -n "${AURORA_DATA:-}" ] && CANDIDATES+=("$AURORA_DATA/pair.json")
CANDIDATES+=(
  "/var/apps/com.aurora.notes/var/pair.json"  # 飞牛 FPK 安装
  "/var/apps/aurora-desk/var/pair.json"       # 旧 FPK 应用名
  "/opt/aurora-desk/data/pair.json"           # systemd 安装
  "$(cd "$(dirname "$0")/.." && pwd)/data/pair.json"  # 源码目录
)
FILE=""
for f in "${CANDIDATES[@]}"; do
  if [ -r "$f" ]; then FILE="$f"; break; fi
done
if [ -z "$FILE" ]; then
  echo "找不到配对码文件。请用 sudo 运行，或先安装服务。"
  echo "FPK 安装可试：sudo cat /var/apps/com.aurora.notes/var/pair-code.txt"
  exit 1
fi
CODE=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("code",""))' "$FILE")
echo "配对码: $CODE"
IP=$(ip -4 -o addr show 2>/dev/null | awk '$2!="lo" && $4!~/^127\./ {split($4,a,"/"); print a[1]; exit}')
echo "API 地址: http://${IP:-<NAS-IP>}:${PORT}/（仅设备 API）"
echo "App 里填: ${IP:-<NAS-IP>}  端口 ${PORT}"
