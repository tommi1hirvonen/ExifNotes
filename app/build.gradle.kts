import org.apache.tools.ant.taskdefs.condition.Os
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.android.hilt)
    alias(libs.plugins.jetbrains.kotlin.compose)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.license)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

android {
    val signingPropertiesFile = rootProject.file("keystore.properties")
    val releaseKeystorePath = providers.environmentVariable("EXIF_NOTES_KEYSTORE_PATH")
        .orNull
        ?.takeIf { it.isNotBlank() }
    signingConfigs {
        create("config") {
            if (signingPropertiesFile.exists()) {
                val props = Properties()
                props.load(FileInputStream(signingPropertiesFile))
                if (Os.isFamily(Os.FAMILY_MAC)) {
                    storeFile = file(props["storeFileMac"] as String)
                }
                if (Os.isFamily(Os.FAMILY_WINDOWS)) {
                    storeFile = file(props["storeFileWin"] as String)
                }
                storePassword = props["storePassword"] as String
                keyAlias = props["keyAlias"] as String
                keyPassword = props["keyPassword"] as String
            }
        }
        if (releaseKeystorePath != null) {
            create("ciRelease") {
                storeFile = file(releaseKeystorePath)
                storePassword = providers.environmentVariable("EXIF_NOTES_KEYSTORE_PWD")
                    .orNull
                    ?.takeIf { it.isNotBlank() }
                keyAlias = providers.environmentVariable("EXIF_NOTES_SIGNING_KEY_ALIAS")
                    .orNull
                    ?.takeIf { it.isNotBlank() }
                keyPassword = providers.environmentVariable("EXIF_NOTES_SIGNING_KEY_PWD")
                    .orNull
                    ?.takeIf { it.isNotBlank() }
            }
        }
    }

    defaultConfig {
        applicationId = "com.tommihirvonen.exifnotes"
        compileSdk = 37
        minSdk = 21
        targetSdk = 37
        versionCode = 51
        versionName = "1.23.0"
        // Enabling this allows us to use resources when PNGs are generated during build-time
        vectorDrawables.useSupportLibrary = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        val propsFile = rootProject.file("googlemapsapi.properties")
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseKeystorePath == null) "config" else "ciRelease")
            val releaseMapsKey = providers.environmentVariable("EXIF_NOTES_GOOGLE_MAPS_API_KEY")
                .orNull
                ?.takeIf { it.isNotBlank() }
            if (releaseMapsKey != null) {
                resValue("string", "google_maps_key", releaseMapsKey)
            } else if (propsFile.exists()) {
                val props = Properties()
                props.load(FileInputStream(propsFile))
                resValue("string", "google_maps_key", props["googleMapsKey"] as String)
            } else {
                resValue("string", "google_maps_key", "")
            }
        }
        debug {
            if (signingPropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("config")
            }
            if (propsFile.exists()) {
                val props = Properties()
                props.load(FileInputStream(propsFile))
                resValue("string", "google_maps_key", props["googleMapsKey"] as String)
            } else {
                resValue("string", "google_maps_key", "")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        targetCompatibility = JavaVersion.VERSION_17
        sourceCompatibility = JavaVersion.VERSION_17
    }
    namespace = "com.tommihirvonen.exifnotes"
}

tasks.withType(Test::class).configureEach {
    // Required by Robolectric on modern JDKs (JDK 17+/Android Studio JBR) to access classloader internals.
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
    val propsFile = rootProject.file("googlemapsapi.properties")
    if (propsFile.exists()) {
        val props = Properties()
        props.load(FileInputStream(propsFile))
        environment("google_maps_key", props["googleMapsKey"] as String)
    }
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    @Suppress("AvoidDuplicateDependencies")
    implementation(composeBom)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.work)
    implementation(libs.androidx.documentfile)
    implementation(libs.jetbrains.kotlinx.serialization.json)
    implementation(libs.apache.commons.text)
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
    implementation(libs.android.libraries.places)
    implementation(libs.maps.compose)
    implementation(libs.ktor.http)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.hilt)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.ktor.client.mock)
    @Suppress("AvoidDuplicateDependencies")
    testImplementation(composeBom)
    @Suppress("AvoidDuplicateDependencies")
    testImplementation(libs.androidx.compose.test.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.work.testing)
    @Suppress("AvoidDuplicateDependencies")
    androidTestImplementation(libs.androidx.compose.test.junit)
    @Suppress("AvoidDuplicateDependencies")
    androidTestImplementation(composeBom)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.test.manifest)
    coreLibraryDesugaring(libs.android.tools.desugar)
    implementation(project(":data"))
    implementation(project(":core"))
}
