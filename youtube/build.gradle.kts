// "YouTubeni endi tinglaymiz" qo'shimchasi: O'zbegim ichidagi kutubxona moduli (Java).
// Alohida ilova emas: asosiy ekrandagi tugma uni ochadi, o'zi esa ":youtube" jarayonida ishlaydi.
plugins {
    id("com.android.library")
}

// YouTube bilan ishlaydigan kutubxona (NewPipeExtractor) versiyasi: ildiz gradle.properties dagi newpipeVersion.
// YouTube o'zgarib, video ochilmay qolsa, shu qiymatni yangilang:
// https://github.com/TeamNewPipe/NewPipeExtractor/releases
val npVersion = (project.findProperty("newpipeVersion") ?: "v0.27.1").toString()
val media3 = "1.5.1"

android {
    namespace = "uz.tinglaymiz.app"
    compileSdk = 35

    defaultConfig {
        minSdk = 21
        buildConfigField("String", "NP_VERSION", "\"$npVersion\"")
        buildConfigField("String", "ADDON_VERSION", "\"1.1.0-ozbegim\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // NewPipeExtractor Java 17 talab qiladi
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
    implementation("androidx.core:core:1.13.1")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-session:$media3")

    implementation("com.github.TeamNewPipe:NewPipeExtractor:$npVersion")
}
