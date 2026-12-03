plugins {
    id("com.android.library") version "8.7.2"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    `maven-publish`
}

group = "dev.nexpdf"
version = "1.1.1"

// Native libraries: build-native.sh (Rust engine + JNI bridge, 16 KB page aligned) runs before
// every build into build/nexpdf-jni. -PnexpdfPrebuiltJni uses src/main/jniLibs instead (what
// build-aar.sh leaves there); -PnexpdfAbis="arm64-v8a" builds fewer ABIs.
val nexpdfPrebuiltJni = findProperty("nexpdfPrebuiltJni") != null
val nexpdfAbis = (findProperty("nexpdfAbis") as String?) ?: "arm64-v8a armeabi-v7a x86_64"
val nexpdfJniDir = layout.buildDirectory.dir("nexpdf-jni")

android {
    namespace = "com.nexdevit.nexpdf.android"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // R8 rules for apps that use the SDK (JNI names, the TSA callback, the reader).
        consumerProguardFiles("consumer-rules.pro")
        ndk {
            abiFilters += nexpdfAbis.split(" ").filter { it.isNotBlank() }
        }
    }

    sourceSets {
        getByName("main") {
            if (!nexpdfPrebuiltJni) jniLibs.setSrcDirs(listOf(nexpdfJniDir.get().asFile))
        }
    }

    // Uncompressed, 16 KB aligned native libraries (AGP 8.5.1+ aligns them; the .so files are
    // linked with -z max-page-size=16384).
    packaging {
        jniLibs { useLegacyPackaging = false }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    publishing {
        singleVariant("release") { withSourcesJar() }
    }
}

val nexpdfNative by tasks.registering(Exec::class) {
    description = "Builds libnexpdf_ffi.so and libnexpdf_jni.so for each ABI (build-native.sh)."
    val root = projectDir.resolve("../..").normalize() // the NexPDF repository (Cargo workspace)
    inputs.files(fileTree("src/main/jni"), fileTree(root.resolve("crates")) { include("**/*.rs", "**/Cargo.toml", "**/*.h") })
    inputs.property("abis", nexpdfAbis)
    outputs.dir(nexpdfJniDir)
    environment("ABIS", nexpdfAbis)
    commandLine("bash", projectDir.resolve("build-native.sh").absolutePath, nexpdfJniDir.get().asFile.absolutePath)
}
if (!nexpdfPrebuiltJni) tasks.named("preBuild") { dependsOn(nexpdfNative) }

// ./gradlew publish -PnexpdfMavenUrl=https://maven.example.com/releases -PnexpdfMavenUser=… -PnexpdfMavenPassword=…
// Without a URL it publishes to build/repo. (build-aar.sh builds the same AAR without Gradle.)
publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "nexpdf-android"
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("NexPDF for Android")
                description.set("NexPDF Android SDK: native PDF engine, JNI API and the ready-made reader activity.")
            }
        }
    }
    repositories {
        maven {
            val remote = findProperty("nexpdfMavenUrl") as String?
            url = if (remote != null) uri(remote) else uri(layout.buildDirectory.dir("repo"))
            if (remote != null) credentials {
                username = findProperty("nexpdfMavenUser") as String?
                password = findProperty("nexpdfMavenPassword") as String?
            }
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    // System image picker for the Compose signature dialog (rememberLauncherForActivityResult).
    implementation("androidx.activity:activity-compose:1.8.2")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
