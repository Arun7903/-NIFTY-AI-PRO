plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.niftyaipro.admin"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.niftyaipro.admin"
        minSdk = 24
        targetSdk = 35
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "1"}"
        buildConfigField("String", "FIREBASE_WEB_API_KEY", "\"AIzaSyD_5YPUpjAuilLdlYmBlU0ymjkOibFBdfs\"")
        buildConfigField("String", "BACKEND_URL", "\"https://nifty-ai-pro-axk8.onrender.com\"")
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}
