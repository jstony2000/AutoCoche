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
        // versionCode y versionName siempre crecientes en GitHub Actions
        val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        val baseVersionName = "1.16"
        versionCode = if (ciRunNumber != null) 100 + ciRunNumber else 16
        versionName = if (ciRunNumber != null) "$baseVersionName.$ciRunNumber" else "$baseVersionName.0"
    }

    signingConfigs {
        // Firma fija obligatoria en todas las compilaciones (GitHub Actions y local)
        // para actualizar el APK encima sin desinstalar y conservando toda la configuración.
        val fixedKeystore = file("autocoche.keystore")
        require(fixedKeystore.exists()) {
            "Falta app/autocoche.keystore: es obligatorio para firmar todas las actualizaciones con la misma clave."
        }
        val ksPassword = System.getenv("KEYSTORE_PASSWORD") ?: "autocoche123"
        val ksAlias = System.getenv("KEY_ALIAS") ?: "autocoche"
        val ksKeyPassword = System.getenv("KEY_PASSWORD") ?: "autocoche123"
        getByName("debug") {
            storeFile = fixedKeystore
            storePassword = ksPassword
            keyAlias = ksAlias
            keyPassword = ksKeyPassword
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        create("release") {
            storeFile = fixedKeystore
            storePassword = ksPassword
            keyAlias = ksAlias
            keyPassword = ksKeyPassword
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
}
