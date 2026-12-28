import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
}

val signing = Properties().apply {
    val file = rootProject.file("signing.properties")
    if (file.exists()) file.inputStream().use(::load)
}
val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")

android {
    namespace = "io.github.gaboter.simplezapret"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.gaboter.simplezapret"
        minSdk = 26
        targetSdk = 36
        versionName = (findProperty("appVersion") as String?) ?: "1.0.0"
        val (major, minor, patch) = versionName!!.split(".").map(String::toInt)
        versionCode = major * 10_000 + minor * 100 + patch
        ndk { abiFilters += abis }
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // ByeDPI запускается как отдельная программа, поэтому библиотеки должны лежать на диске
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxParallelForks = 2; it.maxHeapSize = "2g" } } }
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("engine/jni"))
}

kotlin { jvmToolchain(17) }

// ---------------------------------------------------------------- движки на C
val engineDir = rootProject.layout.projectDirectory.dir("engine")
val engineOut = layout.buildDirectory.dir("engine")

val compileEngine by tasks.registering(Exec::class) {
    inputs.dir(engineDir)
    outputs.dir(engineOut.map { it.dir("libs") })
    val windows = System.getProperty("os.name").startsWith("Windows")
    val ndk = android.sdkDirectory.resolve("ndk/${android.ndkVersion}")
    workingDir = engineDir.asFile
    commandLine(
        ndk.resolve(if (windows) "ndk-build.cmd" else "ndk-build").path,
        "NDK_PROJECT_PATH=.", "APP_BUILD_SCRIPT=Android.mk", "NDK_APPLICATION_MK=hev/Application.mk",
        "APP_ABI=${abis.joinToString(" ")}", "APP_PLATFORM=android-26",
        "APP_MODULES=ciadpi hev-socks5-tunnel",
        "NDK_OUT=${engineOut.get().dir("obj").asFile.invariantSeparatorsPath}",
        "NDK_LIBS_OUT=${engineOut.get().dir("libs").asFile.invariantSeparatorsPath}",
        "-j${Runtime.getRuntime().availableProcessors()}",
    )
}
// Android распаковывает из APK только файлы вида lib*.so
val packEngine by tasks.registering(Sync::class) {
    dependsOn(compileEngine)
    from(engineOut.map { it.dir("libs") })
    into(engineOut.map { it.dir("jni") })
    rename("ciadpi", "libbyedpi.so")
}
tasks.named("preBuild") { dependsOn(packEngine) }

dependencies {
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.compose.foundation:foundation:1.10.5")
    implementation("androidx.compose.ui:ui:1.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.10.5")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.10.5")
}
