import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.util.Properties

val signingPropertiesFile = rootProject.file("../NekoMusic/Android/keystore.properties")
val signingProperties = Properties()
if (signingPropertiesFile.isFile) {
    val signingPropertiesText = signingPropertiesFile
        .readText(StandardCharsets.UTF_8)
        .removePrefix("\uFEFF")
    StringReader(signingPropertiesText).use { signingProperties.load(it) }
}

fun signingValue(environmentName: String, propertyName: String): String? =
    System.getenv(environmentName)?.trim()?.takeIf { it.isNotEmpty() }
        ?: signingProperties.getProperty(propertyName)?.trim()?.takeIf { it.isNotEmpty() }

val signingKeystorePath = System.getenv("ANDROID_KEYSTORE_FILE")
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: "../NekoMusic/Android/neko_key.jks"
val signingKeystoreFile = rootProject.file(signingKeystorePath)
val storePasswordValue = signingValue("ANDROID_KEYSTORE_PASSWORD", "storePassword")
val keyAliasValue = signingValue("ANDROID_KEY_ALIAS", "keyAlias")
val keyPasswordValue = signingValue("ANDROID_KEY_PASSWORD", "keyPassword")
val nekoSigningAvailable =
    signingKeystoreFile.isFile && storePasswordValue != null && keyAliasValue != null && keyPasswordValue != null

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
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("VERSION_NAME")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("neko") {
            if (nekoSigningAvailable) {
                storeFile = signingKeystoreFile
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        debug {
            if (nekoSigningAvailable) {
                signingConfig = signingConfigs.getByName("neko")
            }
        }
        release {
            optimization {
                enable = true
                packageScope = setOf("cn.fantasynetwork.codex.**")
            }
            if (nekoSigningAvailable) {
                signingConfig = signingConfigs.getByName("neko")
            }
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
