import java.security.MessageDigest
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// v2.7: built-in Telegram developer API credentials (never logged). Order: -PGD_API_ID/-PGD_API_HASH,
// local.properties, then rootProject keystore/telegram_api.properties (kept out of the shipped project zip).
// Absent → 0 / "" and the app falls back to the v2.6 "enter your own api_id/api_hash" login step.
fun gdApiValue(key: String): String {
    (project.findProperty(key) as String?)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    for (f in listOf(rootProject.file("local.properties"), rootProject.file("keystore/telegram_api.properties"))) {
        if (!f.isFile) continue
        val p = Properties()
        runCatching { f.inputStream().use { p.load(it) } }
        p.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return ""
}
val gdApiId: Int = gdApiValue("GD_API_ID").toIntOrNull()?.takeIf { it > 0 } ?: 0
// v2.8: Private link share bot username (no "@"). -PGD_SHARE_BOT=... or local.properties or keystore/telegram_api.properties.
// v2.9.18 (Kanha 2:15 PM "share link kaha gaya"): 2.9.17 shipped with this EMPTY, which hid "Share link" and
// "Share bots: N active". Now: not set → the primary bot GhostDriveShareBot; set but not a valid bot name → the build FAILS.
val gdShareBotDefault = "GhostDriveShareBot"
val gdShareBot: String = gdApiValue("GD_SHARE_BOT").removePrefix("@").filter { it.isLetterOrDigit() || it == '_' }.take(32)
    .ifEmpty { gdShareBotDefault }
    .also {
        if (!Regex("^[A-Za-z][A-Za-z0-9_]{2,30}[Bb][Oo][Tt]$").matches(it))
            throw GradleException("GD_SHARE_BOT='$it' is not a valid Telegram bot username (must end in 'bot'). Share link would be hidden — fix GD_SHARE_BOT.")
    }
val gdApiHash: String = gdApiValue("GD_API_HASH").filter { it.isLetterOrDigit() }.let { if (gdApiId > 0 && it.length >= 16) it else "" }

android {
    namespace = "com.ghostsensei.drive"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ghostsensei.driveweb"
        manifestPlaceholders["ghostAppLabel"] = "Ghost Drive"
        manifestPlaceholders["ghostPlayerLabel"] = "Ghost Player"
        manifestPlaceholders["ghostPopupLabel"] = "Ghost Pop-up"
        buildConfigField("String", "APP_LABEL", "\"Ghost Drive\"")
        buildConfigField("String", "EXPORT_FOLDER", "\"GhostDrive\"")
        buildConfigField("boolean", "LEGACY_UPDATE_CHANNEL", "false")
        // Public certificate hash only. The new app must not trust or impersonate the old signer.
        val newSigner = (project.findProperty("GD_PARALLEL_CERT_SHA256") as String?).orEmpty().lowercase()
        require(newSigner.isEmpty() || newSigner.matches(Regex("[0-9a-f]{64}"))) { "Invalid new-app certificate SHA-256" }
        buildConfigField("String", "PARALLEL_CERT_SHA256", "\"$newSigner\"")
        minSdk = 26
        targetSdk = 34
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 93
        versionName = "2.9.71"
        // v2.7.2: arm64-v8a + armeabi-v7a (old 32-bit phones). ABI splits below give one APK per ABI (each < 30 MB)
        // plus a universal APK (both ABIs) for WhatsApp sharing. x86/x86_64 are dropped in packaging.
        vectorDrawables { useSupportLibrary = true }
        buildConfigField("int", "GD_API_ID", (if (gdApiHash.isNotEmpty()) gdApiId else 0).toString())
        buildConfigField("String", "GD_API_HASH", "\"" + gdApiHash + "\"")
        buildConfigField("String", "SHARE_BOT_USERNAME", "\"" + gdShareBot + "\"")
    }

    signingConfigs {
        // Original-line release signing. The key itself is NOT in this project (it is in GhostDrive_SIGNING_KEY.zip).
        // Put ghost.jks in keystore/ and the passwords in keystore/keystore.properties,
        // or pass them as environment variables GD_STORE_FILE / GD_STORE_PASSWORD / GD_KEY_ALIAS / GD_KEY_PASSWORD.
        // Keep this key and its passwords local, never in the private source-validation workflow.
        create("ghost") {
            val kp = Properties()
            rootProject.file("keystore/keystore.properties").takeIf { it.isFile }?.inputStream()?.use { kp.load(it) }
            fun sv(k: String): String? = (System.getenv(k) ?: kp.getProperty(k))?.trim()?.takeIf { it.isNotEmpty() }
            val ks = sv("GD_STORE_FILE")?.let { rootProject.file(it) }  // absolute paths work too
                ?: rootProject.file("keystore/ghost.jks")
            val storePw = sv("GD_STORE_PASSWORD")
            if (ks.exists() && storePw != null) {
                storeFile = ks
                storePassword = storePw
                keyAlias = sv("GD_KEY_ALIAS") ?: "ghostavatar"
                keyPassword = sv("GD_KEY_PASSWORD") ?: storePw
            }
        }
    }

    buildTypes {
        debug {
            val s = signingConfigs.getByName("ghost")
            if (s.storeFile != null) signingConfig = s
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
        }
        release {
            val s = signingConfigs.getByName("ghost")
            // Keystore absent (CI) -> release stays unsigned here; signed locally with ghost.jks after validation.
            signingConfig = s.takeIf { it.storeFile != null }
            isDebuggable = false
            // Shrink-only (see proguard-rules.pro: -dontobfuscate -dontoptimize, app/TDLib/Media3/MediaPipe kept whole).
            // Without it the APK is 44 MB (32 MB even arm64-only), over the 30 MB WhatsApp limit.
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi"
        )
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    splits {
        abi {
            isEnable = !providers.gradleProperty("gdInstrumentation").isPresent
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
        jniLibs {
            useLegacyPackaging = true
            // UI-only instrumentation runs without native engines on the x86 hosted emulator.
            // Release builds never pass this property and retain their original ARM libraries.
            if (providers.gradleProperty("gdInstrumentation").isPresent) {
                if (providers.gradleProperty("gdVoiceNativeProof").isPresent)
                    excludes += listOf("lib/arm64-v8a/**", "lib/armeabi-v7a/**")
                else excludes += "**/*.so"
            } else excludes += listOf("lib/x86/**", "lib/x86_64/**")
        }
    }
    // This expensive fixture-backed proof does not belong to the stripped UI suite.
    if (providers.gradleProperty("gdVoiceNativeProof").isPresent) {
        sourceSets.getByName("androidTest").java.srcDir("src/voiceProofAndroidTest/java")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            // v2.9.7: GD_SHOTS=<dir> makes TermsV297Test save screenshots of the agreement screen
            all { it.systemProperty("gd.shots", System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: project.layout.buildDirectory.dir("qualification-shots").get().asFile.absolutePath); it.systemProperty("gd.themes", System.getenv("GD_THEMES") ?: ""); it.systemProperty("gd.keyfile", System.getenv("GD_KEYFILE") ?: "") }
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi", "UnsafeOptInUsageError")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// v2.9.46 CI diagnostics + recovery: three runs died mid-testDebugUnitTest with "The operation was canceled"
// (conclusion Failure, no actor). Hypothesis (unproven): the single shared test JVM accumulates native (skia)
// memory across 150+ Robolectric classes until the runner dies; last STARTED line each time was in a heavy
// render region that passes standalone on the same Ubuntu 26 image. STARTED events name the in-flight test;
// forkEvery=1 gives each class a fresh JVM so native memory cannot accumulate.
// v2.9.47: maxParallelForks=1 - two full-suite runs on 64684fc stopped with a runner shutdown signal (no actor,
// no FAILED lines) inside the heavy render region; cause unproven, memory only a hypothesis. One fork halves
// concurrent JVM/native load (app behavior unchanged; build-only). If runs still stop, treat as disproven.
tasks.withType<Test>().configureEach {
    testLogging { events("STARTED", "FAILED", "SKIPPED") }
    timeout.set(Duration.ofMinutes(30))   // task-level bound (Gradle Test.timeout is NOT per-test); suite is ~10-30 min with forking
    forkEvery = 1
    maxParallelForks = 1
}

// Official fixed runtime. Download only at build time, with size and SHA256 verification.
val sherpaAar = layout.buildDirectory.file("verified-libs/sherpa-onnx-2.0.2.aar")
val prepareSherpa by tasks.registering {
    outputs.file(sherpaAar)
    outputs.upToDateWhen { false } // Verify a reused local artifact, too.
    doLast {
        val target = sherpaAar.get().asFile
        fun valid(file: File): Boolean = file.isFile && file.length() == 52_321_252L &&
            MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                .joinToString("") { "%02x".format(it) } == "6420cfb86c2ef8462dadd77b2202b7430487bdfb2bc715e9ce2864871209a80e"
        if (!valid(target)) {
            target.parentFile.mkdirs()
            val temp = File(target.path + ".part")
            try {
                URL("https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.2/sherpa-onnx-2.0.2.aar")
                    .openConnection().apply { connectTimeout = 30_000; readTimeout = 120_000 }
                    .getInputStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                check(valid(temp)) { "sherpa-onnx runtime checksum mismatch" }
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
        }
    }
}

dependencies {
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation(files(sherpaAar).builtBy(prepareSherpa))
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("commons-io:commons-io:2.16.1")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    // v2.7: MPImage (photo input for the Smart chat model). Java only, no native libs; was pulled in by the removed image generator.
    implementation("com.google.mediapipe:tasks-core:0.10.26.1") {
        exclude(group = "com.google.auto.value", module = "auto-value")
    }
    implementation(libs.mediapipe.tasks.genai) {
        // auto-value is an annotation *processor* (shaded compiler jar, several MB of dex); not needed at runtime.
        exclude(group = "com.google.auto.value", module = "auto-value")
    }
    // v2.4 on-device editing: TFLite runtime for Real-ESRGAN upscaling (model downloaded on first use),
    // ML Kit subject segmentation (model delivered by Google Play services on first use, not bundled).
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    // v2.5: on-device image labels for "is video mein kya hai" (model delivered by Play services, tiny APK cost)
    implementation("com.google.android.gms:play-services-mlkit-image-labeling:16.0.8")
    // v2.6 "is photo mein kya hai": text (OCR) + face count, thin Play-services clients (models come from Play services)
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("com.google.android.gms:play-services-mlkit-face-detection:17.1.0")
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.security.crypto)
    implementation("com.github.tdlibx:td:1.8.56")
    implementation("androidx.webkit:webkit:1.12.1")

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.work.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
