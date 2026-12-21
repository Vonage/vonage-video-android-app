import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.dagger.hilt)
    alias(libs.plugins.sonarqube)
    alias(libs.plugins.kover)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.play.publisher)
    alias(libs.plugins.stability.analyzer)
    alias(libs.plugins.androidx.baselineprofile)
    id("com.vonage.json-config")
}

// Baseline profile tasks build the plugin's nonMinifiedRelease/benchmarkRelease variants, which have
// no google-services.json, so they must not trigger the Firebase plugins.
val isReleaseBuild = gradle.startParameter.taskNames.any { task ->
    task.contains("Release", ignoreCase = true) &&
        listOf("BaselineProfile", "Benchmark", "NonMinified").none { task.contains(it, ignoreCase = true) }
}
if (isReleaseBuild) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

val configProps = Properties()
val configFile = rootProject.file("gradle/generated-config.properties")
if (configFile.exists()) {
    configFile.inputStream().use { configProps.load(it) }
}

// Okta OIDC credentials — only needed when authSettings.allowAuthentication is true.
// Loaded from local.properties, overridable via environment variables (CI/CD).
val localProps = Properties()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) {
    localPropsFile.inputStream().use { localProps.load(it) }
}

// Store release signing comes from .sign/keystore.properties (written by publish-play-store.yml).
// Without it, release packaging fails unless -Pvonage.debugSignedRelease=true opts in to the
// committed debug key for non-store builds, such as the Maestro CI build.
val keystorePropsFile = rootProject.file(".sign/keystore.properties")
val requiredKeystoreKeys = listOf("keystore", "storePassword", "keyAlias", "keyPassword")
val debugSignedRelease = providers.gradleProperty("vonage.debugSignedRelease").orNull.toBoolean()
val keystoreProps = if (keystorePropsFile.exists()) {
    Properties().apply { keystorePropsFile.inputStream().use { load(it) } }
} else {
    null
}
val missingKeystoreKeys = keystoreProps?.let { props ->
    requiredKeystoreKeys.filter { props.getProperty(it).isNullOrBlank() }
}.orEmpty()
val storeKeystoreProps = keystoreProps?.takeIf { missingKeystoreKeys.isEmpty() }
val storeSigningConfigured = storeKeystoreProps != null
val releaseSigningError: String? = when {
    missingKeystoreKeys.isNotEmpty() ->
        "Release signing is misconfigured: .sign/keystore.properties has no value for " +
            "${missingKeystoreKeys.joinToString()}. Fill them in, or delete the file to sign a " +
            "non-store build with -Pvonage.debugSignedRelease=true."
    keystoreProps == null && !debugSignedRelease ->
        "Release signing is not configured: .sign/keystore.properties is missing. Add it with " +
            "${requiredKeystoreKeys.joinToString()} to build a store release, or pass " +
            "-Pvonage.debugSignedRelease=true to sign a non-store build with the committed debug key."
    else -> null
}
val storePublishError: String? = releaseSigningError ?: if (!storeSigningConfigured) {
    "Publishing needs the store keystore in .sign/keystore.properties. " +
        "-Pvonage.debugSignedRelease=true only signs non-store builds."
} else {
    null
}

