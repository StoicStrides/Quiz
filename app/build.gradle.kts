plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.quid"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.quid"
        minSdk = 33
        targetSdk = 36
        // GitHub's run number, so every build installs over the previous one.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.$versionCode"
        // Every phone that can run this version of Android has a 64-bit ARM processor.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        // The key comes from GitHub secrets and never lives in the repo. Without it, builds are signed
        // with a throwaway key: they install, but not over a build with a different key.
        System.getenv("QUID_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = System.getenv("QUID_KEYSTORE_PASSWORD")
                keyAlias = "quid"
                keyPassword = System.getenv("QUID_KEYSTORE_PASSWORD")
            }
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
    buildFeatures { compose = true }
    // The models are half a gigabyte, so the tests do without them. SpeechTest reads them from the folder.
    if (gradle.startParameter.taskNames.none { "Test" in it }) sourceSets["debug"].assets.srcDir("src/release/assets")
    // The models are read straight out of the APK, which only works if they aren't squashed.
    androidResources { noCompress += listOf("onnx", "bin") }
    packaging { jniLibs.excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so") }
    // Otherwise the APK carries an encrypted list of its libraries that only Google can read.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            // Where the speech library for a computer is, for SpeechTest.
            providers.gradleProperty("quid.speech").orNull?.let { test.jvmArgs("-Djava.library.path=$it", "-Dquid.speech=$it", "-Dquid.seed=${providers.gradleProperty("quid.seed").getOrElse("11")}"); test.testLogging.showStandardStreams = true; test.maxHeapSize = "2g" }
        }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

check(file("src/main/assets/questions.tsv").exists()) {
    "The questions aren't built yet. See \"Build it yourself\" in README.md."
}
check(file("libs/sherpa-onnx.aar").exists() && file("src/release/assets/voice/voice.onnx").exists()) {
    "The voice isn't here yet. Run: sh voice/fetch.sh"
}
apply(from = rootProject.file("gradle/privacy.gradle.kts"))
