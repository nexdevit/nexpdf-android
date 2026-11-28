plugins {
    id("com.android.library") version "8.7.2"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    `maven-publish`
}

group = "com.nexdevit"
version = "1.0.0"

android {
    namespace = "com.nexdevit.nexpdf.android"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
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

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
