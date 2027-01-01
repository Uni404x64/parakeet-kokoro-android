plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

android {
    namespace = "com.uni404.speechkit"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.uni404.speechkit"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        ndk { abiFilters += listOf("arm64-v8a") }
        // Shown in the app so testers always know which build they're on
        buildConfigField("int", "BUILD_NUMBER", (System.getenv("GITHUB_RUN_NUMBER") ?: "0"))
        buildConfigField("String", "GIT_SHA", "\"" + (System.getenv("GITHUB_SHA")?.take(7) ?: "local") + "\"")
    }

    // Release signing: CI writes the keystore from the SIGNING_KEYSTORE_BASE64 Actions
    // secret to a temp file and passes its path in SIGNING_KEYSTORE, with the password in
    // SIGNING_PASSWORD. Nothing secret is in git. Without them (forks, local builds) the
    // APK gets the standard debug key.
    val ksFile = System.getenv("SIGNING_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // ONNX Runtime's Java bridge for the natural reader (scripts/fetch-tts-deps.sh). It runs on
    // the libonnxruntime.so sherpa-onnx already ships, the same 1.28.2 build.
    sourceSets["main"].jniLibs.srcDir("ortlibs")

    // The YouTube runtime CI builds from upstream sources (scripts/build-ytdlp-runtime.sh):
    // Python, the launcher, QuickJS and FFmpeg as programs, the standard library and yt-dlp as assets.
    sourceSets["main"].jniLibs.srcDir("ytrt/jni")
    sourceSets["main"].assets.srcDir("ytrt/assets")

    packaging {
        // The launcher, FFmpeg and QuickJS are programs the app starts, so they must be real
        // files in the native library folder.
        jniLibs.useLegacyPackaging = true
        // Leave the QNN libs untouched: they are prebuilt by Qualcomm.
        jniLibs.keepDebugSymbols += listOf("**/libQnn*.so")
        resources.excludes += listOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    // sherpa-onnx (Kokoro TTS, Parakeet STT, Silero VAD). Downloaded by CI into app/libs.
    implementation(files("libs/sherpa-onnx.aar"))
    // Kokoro straight on ONNX Runtime (same 1.28.2 build as sherpa's), Java API only
    implementation(files("libs/onnxruntime-1.28.2.jar"))


    // .tar.bz2 model archives
    implementation("org.apache.commons:commons-compress:1.27.1")

    val composeBom = platform("androidx.compose:compose-bom:2026.05.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Clip editor: player, trim export, thumbnails (needs compileSdk 36, Kotlin 2.2)
    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    // Clip's media notification and lock-screen controls (MediaSession + MediaSessionService)
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-ui-compose:$media3")
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-inspector-frame:$media3")

    // Fast JVM unit tests (History recovery, download resume). Real org.json, since the
    // Android one is only a stub off the phone.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Android-runtime tests (the Edge Drawer overlay owners) without a phone.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}

// Name every unit test in the CI log, so a run that silently tests nothing is visible.
tasks.withType<Test>().configureEach {
    testLogging { events("passed", "skipped", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
