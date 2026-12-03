#!/usr/bin/env bash
# Builds the NexPDF Android library (AAR) without Gradle and publishes it to a Maven repository
# on disk, so apps, the Flutter plugin and the React Native module can depend on
#   dev.nexpdf:nexpdf-android:<version>
#
#   sdks/android/build-aar.sh              # -> sdks/android/maven (repository in this SDK)
#   sdks/android/build-aar.sh --m2         # also install into ~/.m2/repository (mavenLocal())
#   ABIS="arm64-v8a" sdks/android/build-aar.sh   # fewer ABIs for a quick build
#
# Contents: the JNI bridge (com.nexdevit.nexpdf.NexPdfJni), NexPdfDocument, licensing, the ready-made reader
# (com.nexdevit.nexpdf.ui.NexPdfReaderActivity), the Kotlin API when kotlinc is installed, the R8 rules
# (consumer-rules.pro) and the native engine for each ABI, 16 KB page aligned. No AndroidX needed.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
APP="$ROOT/sdks/android"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
GROUP="dev.nexpdf"; ARTIFACT="nexpdf-android"
VERSION="${VERSION:-$(sed -n 's/^version = "\(.*\)"/\1/p' "$ROOT/Cargo.toml" | head -1)}"
VERSION="${VERSION:-1.1.1}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
OUT="$ROOT/target/android-aar"
STAGE="$OUT/stage"
REPO="${REPO:-$APP/maven}"

rm -rf "$OUT" && mkdir -p "$STAGE/jni" "$OUT/classes"

# Native engine and JNI bridge for each ABI, linked for 16 KB pages (build-native.sh).
ABIS="$ABIS" "$APP/build-native.sh" "$STAGE/jni"

echo "› Java"
javac --release 11 -nowarn -cp "$PLATFORM" -d "$OUT/classes" $(find "$APP/src/main/java" -name '*.java')

# Kotlin API (NexPdfAndroidDocument and the generated extensions) when kotlinc is installed. The
# Jetpack Compose viewer (NexPdfViewerCompose.kt) needs the Compose compiler plugin and AndroidX:
# it is in the AAR that Gradle builds (./gradlew publish), not in this one.
KOTLIN_DEP=""
if command -v kotlinc >/dev/null 2>&1; then
  echo "› Kotlin"
  KT_SRC="$(find "$APP/src/main/kotlin" -name '*.kt' ! -name 'NexPdfViewerCompose.kt')"
  kotlinc $KT_SRC -jvm-target 11 -no-reflect -classpath "$PLATFORM:$OUT/classes" -d "$OUT/classes"
  KOTLIN_VERSION="$(kotlinc -version 2>&1 | sed -n 's/.*kotlinc-jvm \([0-9][0-9.]*\).*/\1/p')"
  KOTLIN_DEP="<dependencies><dependency><groupId>org.jetbrains.kotlin</groupId><artifactId>kotlin-stdlib</artifactId><version>${KOTLIN_VERSION:-2.0.21}</version><scope>runtime</scope></dependency></dependencies>"
else
  echo "› Kotlin skipped (kotlinc not found): the AAR has the Java API only" >&2
fi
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
cp "$APP/consumer-rules.pro" "$STAGE/proguard.txt"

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
  $KOTLIN_DEP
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
