plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.ptrkhh.zkattendance"
    compileSdk = 37
    compileSdkMinor = 2 // Compose 1.13 (BOM 2026.12.00) needs 37.1 or later

    defaultConfig {
        applicationId = "io.github.ptrkhh.zkattendance"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    // Release signing keys live in ~/.gradle/gradle.properties, never in the repo.
    // With any of the four missing, the release APK is built unsigned instead of failing.
    val releaseKeys = listOf("STORE_FILE", "STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
        .associateWith { providers.gradleProperty("ZK_RELEASE_$it").orNull }
    if (releaseKeys.values.all { it != null }) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeys.getValue("STORE_FILE")!!)
                storePassword = releaseKeys.getValue("STORE_PASSWORD")
                keyAlias = releaseKeys.getValue("KEY_ALIAS")
                keyPassword = releaseKeys.getValue("KEY_PASSWORD")
            }
        }
        buildTypes {
            release { signingConfig = signingConfigs.getByName("release") }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.biometric)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
