plugins {
    id("com.android.application")
}

val storePath = providers.environmentVariable("BILIHDR10_KEYSTORE").orNull
val storePasswordValue = providers.environmentVariable("BILIHDR10_STORE_PASSWORD").orNull

android {
    namespace = "io.github.fallmoonxd.bilihdr10"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.fallmoonxd.bilihdr10"
        minSdk = 33
        targetSdk = 37
        versionCode = 101
        versionName = "1.0.1"
    }

    buildFeatures {
        buildConfig = false
    }

    if (!storePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank()) {
        signingConfigs {
            create("distribution") {
                storeFile = file(storePath)
                storePassword = storePasswordValue
                keyAlias = "bilihdr10"
                keyPassword = storePasswordValue
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("distribution")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

configurations.matching {
    it.name == "debugRuntimeClasspath" || it.name == "releaseRuntimeClasspath"
}.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
}
