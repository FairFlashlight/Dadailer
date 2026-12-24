
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)

    // Подключение Google Firebase
    id("com.google.gms.google-services")
}

android {
    namespace = "com.dadailer.messenger"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.dadailer.messenger"
        minSdk = 24
        targetSdk = 37
        versionCode = 14
        versionName = "1.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    // Основные библиотеки Android
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.animation:animation")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // Управление версиями библиотек Firebase
    implementation(platform("com.google.firebase:firebase-bom:34.7.0"))

    // Регистрация и авторизация пользователей
    implementation("com.google.firebase:firebase-auth")

    // Облачная база данных пользователей и сообщений
    implementation("com.google.firebase:firebase-firestore")

    // WebRTC: бесплатная библиотека прямой передачи аудио и видео.
    implementation("io.github.webrtc-sdk:android:125.6422.03")

    // Библиотеки для тестирования приложения
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
