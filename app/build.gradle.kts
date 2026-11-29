plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    // Placeholder application id: permanent once published, owner decision OD-28 still open.
    namespace = "app.qayyid"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.qayyid"
        minSdk = 26 // owner decision D-7, to be confirmed after library and device testing
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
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
    defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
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

    testImplementation("junit:junit:4.13.2") // plain JVM unit tests under app/src/test
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
