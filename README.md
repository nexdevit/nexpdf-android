# NexPDF for Android (`com.nexdevit:nexpdf-android`)

> This repository holds the open-source (MIT) bindings and viewer components of **NexPDF**, a commercial PDF SDK.
> The NexPDF engine it calls is proprietary and distributed separately as binaries; viewing works
> without a key, and every other feature needs a NexPDF license key. The engine for each release is
> attached to this repository's [Releases](../../releases). Synced from the NexPDF source tree at
> commit `9ac53e8`.


Contents:

- the native engine (arm64-v8a, armeabi-v7a, x86_64);
- the JNI API (`NexPdfJni`, `NexPdfDocument`) and licensing (`NexPdfLicense`);
- the ready-made reader, `com.nexdevit.nexpdf.ui.NexPdfReaderActivity`, shared with the Flutter and React Native plugins.

The reader needs no AndroidX. The minimum SDK is 24.

```java
NexPdfLicense.initialize(context);   // reads assets/nexpdf_license.xml or the com.nexdevit.nexpdf.license_key meta-data
startActivity(NexPdfReaderActivity.intent(context, pdfUri, configJson)); // configJson: shared UI config or null

try (NexPdfDocument doc = NexPdfDocument.openBytes(bytes)) {
    byte[] png = doc.renderPagePng(0, 144);
}
```

## Build and publish the AAR

```bash
sdks/android/build-aar.sh          # -> sdks/android/maven (a Maven repository on disk)
sdks/android/build-aar.sh --m2     # also into ~/.m2 for mavenLocal()
```

Then, in the app:

```kotlin
repositories { maven { url = uri("<NexPDF SDK>/sdks/android/maven") } }   // or mavenLocal()
dependencies { implementation("com.nexdevit:nexpdf-android:1.0.1") }
```

The Flutter and React Native plugins already look in that repository and in `mavenLocal()`.

**Remote repository:** with Gradle and the Android plugin, run:

```bash
./gradlew publish -PnexpdfMavenUrl=… -PnexpdfMavenUser=… -PnexpdfMavenPassword=…
```

The AAR it builds is the same one `build-aar.sh` builds.

The script needs the Android SDK and NDK and the Rust Android targets (`rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`). Use `ABIS="arm64-v8a"` for a faster build.
