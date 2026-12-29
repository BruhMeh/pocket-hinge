import java.time.Duration

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing reads keystore.properties at the repo root (gitignored). Without it the release
// build is left unsigned, so a clone can still build.
val keystoreProps = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

android {
    namespace = "com.brumeh.pockethinge"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.brumeh.pockethinge"
        // The Pocket DS ships Android 13.
        minSdk = 33
        targetSdk = 35
        versionCode = 19
        versionName = "0.9.10"
    }

    signingConfigs {
        if (keystoreProps != null) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Pocket Nuts' companion API: the debug build talks to Nuts' debug build, which trusts the
        // shared debug key; the release build to the released Nuts, which trusts the release key.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "NUTS_PACKAGE", "\"com.brumeh.pocketnuts.debug\"")
            manifestPlaceholders["nutsPackage"] = "com.brumeh.pocketnuts.debug"
        }
        release {
            buildConfigField("String", "NUTS_PACKAGE", "\"com.brumeh.pocketnuts\"")
            manifestPlaceholders["nutsPackage"] = "com.brumeh.pocketnuts"
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // The screen tests read the app's own texts, fonts and assets.
    testOptions.unitTests.isIncludeAndroidResources = true
}

// -Pscreens=all runs the screen tests in every language and font size; without it, one window each.
tasks.withType<Test>().configureEach {
    systemProperty("screens", providers.gradleProperty("screens").getOrElse(""))
    // A hung test fails the build instead of waiting forever; the full screen matrix takes about 6 minutes.
    timeout.set(Duration.ofMinutes(20))
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    // The screen tests: the real app on the PC, in Android 13 without a device.
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
}

base.archivesName = "PocketHinge-${android.defaultConfig.versionName}"
