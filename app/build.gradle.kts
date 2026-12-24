import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ключ подписи не хранится в репозитории: локально — keystore.properties
// (в .gitignore), в CI — переменные окружения VIDIKON_*.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) FileInputStream(file).use { load(it) }
}

fun secret(env: String, key: String): String? =
    System.getenv(env) ?: keystoreProperties.getProperty(key)

android {
    namespace = "ru.vidikon.lk"
    compileSdk = 37

    defaultConfig {
        applicationId = "ru.vidikon.lk"
        minSdk = 24
        targetSdk = 35
        versionCode = 16
        versionName = "0.3.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            val storePath = secret("VIDIKON_KEYSTORE", "storeFile")
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = secret("VIDIKON_STORE_PASSWORD", "storePassword")
                keyAlias = secret("VIDIKON_KEY_ALIAS", "keyAlias")
                keyPassword = secret("VIDIKON_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Без ключа сборка остаётся неподписанной (например, локальная
            // проверка), с ключом — подписанный APK для установки.
            val config = signingConfigs.getByName("release")
            if (config.storeFile != null) {
                signingConfig = config
            }
        }
    }

    lint {
        lintConfig = file("lint.xml")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jsoup:jsoup:1.18.3")

    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
}
