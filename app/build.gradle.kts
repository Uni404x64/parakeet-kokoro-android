plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.uni404.speechkit"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.uni404.speechkit"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Release signing: CI makes signing/release.p12 once, locked with the SIGNING_PASSWORD
    // repository secret, and reuses it so every build installs over the last one.
    // Without the password (forks, local builds) the APK gets the standard debug key.
    val ksFile = rootProject.file("signing/release.p12").takeIf { it.exists() }
    val ksPassword = System.getenv("SIGNING_PASSWORD")?.takeIf { it.isNotEmpty() }
    signingConfigs {
        if (ksFile != null && ksPassword != null) create("release") {
            storeFile = ksFile
            storeType = "pkcs12"
            storePassword = ksPassword
            keyAlias = "speechkit"
            keyPassword = ksPassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // yt-dlp's bundled Python needs real files on disk
        jniLibs.useLegacyPackaging = true
        // Leave these untouched: the QNN libs are prebuilt by Qualcomm, and the *.zip.so
        // files are really zip archives that yt-dlp and ffmpeg unpack at runtime.
        jniLibs.keepDebugSymbols += listOf("**/libQnn*.so", "**/libffmpeg.zip.so", "**/libpython.zip.so")
        resources.excludes += listOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    // sherpa-onnx (Kokoro TTS, Parakeet STT, Silero VAD). Downloaded by CI into app/libs.
    implementation(files("libs/sherpa-onnx.aar"))

    // yt-dlp on Android (bundles Python + QuickJS, used only for YouTube)
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    // One ffmpeg for both: yt-dlp merging and MP3 / M4A export of Kokoro audio
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    // .tar.bz2 model archives
    implementation("org.apache.commons:commons-compress:1.27.1")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
