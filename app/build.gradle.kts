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
        versionName = "0.0.1-scaffold"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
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
