// SPDX-License-Identifier: MIT
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

fun gitRevision(dir: File): String = runCatching {
    if (!dir.resolve(".git").exists()) return "unknown"
    providers.exec {
        workingDir(dir)
        commandLine("git", "rev-parse", "--short", "HEAD")
    }.standardOutput.asText.get().trim().takeIf { it.matches(Regex("[0-9a-fA-F]+")) }
}.getOrNull() ?: "unknown"

android {
    namespace = "moe.keydroid.app"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "moe.keydroid.app"
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "KEYDROID_COMMIT", "\"${gitRevision(rootDir)}\"")
        buildConfigField("String", "SIGLUS_RS_COMMIT", "\"${gitRevision(rootDir.resolve("third_party/siglus_rs"))}\"")
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=none" } }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = false
            // CMake and jniLibs both refer to the same cargo-ndk output.
            pickFirsts += "lib/arm64-v8a/libgame_launcher.so"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    testImplementation("junit:junit:4.13.2")
}