android {
    namespace = "com.vonage.android"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.vonage.android"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // NOTE: The following versionCode and versionName are placeholders.
        // Actual values are set dynamically by the GitHub Actions workflow during CI/CD.
        versionCode = 160
        versionName = "1.6.0"

        testInstrumentationRunner = "com.vonage.android.HiltTestRunner"
        testInstrumentationRunnerArguments["clearPackageData"] = "true"

        // OpenTok SDK version
        buildConfigField("String", "OPENTOK_SDK_VERSION", "\"${libs.versions.opentokAndroidSdk.get()}\"")

        // Set up base API URL
        val baseApiUrl = configProps.getProperty("vonage.baseApiUrl", "")
        buildConfigField("String", "API_URL", "\"$baseApiUrl\"")
        // App Link filters match on the bare host, so strip the scheme, any path and any port.
        manifestPlaceholders["hostName"] = baseApiUrl.substringAfter("://").substringBefore("/").substringBefore(":")
        // Cleartext is only allowed when the backend itself is plain HTTP, e.g. the local backend the
        // CI E2E jobs run on http://10.0.2.2 (scripts/local-auth-backend.sh). An https URL keeps it off.
        manifestPlaceholders["usesCleartextTraffic"] = baseApiUrl.startsWith("http://").toString()

        // Default capture resolution: the SDK only offers fixed presets. Other values fall back to
        // 640x480 at runtime (Config.parseCaptureResolution), matching iOS.
        val supportedResolutions = setOf("352x288", "640x480", "1280x720", "1920x1080")
        val defaultResolution = configProps.getProperty("vonage.video.default_resolution", "640x480")
        if (defaultResolution !in supportedResolutions) {
            logger.warn(
                "w: videoSettings.defaultResolution '$defaultResolution' is not supported on Android; " +
                    "using 640x480. Supported: ${supportedResolutions.joinToString()}"
            )
        }

        // Chat feature
        val chatProperty = configProps.getProperty("vonage.meetingRoom.allow_chat", "true")
        buildConfigField("boolean", "FEATURE_CHAT_ENABLED", "$chatProperty")
        missingDimensionStrategy("chat", chatProperty.toEnabledString())

        // Reactions feature
        val reactionsProperty = configProps.getProperty("vonage.meetingRoom.allow_emojis", "true")
        buildConfigField("boolean", "FEATURE_REACTIONS_ENABLED", "$reactionsProperty")
        missingDimensionStrategy("reactions", reactionsProperty.toEnabledString())

        // Archiving has no flavor: recording and transcription are each gated at runtime by their
        // own config key, MeetingRoomFeature, and the VonageArchiving instance.
        val archivingProperty = configProps.getProperty("vonage.meetingRoom.allow_archiving", "true")
        buildConfigField("boolean", "FEATURE_ARCHIVING_ENABLED", "$archivingProperty")

        // Captions feature
        val captionsProperty = configProps.getProperty("vonage.meetingRoom.allow_captions", "true")
        buildConfigField("boolean", "FEATURE_CAPTIONS_ENABLED", "$captionsProperty")
        missingDimensionStrategy("captions", captionsProperty.toEnabledString(), captionsProperty.toModuleFlavorString("captions"))

        // Screensharing feature
        val screenSharingProperty = configProps.getProperty("vonage.meetingRoom.allow_screen_share", "true")
        buildConfigField("boolean", "FEATURE_SCREENSHARING_ENABLED", "$screenSharingProperty")
        missingDimensionStrategy(
            "screensharing",
            screenSharingProperty.toEnabledString(),
            screenSharingProperty.toModuleFlavorString("screensharing"),
        )

        // Background (video) effects feature
        val videoFxProperty = configProps.getProperty("vonage.video.allow_background_effects", "true")
        buildConfigField("boolean", "FEATURE_VIDEO_EFFECTS_ENABLED", "$videoFxProperty")
        missingDimensionStrategy("videofx", videoFxProperty.toEnabledString())

        // Audio effects feature
        val audioFxProperty = configProps.getProperty("vonage.audio.allow_advanced_noise_suppression", "true")
        buildConfigField("boolean", "FEATURE_AUDIO_EFFECTS_ENABLED", "$audioFxProperty")
        missingDimensionStrategy("audiofx", audioFxProperty.toEnabledString())

        // Settings feature
        val settingsProperty = configProps.getProperty("vonage.meetingRoom.allow_settings", "true")
        buildConfigField("boolean", "FEATURE_SETTINGS_ENABLED", "$settingsProperty")
        missingDimensionStrategy("settings", settingsProperty.toEnabledString())

        // Authentication (Okta) feature — disabled by default
        val authProperty = configProps.getProperty("vonage.auth.allow_authentication", "false")
        buildConfigField("boolean", "FEATURE_AUTHENTICATION_ENABLED", "$authProperty")
        missingDimensionStrategy("okta", authProperty.toEnabledString())
        if (authProperty.toBoolean()) {
            // okta-mobile-kotlin requires API 26+; only raised when authentication is enabled
            minSdk = 26
        }

        // Okta OIDC configuration (see docs/AUTHENTICATION.md); empty when not configured
        val oktaSignInRedirectUri = oktaSecret("OKTA_SIGN_IN_REDIRECT_URI")
        buildConfigField("String", "OKTA_ISSUER_URL", "\"${oktaSecret("OKTA_ISSUER_URL")}\"")
        buildConfigField("String", "OKTA_CLIENT_ID", "\"${oktaSecret("OKTA_CLIENT_ID")}\"")
        buildConfigField("String", "OKTA_SIGN_IN_REDIRECT_URI", "\"$oktaSignInRedirectUri\"")
        buildConfigField("String", "OKTA_SCOPE", "\"${oktaSecret("OKTA_SCOPE")}\"")

        // The OIDC callback arrives as a verified App Link, the same way iOS receives it
        // through its `applinks:` entitlement. The Okta SDK's own redirect intent-filter can
        // only express a scheme, so it is pinned to an inert one and the real https filter is
        // declared in vonage-feature-okta/src/enabled/AndroidManifest.xml from the host and
        // path below. A custom-scheme redirect URI still works: the SDK filter then handles it
        // and the https filter is pointed at an unroutable host.
        val isHttpsRedirect = oktaSignInRedirectUri.startsWith("https://", ignoreCase = true)
        manifestPlaceholders["webAuthenticationRedirectScheme"] = if (isHttpsRedirect) {
            "com.vonage.android.okta.unused"
        } else {
            oktaSignInRedirectUri.substringBefore(":", "").ifBlank { "com.vonage.android" }
        }
        val redirectAuthority = oktaSignInRedirectUri.substringAfter("://", "")
        manifestPlaceholders["oktaRedirectHost"] = if (isHttpsRedirect) {
            redirectAuthority.substringBefore("/")
        } else {
            "okta-redirect.invalid"
        }
        manifestPlaceholders["oktaRedirectPath"] = if (isHttpsRedirect) {
            "/" + redirectAuthority.substringAfter("/", "")
        } else {
            "/okta-callback"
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
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all { it.useJUnitPlatform() }
        }
        animationsDisabled = true
        managedDevices {
            localDevices {
                create("pixel") {
                    device = "Pixel 2"
                    apiLevel = 34
                    systemImageSource = "aosp-atd"
                }
            }
        }
    }

    signingConfigs {
        getByName("debug") {
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storeFile = rootProject.file(".sign/debug.keystore.jks")
            storePassword = "android"
        }
        storeKeystoreProps?.let { props ->
            create("release") {
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
                storeFile = rootProject.file(props.getProperty("keystore"))
                storePassword = props.getProperty("storePassword")
            }
        }
    }

    // Maestro E2E launch-argument hooks (see util/E2eTestFlags.kt): always on in debug; in release
    // only when the Maestro CI build passes -Pvonage.e2eHooks=true, so store builds ignore them.
    val e2eHooksInRelease = providers.gradleProperty("vonage.e2eHooks").orNull.toBoolean()

    buildTypes {
        debug {
            buildConfigField("boolean", "E2E_HOOKS_ENABLED", "true")
            versionNameSuffix = "-DEBUG"
            applicationIdSuffix = ".debug"
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            buildConfigField("boolean", "E2E_HOOKS_ENABLED", "$e2eHooksInRelease")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Unset on error: the baseline profile build types then use the debug key, and
            // checkReleaseSigning fails the release packaging tasks.
            signingConfig = when {
                releaseSigningError != null -> null
                storeSigningConfigured -> signingConfigs.getByName("release")
                else -> signingConfigs.getByName("debug")
            }
        }
    }

    composeCompiler {
        reportsDestination = layout.buildDirectory.dir("compose_compiler")
        metricsDestination = layout.buildDirectory.dir("compose_compiler")
    }

    sourceSets.configureEach {
        kotlin.srcDir(layout.buildDirectory.dir("generated/source/jsonConfig").get())
    }
}

