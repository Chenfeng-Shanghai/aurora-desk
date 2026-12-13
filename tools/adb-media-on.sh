#!/bin/bash
# 用法：./adb-media-on.sh <手机IP> <连接端口> [包名]
set -e
IP="${1:?手机 IP}"
PORT="${2:?连接端口}"
PKG="${3:-}"
DATA="${JIGUANG_DATA:-/opt/jiguang-desk/data}"
mkdir -p "$DATA"
python3 - "$IP" "$PORT" "$PKG" "$DATA/media_adb.json" <<'PY'
import json, sys
p = sys.argv[4]
with open(p, "w", encoding="utf-8") as fh:
    json.dump({"enabled": True, "serial": sys.argv[1] + ":" + sys.argv[2],
               "package": sys.argv[3]}, fh, ensure_ascii=False, indent=1)
print(open(p).read())
PY
