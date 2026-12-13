#!/bin/bash
# 用法：./adb-pair.sh <手机IP> <配对端口> <6位配对码> [连接端口]
# 手机：开发者选项 -> 无线调试 -> 使用配对码配对设备
set -e
ADB="${ADB:-$(command -v adb || true)}"
if [ -z "$ADB" ]; then
  echo "找不到 adb，请安装 Android platform-tools 或设置 ADB=/path/to/adb"
  exit 1
fi
IP="${1:?手机 IP}"
PAIR_PORT="${2:?配对端口}"
CODE="${3:?配对码}"
CONN_PORT="${4:-5555}"
"$ADB" pair "$IP:$PAIR_PORT" "$CODE"
"$ADB" connect "$IP:$CONN_PORT"
"$ADB" devices -l
