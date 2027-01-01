plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "app.freefall"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.freefall"
        minSdk = 29
        targetSdk = 35
        // The app looks for updates in the repository that built it, so forks update from themselves.
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: "xyztoast/freefall"}\"")
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }
    // Use the key the build workflow saves, so new builds can install over old ones.
    signingConfigs.getByName("debug") {
        val saved = java.io.File(System.getProperty("user.home"), ".android/debug.keystore")
        if (saved.exists()) storeFile = saved
    }
    // Optimized and non-debuggable: debuggable Compose apps are very laggy.
    buildTypes {
        getByName("debug") {
            isDebuggable = false
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Shizuku lets the app send real key presses. HiddenApiBypass is needed to reach Android's input service.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
}
