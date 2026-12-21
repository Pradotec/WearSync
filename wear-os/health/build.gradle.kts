plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.pradotec.wearsync.health"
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
    api(libs.health.services)
    implementation(libs.health.connect)
    implementation(libs.coroutines.android)
    implementation(libs.concurrent.futures)
    // Health Services returns its futures but only declares them at run time.
    compileOnly(libs.guava)
    testImplementation(libs.junit)
}
