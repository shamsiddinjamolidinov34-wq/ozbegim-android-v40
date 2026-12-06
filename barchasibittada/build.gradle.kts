// "Barchasi bittada" qo'shimchasi: O'zbegim ichidagi kutubxona moduli (Kotlin + Jetpack Compose).
// Alohida ilova emas: asosiy ekrandagi tugma uni ochadi, o'zi esa ":barchasi" jarayonida ishlaydi
// (PDF/MP3 bilan ishlashdagi xato yoki xotira yetishmasligi O'zbegim ekran o'quvchi xizmatiga ta'sir qilmasin).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "uz.barchasibittada"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":kalitlar")) // O'zbegim bilan umumiy shifrlangan kalitlar ombori
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("de.sciss:jump3r:1.0.5") // MP3 kodlash (sof Java, LAME porti): audiolashtirish
}
