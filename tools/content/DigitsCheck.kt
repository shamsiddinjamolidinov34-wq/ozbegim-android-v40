// Raqamlar tekshiruvi (v40): har qanday yozuvdagi raqam (arab-hind, to'liq kenglik, matematik qalin "𝟏𝟐𝟑" va boshqalar)
// matn qoidalarida istisno tashlamasligi va so'zga aylanishi kerak. Android regeksi (ICU) \d bilan har qanday yozuvning
// raqamini taniydi; ilgari bunday raqam Long.parseLong'da NumberFormatException berib, matn qoidalarini butunlay to'xtatardi.
// Ishga tushirish: bash tools/content/run.sh
import uz.ekranoquvchi.mvp.content.ContentPipeline
import uz.ekranoquvchi.mvp.content.PhoneFormat
import uz.ekranoquvchi.mvp.content.PipelineOptions
import uz.ekranoquvchi.mvp.content.SpeechNormalizer
import kotlin.system.exitProcess

private val cases = listOf(
    "𝟏𝟐𝟑",                       // 𝟏𝟐𝟑 (U+1D7CF..)
    "𝟏𝟎𝟎% chegirma",             // 𝟏𝟎𝟎%
    "soat 12:𝟑𝟎 da",                        // 12:𝟑𝟎
    "narx: ١٢٣ so'm",                               // arab-hind ١٢٣
    "٠١٢",                                          // ٠١٢ (nol bilan boshlangan)
    "tel: +998 94 𝟕𝟕𝟑 99 10",     // telefon ichida matematik raqamlar
    "sana: 𝟐𝟎.𝟏𝟐.𝟐𝟎𝟐𝟓",
    "１２３ (to'liq kenglik)",                         // １２３
    "𝯎𝯏",                                    // boshqa supplementary blok (tolerant: istisno bo'lmasin)
    "12345678901234567890",                                        // Long'ga sig'maydigan son
    "999999999999 va 1000000000000",
    "oddiy matn, raqamsiz",
)

fun main() {
    var bad = 0
    val opts = PipelineOptions(phoneGroups = true, uzbekText = true)
    for (c in cases) {
        val results = listOf<Pair<String, () -> String>>(
            "normalize" to { SpeechNormalizer.normalize(c, false, false) },
            "normalize(digits)" to { SpeechNormalizer.normalize(c, true, true) },
            "sweepDigits" to { SpeechNormalizer.sweepDigits(c) },
            "phone" to { PhoneFormat.apply(c) },
            "pipeline" to { ContentPipeline.process(c, opts).text },
        )
        for ((name, f) in results) {
            try {
                val out = f()
                // Quvur ishlagach matnda raqam qolmasligi kerak (faqat 12 xonadan uzun sonda raqamma-raqam so'z bo'ladi)
                val left = if (name == "pipeline" || name == "sweepDigits") SpeechNormalizer.countDigits(out) else 0
                if (left > 0 && !c.startsWith("\uD836")) {
                    bad++
                    println("XATO [$name] raqam qolgan: " + c + " -> " + out)
                }
            } catch (t: Throwable) {
                bad++
                println("ISTISNO [$name] " + t.javaClass.simpleName + ": " + c)
            }
        }
    }
    println(if (bad == 0) "TAMOM: ${cases.size} holat, istisno va qolgan raqam yo'q" else "MUAMMO: $bad ta")
    exitProcess(if (bad == 0) 0 else 1)
}
