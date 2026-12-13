#!/usr/bin/env bash
# Build APK tanpa Android Studio, cuma butuh JDK 17 + Android SDK
# (build-tools + satu platform, misalnya android-34).
#
# Pakai:
#   ANDROID_HOME=$HOME/Android/Sdk ./build.sh
set -euo pipefail

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/app/src/main"
BUILD="$HERE/build"
OUT="$HERE/MouseBT.apk"

[ -d "$SDK" ] || { echo "SDK Android tidak ditemukan. Set ANDROID_HOME."; exit 1; }

BT_DIR="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
[ -n "$BT_DIR" ] || { echo "build-tools tidak ada di $SDK"; exit 1; }
BT_DIR="${BT_DIR%/}"

PLATFORM="$(ls -d "$SDK"/platforms/android-*/ 2>/dev/null | sort -V | tail -1)android.jar"
[ -f "$PLATFORM" ] || { echo "platform android.jar tidak ada di $SDK"; exit 1; }

echo "build-tools : $BT_DIR"
echo "platform    : $PLATFORM"

rm -rf "$BUILD"
mkdir -p "$BUILD/res" "$BUILD/classes" "$BUILD/dex"

# 1. kompilasi resource
"$BT_DIR/aapt2" compile --dir "$SRC/res" -o "$BUILD/res/compiled.zip"

# 2. link jadi APK dasar
# (aapt2 mentah butuh atribut package; Android Studio/Gradle mengambilnya
#  dari "namespace", jadi manifest aslinya sengaja dibiarkan bersih)
sed 's|<manifest |<manifest package="com.fahril.btmouse" |' \
  "$SRC/AndroidManifest.xml" > "$BUILD/AndroidManifest.xml"

"$BT_DIR/aapt2" link \
  -o "$BUILD/base.apk" \
  -I "$PLATFORM" \
  --manifest "$BUILD/AndroidManifest.xml" \
  -R "$BUILD/res/compiled.zip" \
  --min-sdk-version 28 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name 1.0

# 3. kompilasi Java
find "$SRC/java" -name '*.java' > "$BUILD/sources.txt"
javac -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$PLATFORM" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

# 4. dex
find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$BT_DIR/d8" --min-api 28 --lib "$PLATFORM" \
  --output "$BUILD/dex" \
  @"$BUILD/classes.txt"

# 5. masukkan dex ke APK
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD" && zip -q -j unsigned.apk dex/classes.dex)

# 6. sejajarkan + tanda tangan
"$BT_DIR/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

KEYSTORE="$HOME/.mousebt.keystore"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias mousebt \
    -storepass mousebt -keypass mousebt \
    -dname "CN=Mouse BT" -keyalg RSA -keysize 2048 -validity 10000
fi

"$BT_DIR/apksigner" sign \
  --ks "$KEYSTORE" --ks-pass pass:mousebt --key-pass pass:mousebt \
  --out "$OUT" "$BUILD/aligned.apk"

echo
echo "Selesai: $OUT"
echo "Install: adb install -r \"$OUT\""
