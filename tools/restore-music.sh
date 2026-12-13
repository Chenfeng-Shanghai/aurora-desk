#!/bin/bash
# 只恢复飞牛音乐首页，不动副屏服务
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd)
PREFIX=${PREFIX:-/opt/jiguang-desk}
python3 "$REPO/tools/inject-music.py" --restore \
  --backup "$PREFIX/data/music-index.backup.html"
