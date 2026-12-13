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
if [ "$(id -u)" = "0" ]; then
  bash "$DIR/tools/install.sh" "$@"
else
  sudo bash "$DIR/tools/install.sh" "$@"
fi
