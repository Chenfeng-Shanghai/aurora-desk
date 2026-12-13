#!/bin/bash
# 卸载吉光副屏，并恢复被注入的飞牛音乐首页
set -euo pipefail

REPO=$(cd "$(dirname "$0")/.." && pwd)
PREFIX=${PREFIX:-/opt/jiguang-desk}
SERVICE=${SERVICE_NAME:-jiguang-desk}
PURGE=0

while [ $# -gt 0 ]; do
  case "$1" in
    --prefix) PREFIX="$2"; shift 2 ;;
    --service) SERVICE="$2"; shift 2 ;;
    --purge) PURGE=1; shift ;;
    -h|--help) echo "用法: sudo $0 [--prefix DIR] [--service NAME] [--purge]"; exit 0 ;;
    *) echo "未知参数: $1"; exit 1 ;;
  esac
done

if [ "$(id -u)" != "0" ]; then
  echo "请用 root 运行：sudo $0"
  exit 1
fi

python3 "$REPO/tools/inject-music.py" --restore \
  --backup "$PREFIX/data/music-index.backup.html" || true

systemctl disable --now "$SERVICE" 2>/dev/null || true
rm -f "/etc/systemd/system/$SERVICE.service"
systemctl daemon-reload

if [ "$PURGE" = "1" ]; then
  rm -rf "$PREFIX"
  echo "已删除 $PREFIX"
else
  echo "已停止服务，保留数据目录 $PREFIX（加 --purge 可删除）"
fi
