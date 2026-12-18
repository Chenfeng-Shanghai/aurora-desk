#!/bin/bash
# 构建飞牛 fnOS FPK（未签名，本地调试/手动安装用）
set -euo pipefail
ROOT=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$ROOT/.." && pwd)
BUILD="$ROOT/build/aurora-desk"
DIST="$ROOT/dist"
FNPACK=${FNPACK:-fnpack}

command -v "$FNPACK" >/dev/null 2>&1 || {
  echo "找不到 fnpack，请先安装：https://developer.fnnas.com/docs/cli/fnpack/"
  exit 1
}
command -v convert >/dev/null 2>&1 || { echo "需要 ImageMagick（convert）生成图标"; exit 1; }

VERSION=$(awk -F= '/^version=/{gsub(/[ \t]/,"",$2); print $2}' "$ROOT/manifest")
APPNAME=$(awk -F= '/^appname=/{gsub(/[ \t]/,"",$2); print $2}' "$ROOT/manifest")
rm -rf "$BUILD"
mkdir -p "$BUILD"/{app/server,app/ui/images,cmd,config,wizard}

cp "$ROOT/manifest" "$BUILD/"
cp -a "$ROOT/cmd/." "$BUILD/cmd/"
cp -a "$ROOT/config/." "$BUILD/config/"
cp "$ROOT/app/ui/config" "$BUILD/app/ui/config"
cp -a "$REPO/server/." "$BUILD/app/server/"

if [ -n "${APK:-}" ] && [ -f "$APK" ]; then
  mkdir -p "$BUILD/app/server/static/download"
  cp "$APK" "$BUILD/app/server/static/download/aurora-desk.apk"
  echo "bundled APK: $APK"
fi

SRC="$REPO/android/res/mipmap-xxxhdpi/ic_launcher.png"
convert "$SRC" -colorspace sRGB -depth 8 -resize 64x64 "$BUILD/ICON.PNG"
convert "$SRC" -colorspace sRGB -depth 8 -resize 256x256 "$BUILD/ICON_256.PNG"
for s in 16 24 48 64 72 96 128 256; do
  convert "$SRC" -colorspace sRGB -depth 8 -resize ${s}x${s} "$BUILD/app/ui/images/icon_$s.png"
done

cd "$ROOT"
if [ -n "${KEY:-}" ] && [ -n "${CERT:-}" ]; then
  "$FNPACK" build -d "$BUILD" --key "$KEY" --cert "$CERT"
elif [ "${SIGN:-0}" = "1" ]; then
  "$FNPACK" build -d "$BUILD"
else
  "$FNPACK" build --nosign -d "$BUILD"
fi
mkdir -p "$DIST"
mv "$ROOT/$APPNAME.fpk" "$DIST/aurora-desk-$VERSION.fpk"
echo "built: $DIST/aurora-desk-$VERSION.fpk"
