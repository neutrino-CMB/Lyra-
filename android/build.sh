#!/usr/bin/env bash
# Lyra OS · 安卓 WebView 壳 APK 构建脚本（不依赖 Gradle，只用 SDK build-tools）
# 依赖：JDK 17+、Android SDK 里的 platforms;android-34 与 build-tools;34.0.0
# 用法：./android/build.sh
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"

ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
# 自动挑最新的一份 build-tools：d8（build-tools 34）解析匿名内部类会崩，35+ 才修好
BT="$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
AJ="$ANDROID_HOME/platforms/android-34/android.jar"
OUT="${OUT:-$ROOT/dist}"
WORK="${WORK:-$ROOT/build-apk}"

command -v javac >/dev/null || { echo "缺少 javac（需要 JDK 17+）"; exit 1; }
[ -d "$BT" ] || { echo "找不到 build-tools（需要 34+，建议 36）：$ANDROID_HOME/build-tools/*"; exit 1; }
echo "使用 build-tools: $BT"
[ -f "$AJ" ] || { echo "找不到 android.jar：$AJ"; exit 1; }

rm -rf "$WORK"; mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/gen" "$OUT"
AAPT2="$BT/aapt2"

echo "== 1/6 准备网页资产 =="
mkdir -p "$HERE/assets"
cp "$ROOT/index.html" "$HERE/assets/index.html"
# 内置 three.js（记忆银河离线可用，不依赖 CDN）
if [ -d "$ROOT/three" ]; then
  mkdir -p "$HERE/assets/three"
  cp "$ROOT/three/"*.js "$HERE/assets/three/"
  echo "  已内置 three/: $(ls "$ROOT/three" | wc -l) 个文件"
fi

echo "== 2/6 编译资源 =="
"$AAPT2" compile --dir "$HERE/res" -o "$WORK/res.zip"

echo "== 3/6 链接资源表并生成 R.java =="
"$AAPT2" link -o "$WORK/unsigned.apk" -I "$AJ" --manifest "$HERE/AndroidManifest.xml" \
  "$WORK/res.zip" -A "$HERE/assets" --java "$WORK/gen" \
  --min-sdk-version 26 --target-sdk-version 34

echo "== 4/6 编译 Java 并转成 dex =="
javac -encoding UTF-8 -nowarn --release 8 -cp "$AJ" -d "$WORK/classes" \
  $(find "$HERE/src" "$WORK/gen" -name '*.java')
# 注意：d8 用 build-tools 34 会在“匿名内部类”上崩溃，所以代码里只用 lambda / 命名内部类
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --output "$WORK/dex" \
  $(find "$WORK/classes" -name '*.class')

echo "== 5/6 打包并对齐 =="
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

echo "== 6/6 签名 =="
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
    -dname "CN=Lyra OS, OU=Lyra, O=Lyra, C=CN" >/dev/null 2>&1
fi
java -jar "$BT/lib/apksigner.jar" sign \
  --ks "$KS" --ks-pass "pass:${LYRA_KEYSTORE_PASS:-lyraos2026}" --key-pass "pass:${LYRA_KEYSTORE_PASS:-lyraos2026}" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT/LyraOS-v14.apk" "$WORK/aligned.apk"

java -jar "$BT/lib/apksigner.jar" verify --verbose "$OUT/LyraOS-v14.apk" | head -6
echo "APK: $OUT/LyraOS-v14.apk"
