
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val githubRunNumber =
    System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.niftyaipro.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.niftyaipro.app"
        minSdk = 23
        targetSdk = 35

        // Automatic version code
        versionCode = 1000 + githubRunNumber
        versionName = "1.0.$githubRunNumber"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
