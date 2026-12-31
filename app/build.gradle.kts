plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "com.whopclips.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.whopclips.app"
        minSdk = 28
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // phones are arm64; the emulator used for testing is x86_64
        ndk { abiFilters += (System.getenv("APP_ABI") ?: "arm64-v8a").split(",") }
    }
    buildTypes {
        release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17"; freeCompilerArgs += "-Xskip-metadata-version-check" }
    androidResources { noCompress += listOf("onnx", "mp4") }
    packaging { jniLibs { excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so") } }
    lint { checkReleaseBuilds = false; abortOnError = false }
}

dependencies {
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")
    implementation("com.google.mlkit:face-detection:16.1.7")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
