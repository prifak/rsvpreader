import java.util.Properties
import org.gradle.api.tasks.bundling.AbstractArchiveTask

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

val ksFile = keystoreProps.getProperty("storeFile") ?: System.getenv("KEYSTORE_FILE")
val ksPass = keystoreProps.getProperty("storePassword") ?: System.getenv("KEYSTORE_PASSWORD")
val ksAlias = keystoreProps.getProperty("keyAlias") ?: System.getenv("KEY_ALIAS")
val ksKeyPass = keystoreProps.getProperty("keyPassword") ?: System.getenv("KEY_PASSWORD")
val hasSigning = !ksFile.isNullOrBlank() &&
!ksPass.isNullOrBlank() &&
!ksAlias.isNullOrBlank() &&
!ksKeyPass.isNullOrBlank()

android {
    namespace = "dev.rsvp.reader"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "io.github.prifak.rsvpreader"
        minSdk = 21
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(ksFile!!)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo.include = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

dependencies {
    // Zero - only base libs
}
