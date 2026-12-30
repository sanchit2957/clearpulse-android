#!/usr/bin/env bash
# Build without Gradle or third-party Java dependencies. Requires JDK 17+
# and the official Android SDK platform 35/build-tools 35.0.0.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$SDK" && -z "${ANDROID_JAR:-}" ]]; then echo "Set ANDROID_SDK_ROOT or ANDROID_HOME."; exit 1; fi
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-35/android.jar}"
BT="${ANDROID_BUILD_TOOLS:-$SDK/build-tools/35.0.0}"
OUT="out"
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res.zip"
sed 's/<manifest /<manifest package="in.clearpulse.cleaner" /' app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
"$BT/aapt2" link -I "$ANDROID_JAR" --manifest "$OUT/AndroidManifest.xml" --java "$OUT/gen" --min-sdk-version 30 --target-sdk-version 35 -o "$OUT/resources.apk" "$OUT/res.zip"
find app/src/main/java "$OUT/gen" -name '*.java' -print0 | xargs -0 javac --release 17 -classpath "$ANDROID_JAR" -d "$OUT/classes"
find "$OUT/classes" -name '*.class' -print0 | xargs -0 "$BT/d8" --lib "$ANDROID_JAR" --min-api 30 --output "$OUT/dex"
cp "$OUT/resources.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex"; zip -q -X ../unsigned.apk classes*.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KEYSTORE="${SIGNING_KEYSTORE:-$HOME/.android/clearpulse-development.keystore}"
ALIAS="${SIGNING_ALIAS:-clearpulse}"
if [[ ! -e "$KEYSTORE" ]]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  if [[ -n "${SIGNING_STORE_PASSWORD:-}" ]]; then echo "Provided signing keystore is missing."; exit 1; fi
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$ALIAS" -storepass android -keypass android -dname "CN=ClearPulse Development, O=ClearPulse" -keyalg RSA -keysize 2048 -validity 10000 >/dev/null
fi
export SIGNING_STORE_PASSWORD="${SIGNING_STORE_PASSWORD:-android}"
export SIGNING_KEY_PASSWORD="${SIGNING_KEY_PASSWORD:-$SIGNING_STORE_PASSWORD}"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass env:SIGNING_STORE_PASSWORD --key-pass env:SIGNING_KEY_PASSWORD --out "$OUT/ClearPulse-v1.1.0.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose --print-certs "$OUT/ClearPulse-v1.1.0.apk"
echo "APK: $OUT/ClearPulse-v1.1.0.apk"
