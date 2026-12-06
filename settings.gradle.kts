pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // "YouTubeni endi tinglaymiz" qo'shimchasidagi NewPipeExtractor kutubxonasi JitPack orqali olinadi.
        // Faqat "com.github.*" guruhlari uchun so'raladi: boshqa kutubxonalar oldingi ikki manbadan olinadi.
        maven {
            url = uri("https://jitpack.io")
            content {
                includeGroupByRegex("com\\.github\\..*")
            }
        }
    }
}
rootProject.name = "Ozbegim"
include(":app")
// Qo'shimchalar: asosiy ekrandagi mustaqil tugmalar orqali ochiladigan kutubxona modullari
include(":youtube")
include(":barchasibittada")
// "Pul tanuvchi": kamera orqali banknota qiymatini aniqlaydi (asosiy ekranda ikkinchi tugma)
include(":pultanuvchi")
// Kalitlar ombori: O'zbegim va "Barchasi bittada" ikkalasi ham shu shifrlangan ombordan foydalanadi
include(":kalitlar")
