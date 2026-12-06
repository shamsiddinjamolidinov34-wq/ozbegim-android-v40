// "Pul tanuvchi" qo'shimchasi: kamera orqali banknota qiymatini aniqlaydi (so'm, manat, dollar, yevro).
// O'zbegim bilan bir APK'da, alohida jarayonda (":pul") ishlaydi; Gemini kalitlarini umumiy ombordan (:kalitlar) oladi.
// Faqat Java: manbalari eski mustaqil PulTanuvchi loyihasidan olingan, shu sababli paket nomi (uz.pultanuvchi) saqlangan.
plugins {
    id("com.android.library")
}

android {
    namespace = "uz.pultanuvchi"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        // Arxitektura filtri (arm64-v8a, armeabi-v7a) kutubxonada emas, :app da berilgan: faqat ilova moduli uni hisobga oladi.
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":kalitlar"))
    implementation("androidx.appcompat:appcompat:1.7.0")

    // CameraX 1.3.4 va ML Kit matn aniqlash (qurilmada, internetsiz) o'zgarishsiz mustaqil loyihadagi versiyalar.
    // Eski mustaqil loyihadagi kotlin-bom 1.8.22 bu yerda KERAK EMAS: O'zbegimdagi Kotlin 2.0.21 stdlib'ni o'zi tekislaydi.
    val cameraX = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
