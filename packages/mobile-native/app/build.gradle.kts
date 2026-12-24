plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Google sign-in (Credential Manager). Set in gradle.properties or
// -PGOOGLE_WEB_CLIENT_ID=... / env GOOGLE_WEB_CLIENT_ID. Empty = the
// "Continue with Google" button explains it is not configured yet.
val googleWebClientId: String = listOf(
    findProperty("GOOGLE_WEB_CLIENT_ID") as String?,
    System.getenv("GOOGLE_WEB_CLIENT_ID"),
).firstOrNull { !it.isNullOrBlank() }
    ?: "1059037159060-9ddie1lm18414cvkulifn2dc4ag69qja.apps.googleusercontent.com"

// Release signing (see SIGNING.md): the keystore and its passwords come
// from the environment / Gradle properties, never from the repo. CI
// decodes the ANDROID_KEYSTORE_BASE64 secret to a runner-local file and
// exports RELEASE_STORE_FILE + RELEASE_STORE_PASSWORD + RELEASE_KEY_ALIAS
// + RELEASE_KEY_PASSWORD. Without all four, assembleRelease produces an
// unsigned APK (fine for a local compile check, not installable as an
// update) instead of silently falling back to a per-machine debug key.
val releaseStoreFile: String? = System.getenv("RELEASE_STORE_FILE")
    ?: findProperty("RELEASE_STORE_FILE") as String?
val releaseStorePassword: String? = System.getenv("RELEASE_STORE_PASSWORD")
    ?: findProperty("RELEASE_STORE_PASSWORD") as String?
val releaseKeyAlias: String? = System.getenv("RELEASE_KEY_ALIAS")
    ?: findProperty("RELEASE_KEY_ALIAS") as String?
val releaseKeyPassword: String? = System.getenv("RELEASE_KEY_PASSWORD")
    ?: findProperty("RELEASE_KEY_PASSWORD") as String?
val hasReleaseSigning: Boolean = listOf(
    releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword,
).all { !it.isNullOrBlank() }

android {
    namespace = "com.easydev.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.easydev.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.0.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else null
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Bundled offline models (assets/models: Whisper ggml-tiny ~74 MB +
    // Piper fa_IR-amir ONNX ~60 MB, see domain/OfflineAssets.kt) are stored
    // uncompressed so they can be memory-mapped / extracted as-is and the
    // APK honestly carries the real model bytes.
    androidResources {
        noCompress += listOf("bin", "ggml", "onnx")
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.fragment:fragment-ktx:1.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Core Material icons only (small); domain glyphs are drawn in Glyphs.kt
    // instead of pulling the multi-MB material-icons-extended artifact.
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Google sign-in via Credential Manager (compileSdk 34 / minSdk 26 OK).
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-sse:4.12.0")

    // QR scanning (compile-safe, activity-result contract based)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM unit tests (Android stub throws "not mocked")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
