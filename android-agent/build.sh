#!/usr/bin/env bash
# Lyra Agent · 原生 Android Agent APK 构建脚本（纯 Java + SDK build-tools，不用 Gradle、无 WebView）
# 依赖：JDK 17+、Android SDK 的 platforms;android-34 与 build-tools;36.0.0
# 用法：ANDROID_HOME=... ./android-agent/build.sh
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"

ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
# d8（build-tools 34）解析匿名内部类会崩，35+ 修好 → 自动挑最新的 build-tools
BT="$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
AJ="$ANDROID_HOME/platforms/android-34/android.jar"
OUT="${OUT:-$ROOT/dist}"
WORK="${WORK:-$ROOT/build-agent}"
APK_NAME="${APK_NAME:-LyraAgent-1.0.apk}"

command -v javac >/dev/null || { echo "缺少 javac（需要 JDK 17+）"; exit 1; }
[ -d "$BT" ] || { echo "找不到 build-tools（建议 36）：$ANDROID_HOME/build-tools/*"; exit 1; }
echo "使用 build-tools: $BT"
[ -f "$AJ" ] || { echo "找不到 android.jar：$AJ"; exit 1; }

rm -rf "$WORK"; mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/gen" "$OUT"
AAPT2="$BT/aapt2"

echo "== 1/5 编译资源"
"$AAPT2" compile --dir "$HERE/res" -o "$WORK/res.zip"

echo "== 2/5 链接资源表并生成 R.java"
"$AAPT2" link -o "$WORK/unsigned.apk" -I "$AJ" --manifest "$HERE/AndroidManifest.xml" \
  "$WORK/res.zip" --java "$WORK/gen" \
  --min-sdk-version 26 --target-sdk-version 34

echo "== 3/5 编译 Java 并转成 dex"
javac -encoding UTF-8 -nowarn --release 8 -cp "$AJ" -d "$WORK/classes" \
  $(find "$HERE/src" "$WORK/gen" -name '*.java')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --output "$WORK/dex" \
  $(find "$WORK/classes" -name '*.class')

echo "== 4/5 打包并对齐"
python3 - "$WORK" <<'PY'
import sys, zipfile, os
w = sys.argv[1]
zin = zipfile.ZipFile(os.path.join(w, 'unsigned.apk'))
zout = zipfile.ZipFile(os.path.join(w, 'withdex.apk'), 'w', zipfile.ZIP_DEFLATED)
for it in zin.infolist():
    zout.writestr(it, zin.read(it.filename))
zout.write(os.path.join(w, 'dex', 'classes.dex'), 'classes.dex')
zout.close()
PY
"$BT/zipalign" -f 4 "$WORK/withdex.apk" "$WORK/aligned.apk"

echo "== 5/5 签名"
KS="${LYRA_KEYSTORE:-}"
REPO_KS="$ROOT/keystore.b64"
if [ -z "$KS" ] && [ -f "$REPO_KS" ]; then
  KS="$WORK/lyra-release.keystore"
  base64 -d "$REPO_KS" > "$KS"
  echo "  使用仓库内置固定签名（覆盖安装数据保留）"
fi
if [ -z "$KS" ]; then KS="$HOME/.lyra/lyra-release.keystore"; fi
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -alias lyra -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass "${LYRA_KEYSTORE_PASS:-lyraos2026}" -keypass "${LYRA_KEYSTORE_PASS:-lyraos2026}" \
    -dname "CN=Lyra Agent, OU=Lyra, O=Lyra, C=CN" >/dev/null 2>&1
fi
java -jar "$BT/lib/apksigner.jar" sign \
  --ks "$KS" --ks-pass "pass:${LYRA_KEYSTORE_PASS:-lyraos2026}" --key-pass "pass:${LYRA_KEYSTORE_PASS:-lyraos2026}" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT/$APK_NAME" "$WORK/aligned.apk"

java -jar "$BT/lib/apksigner.jar" verify --verbose "$OUT/$APK_NAME" | head -6
echo "APK: $OUT/$APK_NAME"
