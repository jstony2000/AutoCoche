plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.jstony.autocoche"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jstony.autocoche"
        minSdk = 26
        // targetSdk 28 permite activar Wi-Fi y Bluetooth directamente en apps personales (APK)
        // y Android 15/16 permite instalar APK con targetSdk >= 24 sin necesidad de ADB.
        targetSdk = 28
        versionCode = 5
        versionName = "1.4.0"
    }

    signingConfigs {
        // Firma fija en todas las compilaciones (GitHub Actions y local) para poder
        // actualizar el APK encima sin desinstalar y conservando toda la configuración.
        val fixedKeystore = file("autocoche.keystore")
        getByName("debug") {
            if (fixedKeystore.exists()) {
                storeFile = fixedKeystore
                storePassword = "autocoche123"
                keyAlias = "autocoche"
                keyPassword = "autocoche123"
            }
        }
        create("release") {
            if (fixedKeystore.exists()) {
                storeFile = fixedKeystore
                storePassword = "autocoche123"
                keyAlias = "autocoche"
                keyPassword = "autocoche123"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        disable += "ExpiredTargetSdkVersion"
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
