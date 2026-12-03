#!/usr/bin/env bash
# Builds the native libraries of the NexPDF Android SDK for each ABI:
#   <out>/<abi>/libnexpdf_ffi.so   the Rust engine (cargo, release)
#   <out>/<abi>/libnexpdf_jni.so   the JNI bridge (src/main/jni/*.c)
# Both are linked for 16 KB pages (-z max-page-size=16384), as Android 15+ devices require.
# Used by build-aar.sh, demo-app/build-apk.sh and the Gradle module (task nexpdfNative).
#
#   sdks/android/build-native.sh <out-dir>              # ABIS="arm64-v8a armeabi-v7a x86_64" by default
#   ABIS="arm64-v8a" sdks/android/build-native.sh <out-dir>
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
APP="$ROOT/sdks/android"
OUT="${1:?usage: build-native.sh <out-dir>}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
NDK_BIN="$(ls -d "${ANDROID_NDK_HOME:-$SDK/ndk/*}"/toolchains/llvm/prebuilt/*/bin 2>/dev/null | sort -V | tail -1)"
[ -n "$NDK_BIN" ] || { echo "Android NDK not found (set ANDROID_HOME or ANDROID_NDK_HOME)" >&2; exit 1; }
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
PAGE_FLAG="-Wl,-z,max-page-size=16384"

for abi in $ABIS; do
  case "$abi" in
    arm64-v8a)   triple=aarch64-linux-android;    cc=aarch64-linux-android24-clang ;;
    armeabi-v7a) triple=armv7-linux-androideabi;  cc=armv7a-linux-androideabi24-clang ;;
    x86_64)      triple=x86_64-linux-android;     cc=x86_64-linux-android24-clang ;;
    *) echo "unknown ABI $abi" >&2; exit 1 ;;
  esac
  echo "› Rust core ($abi)"
  upper="$(echo "$triple" | tr 'a-z-' 'A-Z_')"
  # The C compiler for crates with C code (ring), as cc-rs looks it up: CC_<triple>, AR_<triple>.
  cc_var="CC_$(echo "$triple" | tr '-' '_')"; ar_var="AR_$(echo "$triple" | tr '-' '_')"
  env "CARGO_TARGET_${upper}_LINKER=$NDK_BIN/$cc" \
      "CARGO_TARGET_${upper}_RUSTFLAGS=-C link-arg=$PAGE_FLAG" \
      "$cc_var=$NDK_BIN/$cc" "$ar_var=$NDK_BIN/llvm-ar" \
      cargo build --release -p nexpdf-ffi --target "$triple" --manifest-path "$ROOT/Cargo.toml"
  mkdir -p "$OUT/$abi"
  cp "$ROOT/target/$triple/release/libnexpdf_ffi.so" "$OUT/$abi/"
  "$NDK_BIN/llvm-strip" --strip-unneeded "$OUT/$abi/libnexpdf_ffi.so"
  echo "› JNI bridge ($abi)"
  "$NDK_BIN/$cc" -shared -fPIC -O2 "$PAGE_FLAG" \
    -I"$ROOT/crates/nexpdf-ffi/include" "$APP"/src/main/jni/*.c \
    -L"$OUT/$abi" -lnexpdf_ffi -llog -o "$OUT/$abi/libnexpdf_jni.so"
done
