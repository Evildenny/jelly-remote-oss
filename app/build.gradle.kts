import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // AGP 9 compiles Kotlin itself ("built-in Kotlin"), so there is no kotlin-android plugin here.
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/** Each app's version in gradle.properties, e.g. "0.3.0", and the versionCode derived from it. */
fun versionOf(property: String): Pair<String, Int> {
    val version = providers.gradleProperty(property).get()
    val code = version.split(".").map(String::toInt).let { parts ->
        require(parts.size == 3 && parts.all { it in 0..99 }) { "$property must look like 1.2.3, got $version" }
        parts[0] * 10_000 + parts[1] * 100 + parts[2]
    }
    return version to code
}
val (jellyVersion, jellyVersionCode) = versionOf("jellyRemote.version")
val (embyVersion, embyVersionCode) = versionOf("embyRemote.version")

/** Whether this checkout has the Pro edition's sources (the private repository does). */
val hasPro = file("src/pro").isDirectory

// APKs come out as remote-<server>-<edition>-<buildType>.apk, e.g. remote-jellyfin-oss-debug.apk.
base.archivesName = "remote"

/**
 * Release signing, from a properties file kept outside the project (storeFile, storePassword,
 * keyAlias, keyPassword). Point JELLY_SIGNING_PROPERTIES at it. Without it, release builds are
 * unsigned and Play won't take them.
 */
val signingProperties: Properties? = System.getenv("JELLY_SIGNING_PROPERTIES")
    ?.let(::File)?.takeIf(File::isFile)
    ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }

android {
    // Lists the app's languages for Android 13+'s per-app language setting.
    androidResources {
        generateLocaleConfig = true
    }

    namespace = "dev.jellyremote"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 26
        // Kept at 36 for now: targeting 37 opts into Android 17's local-network permission,
        // which LAN discovery will need to request at runtime. Handle that before bumping.
        targetSdk = 36
    }

    // One codebase, two apps: the server API lives in src/jellyfin or src/emby, everything else in src/main.
    // And two editions: "oss", the open-source app, and "pro", the Google Play app with the paid
    // features. Pro's code lives in src/pro (plus src/jellyfinPro and src/embyPro), which only the
    // private repository has; without it only the open-source edition is built.
    flavorDimensions += listOf("server", "edition")
    productFlavors {
        create("jellyfin") {
            dimension = "server"
            // The open-source app's ID; the Google Play edition swaps in its store ID below.
            applicationId = "dev.jellyremote.oss"
            versionCode = jellyVersionCode
            versionName = jellyVersion
        }
        create("emby") {
            dimension = "server"
            applicationId = "dev.jellyremote.emby.oss"
            versionCode = embyVersionCode
            versionName = embyVersion
        }
        create("oss") {
            dimension = "edition"
        }
        if (hasPro) {
            create("pro") {
                dimension = "edition"
            }
        }
    }

    signingConfigs {
        if (signingProperties != null) {
            create("release") {
                storeFile = file(signingProperties.getProperty("storeFile"))
                storePassword = signingProperties.getProperty("storePassword")
                keyAlias = signingProperties.getProperty("keyAlias")
                keyPassword = signingProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Installs beside the store version instead of replacing it.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // Test builds can't buy Pro (Play doesn't know the .debug app): it comes unlocked.
            if (hasPro) buildConfigField("boolean", "UNLOCK_PRO", "true")
        }
        release {
            // R8 shrinks, optimizes and renames the code, and drops unused resources. The Jellyfin
            // SDK and navigation routes use kotlinx.serialization: its rules ship inside the libraries.
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasPro) buildConfigField("boolean", "UNLOCK_PRO", "false")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // The release build's shrinking, signed with the debug key and installed beside the store
        // version (over the debug build), for checking a minified build on a device.
        create("minified") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-minified"
            if (hasPro) buildConfigField("boolean", "UNLOCK_PRO", "true")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Robolectric unpacks native libraries into the temp dir; allow moving it off a noexec /tmp.
            System.getenv("TEST_TMPDIR")?.let { test.systemProperty("java.io.tmpdir", it) }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// The Google Play edition keeps the store IDs, permanent once published. Everything else installs
// under the open-source IDs above, so a self-built copy never replaces the Play app.
androidComponents {
    onVariants(selector().withFlavor("edition" to "pro")) { variant ->
        val server = variant.productFlavors.first { it.first == "server" }.second
        val base = if (server == "emby") "com.dabjr.embyremote" else "com.dabjr.jellyremote"
        variant.applicationId.set(if (variant.buildType == "release") base else "$base.debug")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.lifecycle.viewmodel.compose)

    "jellyfinImplementation"(libs.jellyfin.core)
    "jellyfinImplementation"(libs.kotlinx.serialization.json) // already in the SDK; Pro uses it to copy recording defaults
    "embyImplementation"(libs.kotlinx.serialization.json) // Emby's REST API, over the OkHttp below
    implementation(libs.coil.compose)
    implementation(libs.media3.session)
    implementation(libs.media3.common)
    // Watch on phone: the phone plays what the TV was playing.
    if (hasPro) "proImplementation"(libs.media3.exoplayer)
    if (hasPro) "proImplementation"(libs.media3.exoplayer.hls)
    if (hasPro) "proImplementation"(libs.media3.ui)
    if (hasPro) "proImplementation"(libs.billing.ktx) // Google Play Billing: the Pro unlock
    if (hasPro) "proImplementation"(libs.play.review.ktx) // Google Play's in-app review sheet
    implementation(libs.okhttp) // Emby's API (and WebSockets); the Jellyfin SDK brings the same version
    implementation(libs.coil.network.okhttp) // posters over the same OkHttp the SDK uses
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core) // type-safe navigation routes

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
    // Robolectric UI tests: run the real app on the JVM.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
    debugImplementation(libs.compose.ui.test.manifest)
}
