#!/bin/bash
# 远程一键安装：下载仓库并执行 install.sh
set -euo pipefail
REPO=${AURORA_REPO:-Chenfeng-Shanghai/aurora-desk}
REF=${AURORA_REF:-main}
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
echo "downloading $REPO@$REF ..."
curl -fsSL "https://codeload.github.com/$REPO/tar.gz/$REF" | tar xz -C "$TMP"
DIR=$(find "$TMP" -maxdepth 1 -mindepth 1 -type d | head -1)
if [ "$(id -u)" != "0" ]; then
  echo "请用 sudo 运行，例如：" >&2
  echo "  curl -fsSL https://raw.githubusercontent.com/Chenfeng-Shanghai/aurora-desk/main/tools/install-remote.sh | sudo bash -s -- --deepseek-key sk-..." >&2
  exit 1
fi
bash "$DIR/tools/install.sh" "$@"
