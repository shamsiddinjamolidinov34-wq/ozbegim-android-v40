// Kalitlar ombori: O'zbegim va "Barchasi bittada" qo'shimchasi umumiy foydalanadigan API kalitlari xotirasi.
// Hech qanday tashqi kutubxonasiz; kalitlar Android Keystore (AES-GCM) bilan shifrlanib, ilovaning zaxiraga tushmaydigan
// papkasida saqlanadi. Ikki jarayon (asosiy va ":barchasi") bir faylni xavfsiz ishlatishi uchun fayl qulfi qo'llanadi.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "uz.ekranoquvchi.kalitlar"
    compileSdk = 35

    defaultConfig {
        // java.util.Base64 (API 26) ishlatiladi
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}
