import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Imzo kaliti kodda saqlanmaydi: loyiha ildizida keystore.properties (git'ga kiritilmaydi; namuna: keystore.properties.example)
// bo'lsa, release shu kalit bilan imzolanadi. Fayl bo'lmasa, avvalgidek imzosiz qoladi (Android Studio'dan o'zingiz imzolaysiz).
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "uz.ekranoquvchi.mvp"
    compileSdk = 35

    defaultConfig {
        applicationId = "uz.ekranoquvchi.mvp"
        minSdk = 28
        targetSdk = 35
        versionCode = 40
        versionName = "0.9.25-mvp"
        // "Pul tanuvchi" qo'shimchasidagi ML Kit (matn aniqlash) mahalliy kutubxonalari har bir arxitektura uchun alohida
        // keladi. Telefonlar uchun ikkitasi yetarli (x86 faqat emulyatorlarda bor): shunda APK taxminan ikki baravar kichik.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        // "YouTubeni endi tinglaymiz" qo'shimchasidagi NewPipeExtractor Java 17 va yangi Java kutubxonalarini talab qiladi
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
    packaging {
        resources {
            // Qo'shimchalardagi kutubxonalar (Compose, OkHttp, PDFBox, NewPipeExtractor...) bir xil litsenziya fayllarini olib keladi
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST"
            )
        }
    }
    lint {
        // Interfeys tizim tiliga moslashadi (FR-23): o'zbekcha lotin (asosiy), kirill, rus va ingliz tillarida hamma matn
        // tarjima qilingan; boshqa tillarda asosiy til ko'rsatiladi. Kelajakda yangi matn bir tilga qo'shilib qolsa, lint
        // bu holatni release qurishda halokatli xato deb hisoblab, assembleRelease'ni to'xtatardi.
        disable += "MissingTranslation"
        // APK yig'ish lint topilmasi tufayli to'xtamasin (lint hisoboti baribir chiqariladi)
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    // Asosiy ekrandagi mustaqil tugmalar ochadigan qo'shimchalar (har biri o'z jarayonida ishlaydi)
    implementation(project(":youtube"))
    implementation(project(":barchasibittada"))
    implementation(project(":pultanuvchi")) // banknota tanish (kamera + matn aniqlash), asosiy ekranda ikkinchi tugma
    implementation(project(":kalitlar")) // API kalitlarining umumiy shifrlangan ombori
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
}

// Monografiya 11.2: yadro ilova tarmoqsiz ishlaydi. Onlayn imkoniyatlar (Microsoft ovozi, tarjima, AI) ixtiyoriy va
// sozlamalarda alohida yoqiladi, shuning uchun tarmoq ruxsati standartda ruxsat etilgan. Faqat oflayn yig'ma kerak
// bo'lsa, gradle.properties'ga ozbegim.online=false yozing va manifestdan INTERNET qatorini olib tashlang:
// aks holda quyidagi tekshiruv qurishni to'xtatadi. Qo'shimchalar (YouTube, Barchasi bittada) internetsiz ishlamaydi:
// oflayn yig'mada ularni settings.gradle.kts, shu fayldagi project(...) qatorlaridan va asosiy ekran tugmalaridan olib tashlang.
val onlineAllowed = (project.findProperty("ozbegim.online") as String?)?.lowercase() != "false"
val checkNetworkPolicy = tasks.register("checkNetworkPolicy") {
    val manifestFiles = listOf(
        layout.projectDirectory.file("src/main/AndroidManifest.xml").asFile,
        rootDir.resolve("youtube/src/main/AndroidManifest.xml"),
        rootDir.resolve("barchasibittada/src/main/AndroidManifest.xml"),
        rootDir.resolve("pultanuvchi/src/main/AndroidManifest.xml")
    )
    val root = rootDir
    val allowOnline = onlineAllowed
    doLast {
        if (!allowOnline) {
            for (manifestFile in manifestFiles) {
                if (manifestFile.exists()) {
                    check(!manifestFile.readText().contains("permission." + "INTERNET")) {
                        "ozbegim.online=false: " + manifestFile.relativeTo(root).path +
                            " faylida tarmoq ruxsati bo'lmasligi kerak (monografiya 11.2)"
                    }
                }
            }
        }
    }
}
// preBuild vazifasi qachon yaratilishidan qat'i nazar ulanadi (tasks.named ba'zan "topilmadi" xatosini beradi)
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkNetworkPolicy) }
