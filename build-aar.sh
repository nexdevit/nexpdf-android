#!/usr/bin/env bash
# Builds the NexPDF Android library (AAR) without Gradle and publishes it to a Maven repository
# on disk, so apps, the Flutter plugin and the React Native module can depend on
#   com.nexdevit:nexpdf-android:<version>
#
#   sdks/android/build-aar.sh              # -> sdks/android/maven (repository in this SDK)
#   sdks/android/build-aar.sh --m2         # also install into ~/.m2/repository (mavenLocal())
#   ABIS="arm64-v8a" sdks/android/build-aar.sh   # fewer ABIs for a quick build
#
# Contents: the JNI bridge (com.nexdevit.nexpdf.NexPdfJni), NexPdfDocument, licensing, the ready-made reader
# (com.nexdevit.nexpdf.ui.NexPdfReaderActivity) and the native engine for each ABI. No AndroidX needed.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
APP="$ROOT/sdks/android"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
NDK_BIN="$(ls -d "$SDK"/ndk/*/toolchains/llvm/prebuilt/*/bin | sort -V | tail -1)"
GROUP="com.nexdevit"; ARTIFACT="nexpdf-android"
VERSION="${VERSION:-$(sed -n 's/^version = "\(.*\)"/\1/p' "$ROOT/Cargo.toml" | head -1)}"
VERSION="${VERSION:-0.1.0}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
OUT="$ROOT/target/android-aar"
STAGE="$OUT/stage"
REPO="${REPO:-$APP/maven}"

rm -rf "$OUT" && mkdir -p "$STAGE/jni" "$OUT/classes"

for abi in $ABIS; do
  case "$abi" in
    arm64-v8a)   triple=aarch64-linux-android;    cc=aarch64-linux-android24-clang ;;
    armeabi-v7a) triple=armv7-linux-androideabi;  cc=armv7a-linux-androideabi24-clang ;;
    x86_64)      triple=x86_64-linux-android;     cc=x86_64-linux-android24-clang ;;
    *) echo "unknown ABI $abi" >&2; exit 1 ;;
  esac
  echo "› Rust core ($abi)"
  linker_var="CARGO_TARGET_$(echo "$triple" | tr 'a-z-' 'A-Z_')_LINKER"
  # The C compiler for crates with C code (ring), as cc-rs looks it up: CC_<triple>, AR_<triple>.
  cc_var="CC_$(echo "$triple" | tr '-' '_')"; ar_var="AR_$(echo "$triple" | tr '-' '_')"
  env "$linker_var=$NDK_BIN/$cc" "$cc_var=$NDK_BIN/$cc" "$ar_var=$NDK_BIN/llvm-ar" cargo build --release -p nexpdf-ffi --target "$triple" --manifest-path "$ROOT/Cargo.toml"
  mkdir -p "$STAGE/jni/$abi"
  cp "$ROOT/target/$triple/release/libnexpdf_ffi.so" "$STAGE/jni/$abi/"
  "$NDK_BIN/llvm-strip" --strip-unneeded "$STAGE/jni/$abi/libnexpdf_ffi.so"
  echo "› JNI bridge ($abi)"
  "$NDK_BIN/$cc" -shared -fPIC -O2 -Wl,-z,max-page-size=16384 \
    -I"$ROOT/crates/nexpdf-ffi/include" "$APP/src/main/jni/nexpdf_jni.c" \
    -L"$STAGE/jni/$abi" -lnexpdf_ffi -llog -o "$STAGE/jni/$abi/libnexpdf_jni.so"
done

echo "› Java"
javac --release 11 -nowarn -cp "$PLATFORM" -d "$OUT/classes" $(find "$APP/src/main/java" -name '*.java')
(cd "$OUT/classes" && jar cf "$STAGE/classes.jar" .)

cat > "$STAGE/AndroidManifest.xml" <<XML
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.nexdevit.nexpdf.android">
    <uses-sdk android:minSdkVersion="24" />
    <application>
        <activity
            android:name="com.nexdevit.nexpdf.ui.NexPdfReaderActivity"
            android:exported="false"
            android:windowSoftInputMode="adjustResize"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode" />
    </application>
</manifest>
XML
: > "$STAGE/R.txt"
cat > "$STAGE/proguard.txt" <<'PRO'
# NexPDF: JNI entry points are looked up by name from native code.
-keep class com.nexdevit.nexpdf.NexPdfJni { native <methods>; *; }
-keep class com.nexdevit.nexpdf.NexPdfLicense { *; }
-keep class com.nexdevit.nexpdf.ui.NexPdfReaderActivity { *; }
-keep class com.nexdevit.nexpdf.ui.NexPdfUIConfig { *; }
PRO

AAR="$OUT/$ARTIFACT-$VERSION.aar"
(cd "$STAGE" && zip -q -r -X "$AAR" AndroidManifest.xml classes.jar R.txt proguard.txt jni)

POM="$OUT/$ARTIFACT-$VERSION.pom"
cat > "$POM" <<XML
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <groupId>$GROUP</groupId>
  <artifactId>$ARTIFACT</artifactId>
  <version>$VERSION</version>
  <packaging>aar</packaging>
  <name>NexPDF for Android</name>
  <description>NexPDF Android SDK: native PDF engine, JNI API and the ready-made reader activity.</description>
</project>
XML

publish() {
  local repo="$1" dir="$1/${GROUP//.//}/$ARTIFACT/$VERSION"
  mkdir -p "$dir"
  cp "$AAR" "$POM" "$dir/"
  for f in "$dir/$ARTIFACT-$VERSION.aar" "$dir/$ARTIFACT-$VERSION.pom"; do
    shasum -a 1 "$f" | cut -d' ' -f1 > "$f.sha1"
    md5 -q "$f" > "$f.md5" 2>/dev/null || md5sum "$f" | cut -d' ' -f1 > "$f.md5"
  done
  local meta="$1/${GROUP//.//}/$ARTIFACT/maven-metadata.xml"
  local versions
  versions="$(ls -1 "$1/${GROUP//.//}/$ARTIFACT" | grep -v '\.xml' | sort -V | sed 's|.*|      <version>&</version>|')"
  cat > "$meta" <<XML
<?xml version="1.0" encoding="UTF-8"?>
<metadata>
  <groupId>$GROUP</groupId>
  <artifactId>$ARTIFACT</artifactId>
  <versioning>
    <latest>$VERSION</latest>
    <release>$VERSION</release>
    <versions>
$versions
    </versions>
    <lastUpdated>$(date -u +%Y%m%d%H%M%S)</lastUpdated>
  </versioning>
</metadata>
XML
  echo "✓ $GROUP:$ARTIFACT:$VERSION -> $dir"
}

# Keep the source module's jniLibs in step (Gradle builds of :nexpdf-android, .NET MAUI).
for abi in $ABIS; do mkdir -p "$APP/src/main/jniLibs/$abi" && cp "$STAGE/jni/$abi/"*.so "$APP/src/main/jniLibs/$abi/"; done

publish "$REPO"
if [ "${1:-}" = "--m2" ]; then publish "$HOME/.m2/repository"; fi
ls -la "$AAR"
