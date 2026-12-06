package uz.ekranoquvchi.mvp.net

import uz.ekranoquvchi.kalitlar.KeyProviders

/**
 * Kalitga bog'liq imkoniyatlar: qaysi sun'iy intellekt xizmatining kaliti qo'shilsa, O'zbegim va "Barchasi bittada"ning
 * qaysi imkoniyati ochiladi. «API kalitlari» ekrani shu ro'yxatni foydalanuvchiga ko'rsatadi.
 *
 * Ro'yxat ikkala ilovaning kodiga asoslangan (O'zbegim: [AiClient]; Barchasi bittada: Ai.kt dagi `mediaProviders`,
 * `transcribe`, `createImage`, VEngine). Ilovalarda kalit talabi o'zgarsa, shu yerni ham yangilang.
 * Android'ga bog'liq emas: tekshirish uchun faqat "bu xizmatning kaliti bormi" funksiyasi beriladi.
 */
object KeyFeatures {
    const val APP_OZBEGIM = 0
    const val APP_BARCHASI = 1
    const val APP_PUL = 2

    private val ANY_AI: List<String> = listOf(
        KeyProviders.GEMINI, KeyProviders.ANTHROPIC, KeyProviders.OPENAI, KeyProviders.XAI,
    )

    /**
     * @param id imkoniyat identifikatori (sarlavhasi `KeysActivity` da)
     * @param needs shulardan kamida bittasining kaliti kerak; bo'sh bo'lsa kalit kerak emas
     * @param needsOnline O'zbegimning "Onlayn imkoniyatlarni yoqish" sozlamasi kerakmi
     */
    class Feature(val id: String, val app: Int, val needs: List<String>, val needsOnline: Boolean = false)

    /** Hamma O'zbegim imkoniyatlari "boshqa (OpenAI bilan mos)" xizmat bilan ham ishlaydi; Barchasi bittada uni ishlatmaydi. */
    val ALL: List<Feature> = listOf(
        Feature("ozb_translate", APP_OZBEGIM, ANY_AI + KeyProviders.CUSTOM, needsOnline = true),
        Feature("ozb_describe", APP_OZBEGIM, ANY_AI + KeyProviders.CUSTOM, needsOnline = true),
        Feature("qa", APP_BARCHASI, ANY_AI),
        Feature("image_read", APP_BARCHASI, ANY_AI),
        Feature("pdf_scan", APP_BARCHASI, listOf(KeyProviders.GEMINI, KeyProviders.ANTHROPIC)),
        Feature("audio_text", APP_BARCHASI, listOf(KeyProviders.GEMINI, KeyProviders.OPENAI, KeyProviders.XAI)),
        Feature("video", APP_BARCHASI, listOf(KeyProviders.GEMINI)),
        Feature("image_make", APP_BARCHASI, listOf(KeyProviders.GEMINI, KeyProviders.XAI)),
        Feature("voices_cloud", APP_BARCHASI, listOf(KeyProviders.GEMINI, KeyProviders.OPENAI, KeyProviders.XAI)),
        Feature("voices_free", APP_BARCHASI, emptyList()),
        // Pul tanuvchi: Gemini kaliti bo'lsa «Sun'iy intellekt bilan aniqlash» tugmasi va avtomatik yordam ishlaydi.
        // Kalitsiz ham ilova banknotani o'zi taniydi (kamera + qurilmadagi matn aniqlash). Onlayn sozlamasi kerak emas.
        Feature("pul_ai", APP_PUL, listOf(KeyProviders.GEMINI)),
    )

    /** Kalit tomondan ochiqmi (onlayn rejim hisobga olinmaydi). */
    fun keyReady(f: Feature, has: (String) -> Boolean): Boolean = f.needs.isEmpty() || f.needs.any(has)

    /** Imkoniyat to'liq ochiqmi: kalit bor va (kerak bo'lsa) onlayn rejim yoqilgan. */
    fun open(f: Feature, has: (String) -> Boolean, online: Boolean): Boolean =
        keyReady(f, has) && (!f.needsOnline || online)

    /** Imkoniyatni ochib turgan xizmatlarning nomlari (kaliti borlari). [name] — xizmat nomi (tilga qarab). */
    fun openedBy(f: Feature, has: (String) -> Boolean, name: (String) -> String = KeyProviders::name): List<String> =
        f.needs.filter(has).map(name)

    /** "Gemini yoki Claude yoki ChatGPT" ko'rinishida kerakli xizmatlar; [orWord] — "yoki" so'zi (tilga qarab). */
    fun neededNames(f: Feature, orWord: String, name: (String) -> String = KeyProviders::name): String =
        f.needs.joinToString(" $orWord ") { name(it) }

    /** Bosh ekran uchun qisqa xulosa: har bir xizmat va undagi kalitlar soni (kaliti borlari), masalan "Gemini 2, Claude 1". */
    fun summary(counts: Map<String, Int>, name: (String) -> String = KeyProviders::name): String {
        val sb = StringBuilder()
        for (p in KeyProviders.all) {
            val n = counts[p] ?: 0
            if (n <= 0) continue
            if (sb.isNotEmpty()) sb.append(", ")
            sb.append(name(p)).append(' ').append(n)
        }
        return sb.toString()
    }
}
