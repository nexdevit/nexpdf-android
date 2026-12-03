# NexPDF for Android: R8 / ProGuard rules applied to apps that use the SDK.
# (Gradle: consumerProguardFiles; build-aar.sh copies this file into the AAR as proguard.txt.)

# JNI entry points are bound by name (Java_com_nexdevit_nexpdf_<Class>_<method>): keep every class
# with native methods under its name, and the methods themselves.
-keepclasseswithmembernames,includedescriptorclasses class com.nexdevit.nexpdf.** {
    native <methods>;
}
-keep class com.nexdevit.nexpdf.NexPdfJni { *; }
-keep class com.nexdevit.nexpdf.NexPdfNative { *; }
-keep class com.nexdevit.nexpdf.NexPdfSyncJni { *; }
-keep class com.nexdevit.nexpdf.NexPdfTsa { *; }

# Looked up from native code with FindClass / GetMethodID (nexpdf_tsa_jni.c).
-keep interface com.nexdevit.nexpdf.NexPdfTsa$Callback { *; }
-keep class * implements com.nexdevit.nexpdf.NexPdfTsa$Callback { byte[] timestamp(byte[]); }

# Public entry points the Flutter and React Native bridges call, and the reader the merged
# manifest names.
-keep class com.nexdevit.nexpdf.NexPdfLicense { *; }
-keep class com.nexdevit.nexpdf.ui.NexPdfReaderActivity { public protected *; }
-keep class com.nexdevit.nexpdf.ui.NexPdfReaderActivity$EventListener { *; }
-keep class com.nexdevit.nexpdf.ui.NexPdfUIConfig { *; }
