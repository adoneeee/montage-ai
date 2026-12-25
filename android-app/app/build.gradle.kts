import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.montagai.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.montagai.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 10
        versionName = "2.6.1"
        androidResources.localeFilters += listOf("ar", "en")
    }

    signingConfigs {
        create("release") {
            val ks = rootProject.file("../android/keystore/montage-release.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("MONTAYE_STORE_PASS") ?: "montage2025"
                keyAlias = "montage"
                keyPassword = System.getenv("MONTAYE_KEY_PASS") ?: "montage2025"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            if (signingConfigs.findByName("release")?.storeFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.documentfile:documentfile:1.0.1")

    // Media3: native ExoPlayer preview + Transformer export
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-transformer:1.11.2")
    implementation("androidx.media3:media3-common:1.11.2")
    implementation("androidx.media3:media3-effect:1.11.2")

    // Room: local projects database
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    // Encrypted API key storage
    implementation("androidx.security:security-crypto:1.1.0")

    // Network + serialization for AI function calling
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Thumbnails
    implementation("io.coil-kt:coil-compose:2.7.0")

    // JVM unit tests for pure timeline / audio logic
    testImplementation("junit:junit:4.13.2")
}
