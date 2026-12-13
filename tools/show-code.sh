#!/bin/bash
# 打印服务地址与配对码
set -euo pipefail
DATA="${AURORA_DATA:-/opt/aurora-desk/data}"
PORT="${AURORA_PORT:-8791}"
python3 - "$DATA/pair.json" <<'PY'
import json, os, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print("找不到配对码，请先安装：sudo ./tools/install.sh")
    sys.exit(1)
print("配对码:", d.get("code"))
PY
ip -4 -o addr show 2>/dev/null | awk -v port="$PORT" '$2!="lo" && $4!~/^127\./ {split($4,a,"/"); print "地址: http://"a[1]":"port"/"; exit}'
