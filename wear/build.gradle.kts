import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.sysadmindoc.nimbus.wear"
    compileSdk = 37
    // Compose 1.13 (BOM 2026.12.00) only compiles against Android 37.1 or newer.
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.sysadmindoc.nimbus.wear"
        minSdk = 30
        targetSdk = 35
        versionCode = 87
        versionName = "1.30.0"
    }

    // Same conditional-signing pattern as :app — absent keystore produces
    // an unsigned APK instead of failing the build.
    val releaseProps = Properties().apply {
        val propsFile = rootProject.file("local.properties")
        if (propsFile.exists()) {
            propsFile.inputStream().use { load(it) }
        }
    }
    val releaseKeystore = file(releaseProps.getProperty("RELEASE_STORE_FILE", "../zeuswatch.jks"))
    val hasReleaseKeystore = releaseKeystore.exists()

    if (hasReleaseKeystore) {
        signingConfigs {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseProps.getProperty("RELEASE_STORE_PASSWORD", "")
                keyAlias = releaseProps.getProperty("RELEASE_KEY_ALIAS", "")
                keyPassword = releaseProps.getProperty("RELEASE_KEY_PASSWORD", "")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // Exposes BuildConfig.VERSION_NAME so the wear weather repository
        // can stamp the correct version into its HTTP User-Agent without
        // hardcoding a string literal that drifts from the manifest.
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Required for Robolectric to load wear string resources so
        // WearWeatherRepository's localized wmoDescription resolves in JVM tests.
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Compose for Wear OS
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation("androidx.wear.compose:compose-material3:1.5.0")
    implementation("androidx.wear.compose:compose-foundation:1.5.0")
    implementation("androidx.wear.compose:compose-navigation:1.5.0")

    // Wear OS Tiles
    implementation("androidx.wear.tiles:tiles:1.6.1")
    implementation("androidx.wear.tiles:tiles-material:1.6.1")
    implementation("androidx.wear.protolayout:protolayout:1.4.1")
    implementation("androidx.wear.protolayout:protolayout-material:1.4.1")
    implementation("androidx.wear.protolayout:protolayout-material3:1.4.1")
    implementation("androidx.wear.protolayout:protolayout-expression:1.4.1")

    // Complications
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    compileOnly(libs.errorprone.annotations)

    // Networking (shared with phone app)
    implementation(libs.retrofit)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit.kotlinx.serialization)

    // Location
    implementation(libs.play.services.location)

    // Wearable DataLayer sync
    implementation(libs.play.services.wearable)

    // Lifecycle
    implementation(libs.lifecycle.runtime)
    implementation("androidx.concurrent:concurrent-futures:1.2.0")

    // Coroutines
    implementation(libs.coroutines.android)

    // Desugaring
    coreLibraryDesugaring(libs.desugar)

    // Unit Tests
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
}
