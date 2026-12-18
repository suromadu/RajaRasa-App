#!/usr/bin/env bash
# Build APK Soto Raja Rasa (pembeli) tanpa Gradle (Gradle/Java tidak bisa jaringan
# lewat proxy mesin ini): aapt2 -> javac -> d8 -> zipalign -> apksigner.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
TOOLCHAIN="$HOME/workspace/tools/android-toolchain"
BT="$TOOLCHAIN/sdk/build-tools/35.0.0"
ANDROID_JAR="$TOOLCHAIN/sdk/platforms/android-35/android.jar"
JAVA_HOME="$TOOLCHAIN/jdk"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
BUILD="$ROOT/android-manual/build"
rm -rf "$BUILD"
mkdir -p "$BUILD/compiled" "$BUILD/classes" "$BUILD/assets/www"

# Aset web UI
# Logo ter-embed data URI di index.html (file:// men-taint canvas di WebView)
cp "$ROOT/www/index.html" "$BUILD/assets/www/"

# Resource + manifest
"$BT/aapt2" compile --dir "$ROOT/android-manual/res" -o "$BUILD/compiled/res.zip"
"$BT/aapt2" link \
  -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/android-manual/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  -A "$BUILD/assets" \
  --min-sdk-version 23 \
  --target-sdk-version 35 \
  --version-code 8 \
  --version-name 1.7 \
  "$BUILD/compiled/res.zip"

# Compile Java
find "$ROOT/android-manual/src" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
"$JAVA_HOME/bin/javac" -source 17 -target 17 -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

# Dex
"$BT/d8" --lib "$ANDROID_JAR" --min-api 23 --output "$BUILD" \
  $(find "$BUILD/classes" -name '*.class')

# Masukkan classes.dex ke APK
cd "$BUILD"
python3 - <<'PY'
import zipfile
with zipfile.ZipFile('unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    z.write('classes.dex', 'classes.dex')
PY

# Align + sign. Signing key TIDAK ada di repo dan tidak dibuat otomatis:
# APK update harus ditandatangani key yang sama agar bisa menimpa versi lama.
# Di mesin Muse key-nya ada di android-manual/debug.keystore (di-gitignore).
"$BT/zipalign" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
KEYSTORE="${KEYSTORE_PATH:-$ROOT/android-manual/debug.keystore}"
if [ ! -f "$KEYSTORE" ]; then
  echo "Signing key tidak ditemukan: $KEYSTORE" >&2
  echo "Rilis resmi dibangun di mesin Muse dengan key lama; jangan buat key baru." >&2
  exit 1
fi
: "${KEYSTORE_PASSWORD:?Set KEYSTORE_PASSWORD di environment, jangan tulis di repo}"
OUT="${APK_OUT:-$HOME/workspace/your_files/kasir-rajarasa/apk-pembeli-raja-rasa-v1.7.apk}"
mkdir -p "$(dirname "$OUT")"
"$JAVA_HOME/bin/java" -jar "$BT/lib/apksigner.jar" sign \
  --ks "$KEYSTORE" --ks-pass "pass:$KEYSTORE_PASSWORD" \
  --key-pass "pass:${KEY_PASSWORD:-$KEYSTORE_PASSWORD}" \
  --out "$OUT" "$BUILD/aligned.apk"
"$JAVA_HOME/bin/java" -jar "$BT/lib/apksigner.jar" verify --verbose "$OUT"
ls -lh "$OUT"
"$BT/aapt2" dump badging "$OUT" > "$BUILD/badging.txt"
head -8 "$BUILD/badging.txt"
