import java.security.KeyFactory
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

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
        applicationId = "app.qayyed"
        minSdk = 26 // owner decision D-7, to be confirmed after library and device testing
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.0-test.3"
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
    // An AAB does per-ABI delivery itself, and AGP's bundle task fails ("Sequence contains more than
    // one matching element") when ABI splits are on, so splits apply to APK builds only.
    val bundleRequested = gradle.startParameter.taskRequests.any { req -> req.args.any { it.contains("bundle", ignoreCase = true) } }
    splits {
        abi {
            isEnable = !bundleRequested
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
    sourceSets {
        // One copy of the pad-trace reading (app.qayyid.ui.PadLog) for both the JVM test that pins its cases and the instrumented test
        // that reads the pad. It is not production code: nothing in the app uses it, and it stays out of src/main.
        getByName("test").java.srcDir("src/testShared/kotlin")
        getByName("androidTest").java.srcDir("src/testShared/kotlin")
    }
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // A hard limit per instrumented test. The emulator has wedged inside a single test before and cost the
        // whole job: the runner fails that test and moves on instead of stalling the suite. One place, every test.
        // The cap is headroom above the heaviest case as measured on a loaded runner, not a bound anyone measured. The UI
        // waits in ScreensTest do not run under their own 20 s bound, so the suite is slow: cashbookEntriesAndTiles (the
        // relaunch after a corrupted cashbook) took 232.3 s in run 48686661205, 240.8 s in run 48713333070 where the old
        // 240 s cap failed it, 253.16 s at ae1c8f7 and 238.07 s at d84da02; sweepScenarios is next at 159.3 s. It was raised
        // from 240 s to 300 s when the heaviest case measured 171.5 s, and the headroom that left is gone: in run 48850233431
        // the same test ran 300.792 s against a 300 s cap and failed by eight tenths of a second, on a leg whose whole suite
        // ran 58% slower than the run forty minutes before it (1596.76 s to 2521.77 s), so the emulator was the variable.
        // Seven minutes restores the headroom that 240 s gave 171.5 s and still names a real hang instead of paying 900 s.
        testInstrumentationRunnerArguments["timeout_msec"] = "420000"
    }
    buildFeatures { compose = true }
    lint { abortOnError = true; warningsAsErrors = false }
}

// OD-13 guard: a malformed licence public key must fail the RELEASE build here, never reach a phone.
// LicenseKeys decodes the string during object initialisation, so a bad value reaches the phone as
// ExceptionInInitializerError, an Error that a catch of Exception never sees, on first launch after unlock.
// The check is a parse, never a length: the string must base64-decode and parse as an X.509 P-256 EC
// public key, which accepts any valid formatting and rejects anything else. Blank stays allowed here:
// empty means no licence works, and the tag-build gate owns the blank case.
val verifyLicenseKeyFormat = tasks.register("verifyLicenseKeyFormat") {
    val src = file("src/main/kotlin/app/qayyid/data/LicenseManager.kt")
    inputs.file(src)
    doLast {
        val found = src.readLines().withIndex().firstNotNullOfOrNull { (i, line) ->
            Regex("""K1_PUBLIC_SPKI_B64\s*=\s*"([^"]*)"""").find(line)?.let { (i + 1) to it.groupValues[1] }
        } ?: throw GradleException("$src: K1_PUBLIC_SPKI_B64 not found; the release build has nothing to check, refusing.")
        val (lineNo, value) = found
        if (value.isNotBlank()) {
            try {
                val bytes = Base64.getDecoder().decode(value)
                val key = KeyFactory.getInstance("EC")
                    .generatePublic(X509EncodedKeySpec(bytes))
                val ec = key as ECPublicKey
                val field = ec.params.curve.field
                require(field is ECFieldFp && field.p.bitLength() == 256) { "not a P-256 key" }
            } catch (e: Exception) {
                throw GradleException(
                    "Bad licence key at app/src/main/kotlin/app/qayyid/data/LicenseManager.kt:$lineNo: " +
                    "the string does not parse as an EC public key (${e.message}). " +
                    "It must be one line of base64 inside the quotes, exactly the line printed by " +
                    "`qayyid-issuer public` (an X.509 SubjectPublicKeyInfo P-256 public key): no spaces, " +
                    "no newlines, nothing added or trimmed. Left as it is, this string crashes the phone " +
                    "on first launch after unlock."
                )
            }
        }
    }
}
// Release variant only: assembleRelease and bundleRelease run preReleaseBuild, debug builds never do,
// so ordinary work is never blocked by this check.
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(verifyLicenseKeyFormat) }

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
    // Espresso.closeSoftKeyboard only: a keyboard left up by one step squeezes the window until a row cannot be brought into
    // view. The IME's own close, never Back, which is the screen's own back.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

/**
 * Writes this module's compile classpaths to files, so a local check can compile a touched file against exactly the
 * jars the module compiles against (ci/ktcheck.py). The head is written beside them: a classpath from another commit
 * would report errors that do not exist and miss ones that do, so the check refuses a stale one rather than guessing.
 *
 * Resolved through the variant API rather than by resolving the configuration by name: a plain resolve cannot choose
 * between a project dependency's variants ("the consumer didn't ask for artifactType android-classes-jar").
 */
val classpathTasks = mutableListOf<String>()
androidComponents {
    onVariants { variant ->
        if (variant.name != "debug" && variant.name != "debugAndroidTest") return@onVariants
        val at = variant.androidTest
        val components = listOfNotNull(variant.name to variant.compileConfiguration, at?.name?.let { it to it.let { _ -> at.compileConfiguration } })
        for ((name, cfg) in components) {
        val files = cfg.incoming.artifactView {
            attributes { attribute(org.gradle.api.attributes.Attribute.of("artifactType", String::class.java), "android-classes-jar") }
        }.files
        val taskName = "writeCompileClasspath" + name.replaceFirstChar { it.uppercase() }
        tasks.register(taskName) {
            // Build the artifacts this classpath is made of: from a fresh clone the project dependencies have no jar yet, and
            // resolving the configuration alone then fails with "File/directory does not exist: core/domain/build/libs/domain.jar".
            dependsOn(files)
            val out = layout.buildDirectory
            doLast {
                out.get().asFile.mkdirs()
                File(out.get().asFile, "compileClasspath-" + name + ".txt")
                    .writeText(files.files.joinToString("\n") { it.absolutePath })
                val head = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.get().trim()
                File(out.get().asFile, "compileClasspath-head.txt").writeText(head)
                println("writeCompileClasspath: " + name + " -> " + files.files.size + " entries at " + head)
            }
        }
        classpathTasks += taskName
        }
    }
}
tasks.register("writeCompileClasspath") {
    dependsOn(classpathTasks)
}
