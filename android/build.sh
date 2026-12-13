#!/bin/bash
# 构建吉光副屏 APK（无需 Gradle）
set -euo pipefail

ROOT=$(cd "$(dirname "$0")" && pwd)
SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
if [ -z "$SDK" ]; then
  echo "请设置 ANDROID_SDK_ROOT（Android SDK 目录）"
  exit 1
fi
if [ -z "${JAVA_HOME:-}" ]; then
  echo "请设置 JAVA_HOME（JDK 17）"
  exit 1
fi
export PATH="$JAVA_HOME/bin:$PATH"

BT="$SDK/build-tools/35.0.0"
PLATFORM="$SDK/platforms/android-35/android.jar"
if [ ! -x "$BT/aapt2" ] || [ ! -f "$PLATFORM" ]; then
  echo "缺少 build-tools;35.0.0 或 platforms;android-35"
  exit 1
fi

OUT="$ROOT/build"
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/apk"

echo "== aapt2 compile =="
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT/res.zip"

echo "== aapt2 link =="
"$BT/aapt2" link \
  -I "$PLATFORM" \
  --manifest "$ROOT/AndroidManifest.xml" \
  "$OUT/res.zip" \
  --java "$OUT/gen" \
  --min-sdk-version 24 \
  --target-sdk-version 35 \
  --version-code "${VERSION_CODE:-1}" \
  --version-name "${VERSION_NAME:-1.0}" \
  -o "$OUT/apk/base.apk"

echo "== javac =="
find "$ROOT/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -classpath "$PLATFORM" -d "$OUT/classes" @"$OUT/sources.txt"

echo "== d8 =="
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --release --lib "$PLATFORM" --min-api 24 --output "$OUT/dex" @"$OUT/classes.txt"

echo "== package =="
cp "$OUT/apk/base.apk" "$OUT/apk/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/apk/unsigned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/apk/unsigned.apk" "$OUT/apk/aligned.apk"

echo "== sign =="
KEYSTORE="$ROOT/keystore/jiguang.p12"
PASS=${KEYSTORE_PASS:-jiguang-desk}
mkdir -p "$ROOT/keystore"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 \
    -storepass "$PASS" -keypass "$PASS" -alias jiguang \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Jiguang Desk, O=Jiguang, C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$PASS" \
  --ks-key-alias jiguang --out "$OUT/jiguang-desk.apk" "$OUT/apk/aligned.apk"

echo "== done =="
ls -lh "$OUT/jiguang-desk.apk"
