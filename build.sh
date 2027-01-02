#!/usr/bin/env bash
# WB Checkin — Gradle-free build script
#
#   aapt2 compile -> aapt2 link -> javac -> d8 -> zipalign -> apksigner
#
# Environment overrides (all optional):
#   ANDROID_SDK     Android SDK root                 (default: D:/Android/Sdk)
#   BUILD_TOOLS     build-tools directory            (default: $ANDROID_SDK/build-tools/37.0.0)
#   ANDROID_JAR     android.jar                      (default: $ANDROID_SDK/platforms/android-37.0/android.jar)
#   JDK_HOME        JDK 17+ home                     (default: D:/DSH-tools/jdk17/jdk-17.0.21.1+2)
#   KEYSTORE        keystore path                    (default: ./keystore/wbcheckin.jks)
#   KEYSTORE_PASS   keystore / key password          (default: wbcheckin2026)
#   KEYSTORE_ALIAS  key alias                        (default: wbcheckin)
#   VERSION_CODE / VERSION_NAME                      (default: 4 / 1.3)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK:-${ANDROID_HOME:-D:/Android/Sdk}}"
BT="${BUILD_TOOLS:-$SDK/build-tools/37.0.0}"
AJ="${ANDROID_JAR:-$SDK/platforms/android-37.0/android.jar}"
JDK_HOME="${JDK_HOME:-D:/DSH-tools/jdk17/jdk-17.0.21.1+2}"
JDK="$JDK_HOME/bin"
VERSION_CODE="${VERSION_CODE:-4}"
VERSION_NAME="${VERSION_NAME:-1.3}"
BUILD="$ROOT/build"
OUT="$ROOT/out"
KS="${KEYSTORE:-$ROOT/keystore/wbcheckin.jks}"
KS_PASS="${KEYSTORE_PASS:-wbcheckin2026}"
ALIAS="${KEYSTORE_ALIAS:-wbcheckin}"
APK="$OUT/WBCheckin-v$VERSION_NAME.apk"

# Resolve tool names with or without the .exe suffix.
exe() { if [ -f "$1.exe" ]; then echo "$1.exe"; else echo "$1"; fi; }
AAPT2="$(exe "$BT/aapt2")"
ZIPALIGN="$(exe "$BT/zipalign")"
JAVAC="$(exe "$JDK/javac")"
JAVA="$(exe "$JDK/java")"
JAR="$(exe "$JDK/jar")"
KEYTOOL="$(exe "$JDK/keytool")"
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) APKSIGNER="$BT/apksigner.bat" ;;
  *) APKSIGNER="$BT/apksigner" ;;
esac
D8_JAR="$BT/lib/d8.jar"

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$OUT" "$(dirname "$KS")"

echo "[1/7] aapt2 compile"
"$AAPT2" compile --dir "$ROOT/res" -o "$BUILD/res.zip"

echo "[2/7] aapt2 link"
"$AAPT2" link -o "$BUILD/base.apk" \
  -I "$AJ" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  "$BUILD/res.zip"

echo "[3/7] javac"
JAVA_FILES=$(find "$ROOT/src" "$BUILD/gen" -name '*.java')
"$JAVAC" -encoding UTF-8 --release 8 -Xlint:-options \
  -classpath "$AJ" \
  -d "$BUILD/classes" $JAVA_FILES

echo "[4/7] d8"
CLASS_FILES=$(find "$BUILD/classes" -name '*.class')
"$JAVA" -cp "$D8_JAR" com.android.tools.r8.D8 --release \
  --lib "$AJ" --min-api 26 --output "$BUILD/dex" $CLASS_FILES

echo "[5/7] package"
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
"$JAR" uf "$BUILD/unsigned.apk" -C "$BUILD/dex" classes.dex
"$ZIPALIGN" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

echo "[6/7] keystore"
if [ ! -f "$KS" ]; then
  echo "      no keystore at $KS — generating a local one"
  "$KEYTOOL" -genkeypair -storetype PKCS12 -keystore "$KS" -alias "$ALIAS" \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=WB Checkin, OU=Mobile, O=WB, L=Local, ST=Local, C=CN"
fi

echo "[7/7] apksigner"
export JAVA_HOME="${JAVA_HOME:-$JDK_HOME}"
"$APKSIGNER" sign \
  --ks "$KS" --ks-key-alias "$ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$APK" \
  "$BUILD/aligned.apk"

echo "DONE -> $APK"
ls -la "$OUT"
