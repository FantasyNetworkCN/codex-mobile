plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "cn.fantasynetwork.codex"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "cn.fantasynetwork.codex"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("cn.fantasynetwork.codex.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
