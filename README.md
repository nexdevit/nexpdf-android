# NexPDF for Android (`dev.nexpdf:nexpdf-android`)

> This repository holds the open-source (MIT) bindings and viewer components of **NexPDF**, a commercial PDF SDK.
> The NexPDF engine it calls is proprietary and distributed separately as binaries; viewing works
> without a key, and every other feature needs a NexPDF license key. The engine for each release is
> attached to this repository's [Releases](../../releases). Synced from the NexPDF source tree at
> commit `b61e37f`.


Contents:

- the native engine (arm64-v8a, armeabi-v7a, x86_64);
- the JNI API (`NexPdfJni`, `NexPdfDocument`) and licensing (`NexPdfLicense`);
- the ready-made reader, `com.nexdevit.nexpdf.ui.NexPdfReaderActivity`, shared with the Flutter and React Native plugins.

The reader needs no AndroidX. The minimum SDK is 24.

```java
NexPdfLicense.initialize(context);   // reads assets/nexpdf_license.xml or the com.nexdevit.nexpdf.license_key meta-data
startActivity(NexPdfReaderActivity.intent(context, pdfUri, configJson)); // configJson: shared UI config or null

try (NexPdfDocument doc = NexPdfDocument.openBytes(bytes, password)) {   // password: null for none
    byte[] png = doc.renderPagePng(0, 144);
}
```

### Getting the edited document back

The reader keeps its document across recreation (process death, configuration changes it does not handle): `onSaveInstanceState` writes an edited document to the app's cache directory and the new instance reopens it. A password-protected document is written still encrypted and the reader asks for the password again; the password is never saved.

To receive the document when the reader closes, ask for it and start the reader for a result:

```java
Intent i = NexPdfReaderActivity.intent(context, pdfUri, configJson)
    .putExtra(NexPdfReaderActivity.EXTRA_RETURN_DOCUMENT, true);
startActivityForResult(i, REQ_READER);

// onActivityResult(REQ_READER, RESULT_OK, data):
boolean modified = data.getBooleanExtra(NexPdfReaderActivity.RESULT_MODIFIED, false);
String path = data.getStringExtra(NexPdfReaderActivity.RESULT_PATH);   // only when modified
String name = data.getStringExtra(NexPdfReaderActivity.RESULT_NAME);
```

When the document was changed, `RESULT_PATH` is a PDF in `<cache>/nexpdf-results/`, saved as the reader's "Save a copy" saves it (still protected when it was opened with a password). The caller owns that file and should delete it after reading it. Without `EXTRA_RETURN_DOCUMENT` the reader sets no result.

### Jetpack Compose

`NexPdfViewerScreen(document)` (Kotlin, in the Gradle build of this module) is a light viewer: the page with its form fields filled in place, tap-to-add notes, rectangles, ellipses and stamps, and a page editor (insert, duplicate, rotate, reverse, delete). Pages and thumbnails render off the main thread, and every native call on the document is serialized on the document object, so give each document to one viewer. `NexPdfFormPage` is the page on its own. The full editor is `NexPdfReaderActivity`.

`openBytes` converts Word / Excel / PowerPoint files, EPUB / FictionBook / XPS books and CBZ comics, and so does the reader. Every C function has a `NexPdfJni` method, including `saveLinearized`, `pageLabelsJson` / `setPageLabelsJson`, `trimMemory` and external signing (`prepareExternalSignature`, `externalSignatureData`, `completeExternalSignature`, for keys in an HSM, smart card or signing service). The 1.1 functions are there too, and `NexPdfDocument` / `NexPdfAndroidDocument` wrap them: templates (`fromDocxTemplate`, `fromHtmlTemplate`, `fillDocxTemplate`, `fillTemplate`), document time-stamps (`addDocumentTimestamp`, `prepareDocumentTimestamp`), comment threads (`replyToAnnotation`, `annotationRepliesJson`, `setAnnotationState`), data extraction (`extractTablesJson`, `extractKeyValuesJson`, `extractionPromptJson`, `extractionValidateJson`, `classifyJson`), XFA (`xfaInfoJson`, `xfaExportData`, `xfaImportData`, `xfaToAcroform`, `xfaFlatten`, `xfaRemove`), word comparison (`compareTextJson`, `compareAnnotate`), barcodes (`readBarcodesJson`, `readBarcodesImageJson`, `addBarcode`), OCR models (`NexPdfJni.ocrLoadModel`, `ocrModelsJson`, `ocrUnloadModels`) PDF/A / PDF/UA (`validatePdfaJson`, `validatePdfuaJson`, `convertPdfaLevel`) and Office editing without Office (`NexPdfFunctions.xlsxEdit`, `xlsxCellsJson`, `docxEdit`, `docxParagraphsJson`).

```bash
# JVM test of the JNI bridge against a host build of the engine (cargo build -p nexpdf-ffi)
clang -shared -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/darwin" -Icrates/nexpdf-ffi/include \
  sdks/android/src/main/jni/*.c -Ltarget/debug -lnexpdf_ffi -Wl,-rpath,$PWD/target/debug -o out/libnexpdf_jni.dylib
javac -cp "$ANDROID_HOME/platforms/android-36/android.jar" -d out/classes $(find sdks/android/src -name '*.java')
java -Djava.library.path=out -cp out/classes:sdks/android/src/test/resources com.nexdevit.nexpdf.NexPdfAndroid11Test
```

## Build and publish the AAR

```bash
sdks/android/build-aar.sh          # -> sdks/android/maven (a Maven repository on disk)
sdks/android/build-aar.sh --m2     # also into ~/.m2 for mavenLocal()
```

Then, in the app:

```kotlin
repositories { maven { url = uri("<NexPDF SDK>/sdks/android/maven") } }   // or mavenLocal()
dependencies { implementation("dev.nexpdf:nexpdf-android:1.1.1") }
```

The Flutter and React Native plugins already look in that repository and in `mavenLocal()`.

**Remote repository:** with Gradle and the Android plugin, run:

```bash
./gradlew publish -PnexpdfMavenUrl=… -PnexpdfMavenUser=… -PnexpdfMavenPassword=…
```

Gradle runs `build-native.sh` before each build (task `nexpdfNative`, into `build/nexpdf-jni`); pass `-PnexpdfAbis="arm64-v8a"` for fewer ABIs or `-PnexpdfPrebuiltJni` to use `src/main/jniLibs` (which `build-aar.sh` fills) instead. The Gradle AAR also has the Kotlin API and the Compose viewer. `build-aar.sh` compiles the Kotlin API when `kotlinc` is installed (and then declares `kotlin-stdlib`), never the Compose viewer, which needs AndroidX.

Both AARs carry the R8 rules in `consumer-rules.pro` (JNI classes, the TSA callback looked up from native code, the reader). Both link the native libraries for 16 KB pages (`-z max-page-size=16384`), as Android 15 and later require.

The scripts need the Android SDK and NDK and the Rust Android targets (`rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`). Use `ABIS="arm64-v8a"` for a faster build.

## Demo app

`demo-app/build-apk.sh [--install]` builds the demo APK (the reader with its defaults). The on-device check of the API runs with `adb shell am start -n com.nexdevit.nexpdf.demo/.MainActivity --ez selftest true` and logs to the `NexPdfSelfTest` tag; it is part of the demo, not the library.