play {
    serviceAccountCredentials.set(rootProject.file(".sign/service_account.json"))
    track.set("production")
    releaseStatus.set(com.github.triplet.gradle.androidpublisher.ReleaseStatus.COMPLETED)
    artifactDir.set(file("build/outputs/bundle/release"))
    defaultToAppBundles.set(true)
}

dependencies {
    implementation(project(":vonage-meeting-room"))
    implementation(project(":vonage-video-ui-compose"))
    implementation(project(":vonage-video-core"))
    implementation(project(":vonage-feature-chat"))
    implementation(project(":vonage-feature-archiving"))
    implementation(project(":vonage-feature-screensharing"))
    implementation(project(":vonage-feature-reactions"))
    implementation(project(":vonage-feature-video-effects"))
    implementation(project(":vonage-feature-audio-effects"))
    implementation(project(":vonage-feature-captions"))
    implementation(project(":vonage-feature-okta"))
    implementation(project(":vonage-feature-settings"))
    implementation(project(":vonage-audio-selector"))
    implementation(project(":vonage-android-logger"))
    implementation(project(":vonage-vera-api-client"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.hilt.android)
    implementation(libs.androidx.navigation.runtime.android)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.okhttp)
    implementation(libs.androidx.adaptive)
    implementation(libs.androidx.adaptive.layout)
    implementation(libs.androidx.adaptive.navigation)
    implementation(libs.accompanist.permissions)
    implementation(libs.androidx.datastore.preferences.core)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    ksp(libs.hilt.android.compiler)
    // InApp Updates
    implementation(libs.app.update)
    implementation(libs.app.update.ktx)

    // Firebase Crashlytics - Only in release builds
    releaseImplementation(platform(libs.firebase.bom))
    releaseImplementation(libs.firebase.crashlytics.ndk)
    releaseImplementation(libs.firebase.analytics)

    // Vonage Video Android SDK, needed to customize Audio Device
    implementation(libs.vonage.android.sdk)

    constraints {
        // The Video SDK and Firebase still pull guava 31.1-android, which has known CVEs.
        implementation(libs.guava)
    }

    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.core.testing)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.mockk.android)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.hilt.android.testing)
    kspAndroidTest(libs.hilt.android.compiler)

    debugImplementation(libs.leakcanary.android)
    debugImplementation(libs.androidx.metrics.performance)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

