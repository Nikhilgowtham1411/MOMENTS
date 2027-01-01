plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.moments.team"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.moments.team"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "1")
    }
    val ownKey = System.getenv("MOMENTS_KEY_FILE")
    signingConfigs {
        if (ownKey != null) create("own") {
            storeFile = file(ownKey)
            storeType = "pkcs12"
            storePassword = System.getenv("MOMENTS_KEY_PASS")
            keyAlias = "moments"
            keyPassword = System.getenv("MOMENTS_KEY_PASS")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (ownKey != null) signingConfig = signingConfigs.getByName("own")
        }
    }
    lint { checkReleaseBuilds = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
