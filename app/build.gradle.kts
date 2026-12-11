plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    // Kotlin serialization plugin for type safe routes and navigation arguments
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

android {
    namespace = "com.example.ava"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.iobsat.satellite"
        minSdk = 26
        targetSdk = 36
        versionCode = if (project.ext.has("versionCode"))
            project.ext.get("versionCode").toString().toInt() else 1
        versionName = if (project.ext.has("versionName"))
            project.ext.get("versionName").toString() else "0.1.0"
        base.archivesName = "ioBrokerSatellite-$versionName"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
            optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
        }
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        // Robolectric (screenshot tests of the device UI) needs the merged resources and manifest
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {

    implementation(project(":esphomeproto"))
    implementation(project(":microfeatures"))
    implementation(project(":display"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.litert)
    implementation(libs.protobuf.kotlin)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.media3.common.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.material3)
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.lifecycle.viewmodel)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.documentfile)
    implementation(libs.timber)
    implementation(libs.taskerpluginlibrary)
    ksp(libs.hilt.android.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    testImplementation(kotlin("test"))
    // JVM screenshots of the device UI (opt-in, SAT_SCREENSHOTS=1): Robolectric native graphics + Roborazzi
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
}

// The opt-in interop test (SatelliteInteropTest) reads these; make them task inputs so that
// setting SAT_INTEROP=1 reruns the tests instead of reporting them up to date.
tasks.withType<Test>().configureEach {
    inputs.property("satInterop", providers.environmentVariable("SAT_INTEROP").orElse(""))
    inputs.property("satDisplayDir", providers.environmentVariable("SAT_DISPLAY_DIR").orElse(""))
    inputs.property("satRefDir", providers.environmentVariable("SAT_REF_DIR").orElse(""))
    // SAT_SCREENSHOTS=1 renders the device UI to PNG files (SatelliteScreenshotTest) instead of skipping it
    val screenshots = providers.environmentVariable("SAT_SCREENSHOTS").orElse("")
    inputs.property("satScreenshots", screenshots)
    if (screenshots.get() == "1") systemProperty("roborazzi.test.record", "true")
    systemProperty("sat.screenshotDir", layout.buildDirectory.dir("satellite-screenshots").get().asFile.absolutePath)
}