fun String.toEnabledString(): String = if (toBoolean()) "enabled" else "disabled"

/**
 * Resolves an Okta secret from the environment (CI/CD) or local.properties (local dev).
 * Returns an empty string when unset so unauthenticated builds keep working.
 */
fun oktaSecret(name: String): String = System.getenv(name) ?: localProps.getProperty(name, "")

/**
 * Returns the prefixed flavor name used by the vonage-meeting-room module,
 * e.g. "chat" + true → "chatEnabled".
 */
fun String.toModuleFlavorString(dimension: String): String =
    if (toBoolean()) "${dimension}Enabled" else "${dimension}Disabled"

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    dependsOn("generateVonageConfig")
}

tasks.matching { it.name.startsWith("ksp") }.configureEach {
    dependsOn("generateVonageConfig")
}

// Fail only when release packaging or Play publishing runs, so debug builds, tests, lint and IDE
// sync still work. Play tasks upload from artifactDir without depending on bundleRelease.
fun failingTask(name: String, message: String?) = message?.let { msg ->
    tasks.register(name) {
        description = "Fails because release signing is missing or incomplete."
        doLast { throw GradleException(msg) }
    }
}
val checkReleaseSigning = failingTask("checkReleaseSigning", releaseSigningError)
val checkStoreSigning = failingTask("checkStoreSigning", storePublishError)
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val suffix = variant.name.replaceFirstChar(Char::uppercase)
        val packagingTasks = setOf("package$suffix", "package${suffix}Bundle", "sign${suffix}Bundle")
        val publishingTasks = setOf(
            "publish${suffix}Bundle", "publish${suffix}Apk",
            "upload${suffix}PrivateBundle", "upload${suffix}PrivateApk",
        )
        checkReleaseSigning?.let { check -> tasks.named { it in packagingTasks }.configureEach { dependsOn(check) } }
        checkStoreSigning?.let { check -> tasks.named { it in publishingTasks }.configureEach { dependsOn(check) } }
    }
}

kotlin {
    compilerOptions {
        optIn.add("com.vonage.android.meetingroom.api.ExperimentalMeetingRoomApi")
    }
}

jsonConfig {
    configFile.set("app-config.json")
}
