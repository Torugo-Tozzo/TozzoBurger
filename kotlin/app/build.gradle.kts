import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

// The release key, never in Git: kotlin/keystore.properties (see docs/publicacao-play-store.md) or, in a CI, the
// same names in the environment. Without one the release build still works, unsigned.
val signing =
    Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use(::load)
    }

fun signingValue(name: String): String? = signing.getProperty(name) ?: System.getenv(name)

val releaseKeystore = signingValue("TOZZO_KEYSTORE_FILE")

android {
    namespace = "uk.tozzo.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.torugotozzo.TozzoUk"
        minSdk = 26
        targetSdk = 36
        // Goes up with every upload to the Play Store; starts above the old React Native app's.
        versionCode = 100
        versionName = "3.0.0"
        buildConfigField("String", "API_BASE_URL", "\"https://dev-api.tozzo.uk\"")
        buildConfigField("String", "WEB_BASE_URL", "\"https://dev.tozzo.uk\"")
        // R2_PUBLIC_URL of the dev API: the public base of the product images (Media.URL joins it with the key).
        buildConfigField("String", "MEDIA_BASE_URL", "\"https://media-dev.tozzo.uk\"")
        // The web client ID, the audience the API checks in the ID token. Public by nature (the website ships it).
        buildConfigField(
            "String",
            "GOOGLE_WEB_CLIENT_ID",
            "\"344765290986-k2pdrbu5g90hi2b2bpr84olbe3q8nrak.apps.googleusercontent.com\"",
        )
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore)
                storePassword = signingValue("TOZZO_KEYSTORE_PASSWORD")
                keyAlias = signingValue("TOZZO_KEY_ALIAS")
                keyPassword = signingValue("TOZZO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // OkHttp picks its Android platform on the unit-test classpath and calls android.util.Log.
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(17)
}

detekt {
    config.setFrom(rootProject.file("config/detekt.yml"))
    buildUponDefaultConfig = true
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.tink.android)
    implementation(libs.powersync.core)
    implementation(libs.vico.compose.m3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    ksp(libs.hilt.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testRuntimeOnly(libs.junit.vintage.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}
