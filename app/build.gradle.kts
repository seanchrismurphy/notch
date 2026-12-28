plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "app.notch"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.notch"
        minSdk = 34
        targetSdk = 36
        versionCode = 4
        versionName = "0.2.2"
    }
    // Updates only install over the old version if they are signed with the same key. The key is not in the repository.
    val key = rootProject.file("signing.keystore")
    if (key.exists()) signingConfigs.getByName("debug") {
        storeFile = key; storePassword = "notchkey"; keyAlias = "notch"; keyPassword = "notchkey"
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
