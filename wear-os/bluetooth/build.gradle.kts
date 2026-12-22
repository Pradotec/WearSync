plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.pradotec.wearsync.bluetooth"
    compileSdk = 36
    defaultConfig.minSdk = 33

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin.compilerOptions {
    jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    allWarningsAsErrors = true
}

dependencies {
    api(project(":protocol"))
    api(project(":ancs"))
    api(project(":media"))
    api(project(":messages"))
    api(libs.coroutines.core)
    testImplementation(libs.junit)
}
