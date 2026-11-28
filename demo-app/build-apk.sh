#!/usr/bin/env bash
# Builds, signs and (optionally) installs the NexPDF Android demo APK without Gradle.
#   sdks/android/demo-app/build-apk.sh            # build only
#   sdks/android/demo-app/build-apk.sh --install  # build + adb install + launch
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
NDK_BIN="$(ls -d "$SDK"/ndk/*/toolchains/llvm/prebuilt/*/bin | sort -V | tail -1)"
OUT="$ROOT/target/android-apk"
STAGE="$OUT/stage"
APP="$ROOT/sdks/android"

echo "› Rust core (aarch64-linux-android)"
CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK_BIN/aarch64-linux-android24-clang" \
  cargo build --release -p nexpdf-ffi --target aarch64-linux-android --manifest-path "$ROOT/Cargo.toml"
mkdir -p "$STAGE/lib/arm64-v8a"
cp "$ROOT/target/aarch64-linux-android/release/libnexpdf_ffi.so" "$STAGE/lib/arm64-v8a/"

echo "› JNI bridge"
"$NDK_BIN/aarch64-linux-android24-clang" -shared -fPIC -O2 \
  -I"$ROOT/crates/nexpdf-ffi/include" \
  "$APP/src/main/jni/nexpdf_jni.c" \
  -L"$STAGE/lib/arm64-v8a" -lnexpdf_ffi -llog \
  -o "$STAGE/lib/arm64-v8a/libnexpdf_jni.so"

echo "› Java → dex"
rm -rf "$OUT/classes" "$OUT/dex" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 11 -nowarn -cp "$PLATFORM" -d "$OUT/classes" \
  "$APP/src/main/java/com/nexdevit/nexpdf/NexPdfJni.java" "$APP/src/main/java/com/nexdevit/nexpdf/NexPdfLicense.java" \
  $(find "$APP/src/main/java/com/nexdevit/nexpdf/ui" -name '*.java') \
  $(find "$APP/demo-app/src" -name '*.java')
"$BT/d8" --release --min-api 24 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
cp "$OUT/dex/classes.dex" "$STAGE/classes.dex"

echo "› Package"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLATFORM" --manifest "$APP/demo-app/AndroidManifest.xml" -A "$APP/demo-app/assets" --min-sdk-version 24 --target-sdk-version 35
(cd "$STAGE" && zip -q -r "$OUT/base.apk" classes.dex && zip -q -0 -r "$OUT/base.apk" lib)
"$BT/zipalign" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"
if [ ! -f "$OUT/debug.keystore" ]; then
  keytool -genkeypair -keystore "$OUT/debug.keystore" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi
"$BT/apksigner" sign --ks "$OUT/debug.keystore" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/NexPDFDemo.apk" "$OUT/aligned.apk"
echo "✓ $OUT/NexPDFDemo.apk"

if [ "${1:-}" = "--install" ]; then
  adb install -r "$OUT/NexPDFDemo.apk"
  adb shell am start -n com.nexdevit.nexpdf.demo/.MainActivity >/dev/null
fi
