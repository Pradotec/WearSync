plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// One version for both apps, so a watch and an iPhone build can be matched.
val appVersion = rootDir.resolve("../VERSION").readText().trim()
val (major, minor, patch) = appVersion.split('.').map(String::toInt)

val keystore: String? = System.getenv("WEARSYNC_KEYSTORE")

val androidJar: Configuration by configurations.creating { isTransitive = false }
val androidForTests by tasks.registering(Copy::class) {
    from(androidJar)
    into(layout.buildDirectory.dir("robolectric"))
}

android {
    namespace = "com.pradotec.wearsync"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pradotec.wearsync"
        minSdk = 33
        targetSdk = 36
        versionCode = major * 10_000 + minor * 100 + patch
        versionName = appVersion
    }

    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("WEARSYNC_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("WEARSYNC_KEY_ALIAS")
            keyPassword = System.getenv("WEARSYNC_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without a private key the APK is signed with the public debug key: installable with ADB,
            // but not updatable from another machine's build.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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

    testOptions.unitTests {
        isIncludeAndroidResources = true
        // Gradle fetches and keeps the Android that Robolectric runs on, rather than each test run by itself.
        all { test ->
            test.dependsOn(androidForTests)
            test.systemProperty("robolectric.offline", "true")
            test.systemProperty("robolectric.dependency.dir", androidForTests.get().destinationDir.path)
            test.maxHeapSize = "2g"
        }
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
        // Versions are chosen to match compileSdk 36; Dependabot-style nagging is not a defect.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

// The screens are drawn in an activity that only the debug build has.
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { it.hostTests.values.forEach { tests -> tests.enable = false } }

kotlin.compilerOptions {
    jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    allWarningsAsErrors = true
}

dependencies {
    androidJar(libs.robolectric.android)
    implementation(project(":bluetooth"))
    implementation(project(":health"))
    implementation(libs.coroutines.android)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.input)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.wear.complications)
    implementation(libs.wear.watchfacepush)
    implementation(libs.wear.ongoing)
    implementation(libs.zxing.core)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
}
