import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

/**
 * Release signing is read from a properties file that never enters git. Its location comes from
 * `expenser.signing.file` in local.properties (or the EXPENSER_SIGNING_FILE environment variable).
 * The file holds storeFile (relative to the file itself), storePassword, keyAlias and keyPassword.
 * Without it, release builds are left unsigned.
 */
val releaseSigning: Properties? = run {
    val local = Properties().apply {
        rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use { load(it) }
    }
    val path = local.getProperty("expenser.signing.file") ?: System.getenv("EXPENSER_SIGNING_FILE")
    path?.let(::File)?.takeIf { it.exists() }?.let { f ->
        Properties().apply {
            f.reader().use { load(it) }
            setProperty("storeFile", f.parentFile.resolve(getProperty("storeFile")).absolutePath)
        }
    }
}

android {
    namespace = "app.expenser"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "app.expenser"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = libs.versions.app.versionCode.get().toInt()
        versionName = libs.versions.app.version.get()
        // Phones and tablets, and x86_64 for Chromebooks and the emulator.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // Compressed, the download is half the size. The phone unpacks only its own part of SQLCipher, and runs both as fast.
    packaging {
        jniLibs { useLegacyPackaging = true }
        dex { useLegacyPackaging = true }
        // The app shows its own copy of the licences; the rest is only read by developer tools.
        resources { excludes += listOf("META-INF/**/LICENSE.txt", "META-INF/**/verification.properties", "META-INF/*.version", "kotlin/**", "DebugProbesKt.bin") }
    }

    // The libraries bring translations for about 80 languages.
    androidResources { localeFilters += listOf("en", "fr") }

    // The licences of included software, for Settings > About.
    sourceSets.named("main") { assets.directories.add(rootProject.file("licenses").path) }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        releaseSigning?.let { p ->
            create("release") {
                storeFile = file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.splashscreen)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
}
