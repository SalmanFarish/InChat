import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    id("com.google.gms.google-services")
    id("net.mullvad.rust-android") version "0.11.1"
}


cargo {
    module = "../rust/inchat-crypto-core"
    libname = "inchat_crypto_core"
    targets = listOf("arm", "arm64", "x86", "x86_64")
    profile = "release"
    apiLevel = 26
}

val rustJniLibsDir = layout.buildDirectory.dir("rustJniLibs/android").get()
tasks.matching { it.name.matches(Regex("merge.*JniLibFolders")) }.configureEach {
    inputs.dir(rustJniLibsDir)
    dependsOn("cargoBuild")
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { stream -> load(stream) }
    }
}
val turnUsername: String = localProperties.getProperty("inchat.turn.username", "")
val turnCredential: String = localProperties.getProperty("inchat.turn.credential", "")

val releaseStoreFilePath: String? =
    localProperties.getProperty("inchat.storeFile")?.takeIf { it.isNotBlank() }
        ?: System.getenv("INCHAT_STORE_FILE")?.takeIf { it.isNotBlank() }
val releaseStorePassword: String? =
    localProperties.getProperty("inchat.storePassword")?.takeIf { it.isNotBlank() }
        ?: System.getenv("INCHAT_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeyAlias: String? =
    localProperties.getProperty("inchat.keyAlias")?.takeIf { it.isNotBlank() }
        ?: System.getenv("INCHAT_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val releaseKeyPassword: String? =
    localProperties.getProperty("inchat.keyPassword")?.takeIf { it.isNotBlank() }
        ?: System.getenv("INCHAT_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseStoreFile = releaseStoreFilePath?.let { file(it) }
val hasReleaseSigning = releaseStoreFile != null &&
    releaseStoreFile.exists() &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "com.example.inchat"
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.example.inchat"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField(
            "String",
            "TURN_USERNAME",
            "\"${turnUsername.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        )
        buildConfigField(
            "String",
            "TURN_CREDENTIAL",
            "\"${turnCredential.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        )
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true

            proguardFiles(
                getDefaultProguardFile(
                    "proguard-android-optimize.txt"
                ),
                "proguard-rules.pro"
            )
            if (turnUsername.isBlank() || turnCredential.isBlank()) {
                logger.warn(
                    "InChat TURN credentials (inchat.turn.username / inchat.turn.credential) are missing in local.properties; " +
                        "WebRTC calls behind strict NATs may fail to connect."
                )
            }
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                logger.warn(
                    "InChat release signing is not configured in local.properties or env vars; " +
                        "falling back to the debug keystore for local builds."
                )
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility =
            JavaVersion.VERSION_11

        targetCompatibility =
            JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

base {
    archivesName.set("InChat-v${android.defaultConfig.versionName}")
}

kotlin {
    compilerOptions {
        jvmTarget.set(
            org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
        )
    }
}

dependencies {

    // Local-first message storage
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    ksp(libs.androidx.room.compiler)
    kspAndroidTestDebug(libs.androidx.room.compiler)

    // Jetpack Navigation Compose
    // Stable Navigation Compose with predictive-back transition support.
    implementation(
        "androidx.navigation:navigation-compose:2.10.2"
    )

    // Compose & AndroidX Core
    implementation(
        platform(
            libs.androidx.compose.bom
        )
    )

    implementation(
        libs.androidx.activity.compose
    )

    implementation(
        libs.androidx.compose.material3
    )

    // Google Sans Flex is bundled locally in res/font/google_sans_flex.ttf (no downloadable font dep needed).

    implementation(
        libs.androidx.compose.ui
    )

    implementation(
        libs.androidx.compose.ui.graphics
    )

    implementation(
        libs.androidx.compose.ui.tooling.preview
    )

    implementation(
        libs.androidx.core.ktx
    )

    implementation(
        libs.androidx.lifecycle.runtime.ktx
    )

    // Material Icons Extended
    implementation(
        "androidx.compose.material:material-icons-extended"
    )

    // MVVM & ViewModel Compose
    implementation(
        "androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0"
    )

    // Jetpack DataStore Preferences
    implementation(
        "androidx.datastore:datastore-preferences:1.1.1"
    )

    // Kotlin coroutines support for Firebase Tasks (.await())
    implementation(
        "org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0"
    )

    // Firebase BoM
    implementation(
        platform(
            "com.google.firebase:firebase-bom:34.19.0"
        )
    )

    // Firebase Authentication
    implementation(
        "com.google.firebase:firebase-auth"
    )

    // Google sign-in through Android Credential Manager (Firebase Spark compatible)
    implementation(
        "androidx.credentials:credentials:1.3.0"
    )

    implementation(
        "androidx.credentials:credentials-play-services-auth:1.3.0"
    )

    implementation(
        "com.google.android.libraries.identity.googleid:googleid:1.1.1"
    )

    // Google Play Services Auth for Google Drive appDataFolder authorization
    implementation(
        "com.google.android.gms:play-services-auth:21.3.0"
    )

    // Biometric & device credential authentication for Chat Lock
    implementation(
        "androidx.biometric:biometric:1.1.0"
    )

    // Firebase Realtime Database
    implementation(
        "com.google.firebase:firebase-database"
    )

    // Firebase Cloud Messaging
    implementation(
        "com.google.firebase:firebase-messaging"
    )

    // Image loading (including animated GIFs)
    implementation(
        "io.coil-kt:coil-compose:2.7.0"
    )
    implementation(
        "io.coil-kt:coil-gif:2.7.0"
    )

    // 1-to-1 Peer-to-peer WebRTC audio calling
    implementation("io.getstream:stream-webrtc-android:1.3.10")

    // In-app CameraX preview & snap/video capture
    val cameraXVersion = "1.4.2"
    implementation("androidx.camera:camera-core:$cameraXVersion")
    implementation("androidx.camera:camera-camera2:$cameraXVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraXVersion")
    implementation("androidx.camera:camera-video:$cameraXVersion")
    implementation("androidx.camera:camera-view:$cameraXVersion")

    // Testing dependencies
    testImplementation(
        libs.junit
    )

    // Use a real org.json implementation in JVM tests instead of Android's
    // mockable platform stubs when exercising strict JSON protocol codecs.
    testImplementation("org.json:json:20240303")

    androidTestImplementation(
        platform(
            libs.androidx.compose.bom
        )
    )

    androidTestImplementation(
        libs.androidx.compose.ui.test.junit4
    )

    androidTestImplementation(
        libs.androidx.espresso.core
    )

    androidTestImplementation(
        libs.androidx.junit
    )

    debugImplementation(
        libs.androidx.compose.ui.test.manifest
    )

    debugImplementation(
        libs.androidx.compose.ui.tooling
    )
}