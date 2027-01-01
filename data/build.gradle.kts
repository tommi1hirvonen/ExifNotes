import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

android {
    namespace = "com.tommihirvonen.exifnotes.database"
    compileSdk = 37

    defaultConfig {
        minSdk = 21
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.android.material)
    implementation(libs.play.services.maps)
    implementation(libs.jetbrains.kotlinx.serialization.json)
    implementation(libs.hilt)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    implementation(project(":core"))
    coreLibraryDesugaring(libs.android.tools.desugar)
}

val demoDatabaseOutput = layout.buildDirectory.file("demo/exifnotes-demo.db")
val orphanFrameDemoDatabaseOutput = layout.buildDirectory.file("demo/exifnotes-demo-orphan-frame.db")
val includeOrphanFrame = providers.gradleProperty("exifnotes.demo.includeOrphanFrame")
    .map(String::toBoolean)
    .orElse(false)

tasks.register("generateDemoDatabase") {
    group = "verification"
    description = "Generates the demo SQLite database at data/build/demo/exifnotes-demo.db via Robolectric."
    dependsOn("testDebugUnitTest")
    doLast {
        val generatedFiles = if (includeOrphanFrame.get()) {
            listOf(demoDatabaseOutput, orphanFrameDemoDatabaseOutput)
        } else {
            listOf(demoDatabaseOutput)
        }
        for (generatedFile in generatedFiles) {
            val outFile = generatedFile.get().asFile
            check(outFile.exists() && outFile.length() > 0L) {
                "Expected generated demo database at ${outFile.absolutePath}"
            }
            println("Generated demo database: ${outFile.absolutePath} (${outFile.length()} bytes)")
        }
    }
}

gradle.taskGraph.whenReady {
    if (hasTask("${project.path}:generateDemoDatabase")) {
        tasks.named<Test>("testDebugUnitTest").configure {
            filter {
                includeTestsMatching("com.tommihirvonen.exifnotes.database.demo.DemoDatabaseGeneratorTest")
            }
            systemProperty("exifnotes.demo.output", demoDatabaseOutput.get().asFile.absolutePath)
            if (includeOrphanFrame.get()) {
                systemProperty(
                    "exifnotes.demo.orphanFrameOutput",
                    orphanFrameDemoDatabaseOutput.get().asFile.absolutePath
                )
            }
            outputs.upToDateWhen { false }
        }
    }
}
