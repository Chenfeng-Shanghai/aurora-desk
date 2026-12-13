#!/bin/bash
# 吉光副屏 · NAS 一键安装（fnOS / 任何有 systemd 的 Linux）
set -euo pipefail

REPO=$(cd "$(dirname "$0")/.." && pwd)
PREFIX=${PREFIX:-/opt/jiguang-desk}
SERVICE=${SERVICE_NAME:-jiguang-desk}
PORT=${JIGUANG_PORT:-8791}
INJECT=1
DEEPSEEK_KEY=${DEEPSEEK_API_KEY:-}

while [ $# -gt 0 ]; do
  case "$1" in
    --prefix) PREFIX="$2"; shift 2 ;;
    --port) PORT="$2"; shift 2 ;;
    --service) SERVICE="$2"; shift 2 ;;
    --deepseek-key) DEEPSEEK_KEY="$2"; shift 2 ;;
    --no-inject) INJECT=0; shift ;;
    -h|--help)
      echo "用法: sudo $0 [--prefix DIR] [--port 8791] [--service NAME] [--deepseek-key KEY] [--no-inject]"
      exit 0 ;;
    *) echo "未知参数: $1"; exit 1 ;;
  esac
done

if [ "$(id -u)" != "0" ]; then
  echo "请用 root 运行：sudo $0"
  exit 1
fi

for bin in python3 zstd; do
  command -v "$bin" >/dev/null 2>&1 || { echo "缺少依赖：$bin"; exit 1; }
done
command -v convert >/dev/null 2>&1 || echo "提示：没装 ImageMagick（convert），专辑封面与模糊底图会不可用"

mkdir -p "$PREFIX/data"
chmod 700 "$PREFIX/data"
rm -rf "$PREFIX/server"
mkdir -p "$PREFIX/server"
cp -a "$REPO/server/." "$PREFIX/server/"

if [ -n "$DEEPSEEK_KEY" ]; then
  printf '%s\n' "$DEEPSEEK_KEY" > "$PREFIX/data/deepseek.key"
  chmod 600 "$PREFIX/data/deepseek.key"
  echo "已保存 DeepSeek API Key"
elif [ -f "$PREFIX/data/deepseek.key" ]; then
  echo "保留已有 DeepSeek API Key"
else
  echo "提示：没有 DeepSeek Key，余额模块会显示不可用；可稍后写入 $PREFIX/data/deepseek.key"
fi

cat > "/etc/systemd/system/$SERVICE.service" <<EOF
[Unit]
Description=Jiguang Desk
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=root
WorkingDirectory=$PREFIX/server
Environment=JIGUANG_DATA=$PREFIX/data
Environment=JIGUANG_PORT=$PORT
ExecStart=/usr/bin/python3 $PREFIX/server/server.py
Restart=on-failure
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable "$SERVICE"
systemctl restart "$SERVICE"
sleep 1.2
systemctl is-active "$SERVICE" >/dev/null || {
  echo "服务启动失败，查看：journalctl -u $SERVICE -n 50"
  exit 1
}

if [ "$INJECT" = "1" ]; then
  python3 "$REPO/tools/inject-music.py" --bridge-port "$PORT" \
    --backup "$PREFIX/data/music-index.backup.html" || true
fi

CODE=""
for i in 1 2 3 4 5; do
  if [ -f "$PREFIX/data/pair.json" ]; then
    CODE=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["code"])' "$PREFIX/data/pair.json" 2>/dev/null || true)
    [ -n "$CODE" ] && break
  fi
  sleep 1
done

IP=$(ip -4 -o addr show 2>/dev/null | awk '$2!="lo" && $4!~/^127\./ {split($4,a,"/"); print a[1]; exit}')

echo
echo "=============================================="
echo " 吉光副屏已安装"
echo " 服务：$SERVICE   状态：$(systemctl is-active "$SERVICE")"
echo " 目录：$PREFIX"
echo " 地址：http://${IP:-<NAS-IP>}:$PORT/"
echo " 配对码：${CODE:-请查看 $PREFIX/data/pair.json}"
echo " 音乐上报：$([ "$INJECT" = "1" ] && echo 已注入（刷新音乐页生效） || echo 跳过)"
echo " 卸载：sudo $REPO/tools/uninstall.sh"
echo "=============================================="
