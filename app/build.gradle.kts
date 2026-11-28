plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.ford.ucdsdiag"
    compileSdk = 34

    defaultConfig {
        applicationId = "org.ford.ucdsdiag"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("ucds_debug.keystore")
            storePassword = "ucds1234"
            keyAlias = "ucds"
            keyPassword = "ucds1234"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
