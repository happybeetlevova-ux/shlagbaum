plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val paidEdition = providers.gradleProperty("paidEdition").orNull == "true"
if (paidEdition) {
    layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("paid/app"))
}

android {
    namespace = "ru.vladimir.shlagbaum"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = if (paidEdition) "ru.vladimir.shlagbaum.paid" else "ru.vladimir.shlagbaum"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.9"
        testInstrumentationRunner = "ru.vladimir.shlagbaum.ReleaseSmoke"
    }
    // Постоянный закрытый ключ подписи: благодаря ему новые версии ставятся поверх старых
    signingConfigs {
        create("release") {
            // Ключ и пароль приходят из секретов GitHub, в коде их нет
            storeFile = file(System.getenv("KEYSTORE_PATH") ?: "release.jks")
            storePassword = providers.environmentVariable("KEYSTORE_PASS").orNull
            keyAlias = "shlagbaum"
            keyPassword = providers.environmentVariable("KEYSTORE_PASS").orNull
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (providers.environmentVariable("KEYSTORE_PASS").isPresent) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
