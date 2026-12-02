plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    // Placeholder application id: permanent once published, owner decision OD-28 still open.
    namespace = "app.qayyid"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.qayyid"
        minSdk = 26 // owner decision D-7, to be confirmed after library and device testing
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.0-test.2"
    }
    // Release signing reads ONLY from environment variables. No keystore file, alias or password is stored in the repo.
    // Set all four to sign (see docs/release/UPLOAD_KEYSTORE_GUIDE_AR.md); if any is missing the release build is left unsigned.
    val ksFile = System.getenv("QAYYID_KEYSTORE_FILE")
    val ksPass = System.getenv("QAYYID_KEYSTORE_PASSWORD")
    val keyAliasEnv = System.getenv("QAYYID_KEY_ALIAS")
    val keyPass = System.getenv("QAYYID_KEY_PASSWORD")
    val canSign = !ksFile.isNullOrBlank() && !ksPass.isNullOrBlank() && !keyAliasEnv.isNullOrBlank() && !keyPass.isNullOrBlank()
    signingConfigs {
        if (canSign) create("release") {
            storeFile = file(ksFile!!)
            storePassword = ksPass
            keyAlias = keyAliasEnv
            keyPassword = keyPass
        }
    }
    // The phone build ships two ABIs, not four: libsqlcipher is 21.6 MB across x86_64, arm64, x86 and v7a, and no phone
    // loads x86 or x86_64. arm64-v8a first (every phone since about 2016), armeabi-v7a as the fallback for an older one.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (canSign) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // A hard limit per instrumented test. The emulator has wedged inside a single test before and cost the
        // whole job: the runner fails that test and moves on instead of stalling the suite. One place, every test.
        testInstrumentationRunnerArguments["timeout_msec"] = "900000"
    }
    buildFeatures { compose = true }
    lint { abortOnError = true; warningsAsErrors = false }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:database"))
    implementation(project(":core:export"))
    // the database module hides Room, but its types appear in our signatures
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.compose.foundation:foundation")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.biometric:biometric:1.1.0") // fingerprint unlock (BiometricPrompt, class 3 only); brings androidx.fragment
    // biometric 1.1.0 pins androidx.fragment 1.2.5, whose FragmentActivity rejects the request codes activity 1.9.x hands out
    // ("Can only use lower 16 bits for requestCode"), so every save/open-file launch threw. 1.8.5 has no such check.
    implementation("androidx.fragment:fragment:1.8.5")

    testImplementation("junit:junit:4.13.2") // plain JVM unit tests under app/src/test
    testImplementation("org.robolectric:robolectric:4.14.1") // AllocationRuleTest runs Store against an in-memory Room database
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
