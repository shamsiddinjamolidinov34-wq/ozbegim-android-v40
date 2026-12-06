package uz.ekranoquvchi.kalitlar

/**
 * AI xizmatlari ro'yxati va ularning umumiy ma'lumotlari. O'zbegim va "Barchasi bittada" bir xil identifikatorlarni
 * ishlatadi, shuning uchun bir ilovada qo'shilgan kalit ikkinchisida ham ko'rinadi.
 */
object KeyProviders {
    const val GEMINI = "gemini"
    const val ANTHROPIC = "anthropic"
    const val OPENAI = "openai"
    const val XAI = "xai"

    /** Boshqa (OpenAI bilan mos) xizmat: manzili va modeli O'zbegimning AI sozlamalarida. "Barchasi bittada" uni ishlatmaydi. */
    const val CUSTOM = "custom"

    /** Ko'rsatish tartibi. */
    val all: List<String> = listOf(GEMINI, ANTHROPIC, OPENAI, XAI, CUSTOM)

    fun name(p: String): String = when (p) {
        GEMINI -> "Gemini"
        ANTHROPIC -> "Claude"
        OPENAI -> "ChatGPT"
        XAI -> "Grok"
        CUSTOM -> "Boshqa xizmat"
        else -> p
    }

    /** Kalit olinadigan rasmiy sahifa. */
    fun site(p: String): String = when (p) {
        GEMINI -> "https://aistudio.google.com/apikey"
        ANTHROPIC -> "https://console.anthropic.com/settings/keys"
        OPENAI -> "https://platform.openai.com/api-keys"
        XAI -> "https://console.x.ai/team/default/api-keys"
        else -> ""
    }

    fun siteShort(p: String): String = when (p) {
        GEMINI -> "aistudio.google.com/apikey"
        ANTHROPIC -> "console.anthropic.com"
        OPENAI -> "platform.openai.com/api-keys"
        XAI -> "console.x.ai"
        else -> ""
    }

    /** Kalit odatdagi ko'rinishda boshlanadimi. Faqat maslahat uchun: mos kelmasa ham kalitni saqlash mumkin. */
    fun looksValid(p: String, key: String): Boolean = when (p) {
        GEMINI -> key.startsWith("AIza") || key.startsWith("AQ.")
        ANTHROPIC -> key.startsWith("sk-ant-")
        OPENAI -> key.startsWith("sk-")
        XAI -> key.startsWith("xai-")
        else -> true
    }
}
