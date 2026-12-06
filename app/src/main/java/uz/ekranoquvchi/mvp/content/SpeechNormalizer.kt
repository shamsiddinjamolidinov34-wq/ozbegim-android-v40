package uz.ekranoquvchi.mvp.content

/**
 * Normalizator (FR-06, monografiya 9.5): raqam, sana, vaqt, pul, foiz, telefon, URL, pochta va hashtag'larni
 * o'zbekcha so'zga aylantiradi. Nutq dvigatelidan mustaqil (har qanday dvigatel bilan ishlaydi).
 * Aniq naqshlar (sana, vaqt, pul, foiz, o'nlik kasr va h.k.) avval o'z qoidasi bilan o'qiladi; qolgan har qanday raqam
 * (versiya, kod, probelsiz ro'yxat, 13+ xonali son) sweepDigits'da so'zga aylanadi: dvigatelga xom raqam ketmaydi.
 * Raqam dvigatelga xom holda ketmasligi kerak: dvigatellar uni o'zicha va ba'zan noto'g'ri o'qiydi (masalan, 105 ni).
 */
object SpeechNormalizer {
    private val MONTHS = arrayOf(
        "yanvar", "fevral", "mart", "aprel", "may", "iyun", "iyul", "avgust", "sentabr", "oktabr", "noyabr", "dekabr"
    )

    private val EMAIL = Regex("""[\p{L}\p{N}._%+\-]+@[\p{L}\p{N}\-]+(?:\.[\p{L}\p{N}\-]+)+""")
    private val URL = Regex("""(?:https?://|www\.)[^\s]+""", RegexOption.IGNORE_CASE)
    private val DATE_DMY = Regex("""(?<![0-9])([0-9]{1,2})[./]([0-9]{1,2})[./]([0-9]{4})(?![0-9])""")
    private val DATE_ISO = Regex("""(?<![0-9])([0-9]{4})-([0-9]{2})-([0-9]{2})(?![0-9])""")
    private val TIME = Regex("""(?<![0-9:])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9:])""")
    // O'lchov birliklari ("5 kg", "20 \u00B0C") va boshqa fan qisqartmalari endi ScienceAbbr'da: u bu bosqichdan oldin ishlaydi
    // va har bir fan Tafsilotlarda alohida yoqiladi/o'chiriladi.
    // $ = \u0024, euro = \u20AC, funt = \u00A3, rubl = \u20BD
    // Pul miqdori: "1.050.000 so'm" kabi nuqta/vergul bilan guruhlangan son ham to'liq olinadi, oxiridagi raqam ortda qolmaydi
    private val CUR_BEFORE = Regex("""([\u0024\u20AC\u00A3\u20BD])\s?([0-9]{1,3}(?:[.,][0-9]{3})+(?![0-9])|[0-9]+(?:[ \u00A0\u202F][0-9]{3})*(?:[.,][0-9]{1,2})?(?![0-9]))""")
    private val CUR_AFTER = Regex("""((?<![0-9.,])[0-9]{1,3}(?:[.,][0-9]{3})+|[0-9]+(?:[ \u00A0\u202F][0-9]{3})*(?:[.,][0-9]{1,2})?)\s?([\u0024\u20AC\u00A3\u20BD])""")
    private val PERCENT = Regex("""([0-9]+(?:[.,][0-9]+)?)\s?%""")
    private val PHONE = Regex("""\+[0-9][0-9\s\-()]{7,}[0-9]""")
    private val HASHTAG = Regex("""#([\p{L}\p{N}_]+)""")
    // Nuqta yoki vergul bilan guruhlangan son: "1.050.000", "1,050,000", "2.105" (har guruh aniq 3 raqam). Ilgari bunday son so'zga
    // aylanmay, dvigatelga raqam holida ketardi va u (masalan, 105 ni) noto'g'ri o'qirdi. Foiz va o'lchov oldidagi son (1,105 km) va
    // "0,105" kabi o'nlik kasrlarga tegilmaydi.
    private val THOUSANDS = Regex(
        """(?<![\p{L}\p{N}_.,+])[0-9]{1,3}(?:[.,][0-9]{3})+(?![\p{L}\p{N}_]|[.,][0-9]|\s(?:foiz|daraja|""" +
            ScienceAbbr.spokenUnitWords.joinToString("|") + """)(?![\p{L}\p{N}_]))"""
    )
    private val DECIMAL = Regex("""(?<![\p{L}\p{N}_.,])([0-9]{1,12})[.,]([0-9]{1,2})(?![\p{L}\p{N}_]|[.,][0-9])""")
    private val GROUPED = Regex("""(?<![\p{L}\p{N}_.,+])[0-9]{1,3}(?:[ \u00A0\u202F][0-9]{3})+(?![\p{L}\p{N}_]|[ \u00A0\u202F][0-9]|[.,][0-9])""")
    // Tartib son: "5-chi", "20-nchi", "105-inchi" -> "beshinchi", "yigirmanchi", "yuz beshinchi"
    private val ORDINAL = Regex("""(?<![\p{L}\p{N}_.,+])([0-9]{1,9})-?(?:inchi|nchi|chi)(?![\p{L}\p{N}_])""")
    // Harfga yopishib yozilgan son: "105ta", "105m", "105та", "3D". Son so'zga aylanadi, harflar alohida so'z bo'ladi.
    // Raqamdan keyin yana raqam kelsa (3a8f kabi kod) va inglizcha 1st, 2nd, 3rd, 4th tegilmaydi.
    private val GLUED = Regex("""(?<![\p{L}\p{N}_.,+])([0-9]{1,12})(?=(?!(?i:st|nd|rd|th)(?![\p{L}\p{N}_]))\p{L}+(?![\p{L}\p{N}_]))""")
    private val PLAIN = Regex("""(?<![\p{L}\p{N}_.,])[0-9]{1,12}(?![\p{L}\p{N}_]|[.,][0-9])""")

    private fun currencyWord(c: String): String = when (c) {
        "\u0024" -> "dollar"
        "\u20AC" -> "yevro"
        "\u00A3" -> "funt"
        else -> "rubl"
    }

    /**
     * Qatordagi har bir raqam alohida so'z ("105" - "bir nol besh"). Kod nuqtalari bo'yicha yuradi: ASCII bo'lmagan raqam
     * (arab-hind, to'liq kenglik, matematik qalin "𝟏𝟐𝟑") ham to'g'ri o'qiladi, raqam bo'lmagan belgi tushirib qoldiriladi.
     */
    private fun digitsToWords(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            val v = digitValue(cp)
            if (v < 0) continue
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(UzNumbers.words(v))
        }
        return sb.toString()
    }

    /** Kod nuqtasining o'nlik raqam qiymati (0..9) yoki -1: ASCII ham, boshqa yozuvlardagi raqamlar ham (supplementary ham). */
    private fun digitValue(cp: Int): Int {
        if (cp in 0x30..0x39) return cp - 0x30
        if (cp <= 0x7F || !Character.isDigit(cp)) return -1
        val v = Character.digit(cp, 10)
        return if (v in 0..9) v else -1
    }

    /** Matnda ASCII bo'lmagan yoki ASCII, har qanday yozuvdagi raqam bormi (kod nuqtalari bo'yicha, supplementary raqamlar ham). */
    private fun hasAnyDigit(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (digitValue(cp) >= 0) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun host(s: String): String =
        s.replace(".", " nuqta ").replace("-", " chiziqcha ").replace("_", " pastki chiziq ").replace(Regex("\\s+"), " ").trim()

    private fun urlToSpeech(raw: String): String {
        val core = raw.trimEnd('.', ',', ';', ':', '!', '?', ')', ']')
        val tail = raw.substring(core.length)
        var h = core.replaceFirst(Regex("^(?i)https?://"), "")
        h = h.removePrefix("www.").removePrefix("WWW.")
        val cut = h.indexOfAny(charArrayOf('/', '?', '#'))
        if (cut >= 0) h = h.substring(0, cut)
        return host(h) + tail
    }

    private fun phoneToSpeech(raw: String): String {
        val d = raw.filter { it.isDigit() }
        val groups = if (d.startsWith("998") && d.length == 12) {
            listOf(d.substring(0, 3), d.substring(3, 5), d.substring(5, 8), d.substring(8, 10), d.substring(10, 12))
        } else {
            d.chunked(3)
        }
        return groups.joinToString(", ") { digitsToWords(it) }
    }

    /** @param fluent ravon o'qish ("Urg'u berib o'qish" o'chiq): oy nomidan keyin vergul (to'xtash) qo'yilmaydi. */
    private fun dateToSpeech(d: Int, m: Int, y: Int, fluent: Boolean): String? {
        if (d !in 1..31 || m !in 1..12 || y !in 1000..2999) return null
        val gap = if (fluent) " " else ", "
        return UzNumbers.ordinal(d) + " " + MONTHS[m - 1] + gap + UzNumbers.words(y.toLong()) + " yil"
    }

    /**
     * Raqamlar qatorini Long'ga aylantiradi; istisno tashlamaydi. Qator bo'sh, juda uzun yoki raqam bo'lmagan belgili bo'lsa null.
     * Ilgari to'g'ridan-to'g'ri toLong() ishlatilardi: Android regeksidagi \d har qanday yozuvning raqamini (masalan, matematik
     * qalin "𝟏𝟐𝟑") tanir, toLong() esa ularda NumberFormatException tashlar, matn qoidalari butunlay to'xtab qolardi.
     */
    private fun toLongOrNull(digits: String): Long? = digits.toLongOrNull()

    /** Qator sonmi: sonning o'zbekcha so'zi; bo'lmasa raqamma-raqam o'qish (hech qachon istisno tashlamaydi). */
    private fun wordsOrDigits(digits: String): String {
        val n = toLongOrNull(digits)
        return if (n != null) UzNumbers.words(n) else digitsToWords(digits)
    }

    private fun numberToSpeech(digits: String, digitsMode: Boolean): String {
        // Tasdiqlash kodi kabi matnda 4-8 xonali son raqamma-raqam o'qiladi
        if (digitsMode && digits.length in 4..8) return digitsToWords(digits)
        // Nol bilan boshlangan son: "012" - "nol o'n ikki" (ilgari raqamma-raqam: "nol bir ikki")
        if (digits.length > 1 && digits.startsWith("0")) return zeroLedToSpeech(digits)
        return wordsOrDigits(digits)
    }

    /**
     * Nol bilan boshlangan son: bosh nollarning har biri alohida "nol" deyiladi, qolgani oddiy son kabi o'qiladi
     * ("012" - "nol o'n ikki", "007" - "nol nol yetti", "05" - "nol besh"). Qolgani 4 xonadan uzun bo'lsa (kod, hisob
     * raqami) yoki faqat nollardan iborat bo'lsa, raqamma-raqam o'qiladi.
     */
    private fun zeroLedToSpeech(digits: String): String {
        val zeros = digits.takeWhile { it == '0' }.length
        val rest = digits.substring(zeros)
        if (rest.isEmpty() || rest.length > 4) return digitsToWords(digits)
        val restValue = toLongOrNull(rest) ?: return digitsToWords(digits)
        val sb = StringBuilder()
        repeat(zeros) { sb.append(UzNumbers.words(0)).append(' ') }
        sb.append(UzNumbers.words(restValue))
        return sb.toString()
    }

    /**
     * Arab-hind, to'liq kenglikdagi, matematik qalin (𝟏𝟐𝟑, U+1D7CE...) va boshqa yozuvlarning raqamlari oddiy 0-9 ga
     * aylantiriladi. Kod nuqtalari bo'yicha yuradi: supplementary raqam ikki char (surrogate juft), ilgari char bo'yicha
     * yurilganda u tanilmay qolardi. Regekslar endi faqat [0-9] ni taniydi, shuning uchun bu qadam raqamni so'zga aylanadigan
     * qiladi, o'tkazib yuborilsa ham toLong() yiqilmaydi (toLongOrNull + zaxira yo'li).
     */
    private fun asciiDigits(s: String): String {
        var other = false
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (cp > 0x7F && digitValue(cp) >= 0) {
                other = true
                break
            }
            i += Character.charCount(cp)
        }
        if (!other) return s
        val sb = StringBuilder(s.length)
        i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            val v = if (cp > 0x7F) digitValue(cp) else -1
            if (v in 0..9) sb.append('0' + v) else sb.appendCodePoint(cp)
        }
        return sb.toString()
    }

    /**
     * @param digitsMode tasdiqlash kodi kabi matnlarda 4-8 xonali sonlarni raqamma-raqam o'qiydi.
     * @param fluent ravon o'qish: sana kabi hosil qilinadigan so'zlar orasida to'xtash (vergul) qo'yilmaydi.
     */
    fun normalize(text: String, digitsMode: Boolean = false, fluent: Boolean = false): String {
        if (!hasAnyDigit(text) && text.indexOf('@') < 0 && text.indexOf('#') < 0 &&
            !text.contains("http", ignoreCase = true) && !text.contains("www.", ignoreCase = true)
        ) return text

        var t = asciiDigits(text)
        t = EMAIL.replace(t) { m ->
            val parts = m.value.split('@', limit = 2)
            host(parts[0]) + " kuchukcha " + host(parts[1])
        }
        t = URL.replace(t) { m -> urlToSpeech(m.value) }
        t = DATE_DMY.replace(t) { m -> dateOrRaw(m, 1, 2, 3, fluent) }
        t = DATE_ISO.replace(t) { m -> dateOrRaw(m, 3, 2, 1, fluent) }
        t = TIME.replace(t) { m ->
            val h = m.groupValues[1].toIntOrNull()
            val min = m.groupValues[2].toIntOrNull()
            if (h == null || min == null) m.value else UzNumbers.time(h, min)
        }
        t = CUR_BEFORE.replace(t) { m -> m.groupValues[2] + " " + currencyWord(m.groupValues[1]) }
        t = CUR_AFTER.replace(t) { m -> m.groupValues[1] + " " + currencyWord(m.groupValues[2]) }
        t = PERCENT.replace(t) { m -> m.groupValues[1] + " foiz" }
        t = PHONE.replace(t) { m -> phoneToSpeech(m.value) }
        t = HASHTAG.replace(t) { m -> "xeshteg " + m.groupValues[1] }
        t = THOUSANDS.replace(t) { m ->
            val digits = m.value.filter { it in '0'..'9' }
            val intPart = m.value.takeWhile { it in '0'..'9' }
            // "0,105" ming bo'lagi emas, o'nlik kasr: tegmaymiz
            val n = if (intPart == "0" || digits.length > 12) null else toLongOrNull(digits)
            if (n == null) m.value else UzNumbers.words(n)
        }
        t = DECIMAL.replace(t) { m ->
            val frac = m.groupValues[2]
            val den = if (frac.length == 1) "o'ndan" else "yuzdan"
            val whole = toLongOrNull(m.groupValues[1])
            val fracValue = toLongOrNull(frac)
            if (whole == null || fracValue == null) m.value
            else UzNumbers.words(whole) + " butun " + den + " " + UzNumbers.words(fracValue)
        }
        t = GROUPED.replace(t) { m ->
            val digits = m.value.filter { it in '0'..'9' }
            // 12 xonadan uzun son (masalan, uzun hisob raqami) Long'ga sig'maydi: tegmaymiz, PLAIN uni guruh-guruh o'qiydi
            val n = if (digits.length > 12) null else toLongOrNull(digits)
            if (n == null) m.value else UzNumbers.words(n)
        }
        t = ORDINAL.replace(t) { m ->
            val n = toLongOrNull(m.groupValues[1])
            if (n == null) m.value else UzNumbers.ordinal(n)
        }
        t = GLUED.replace(t) { m -> numberToSpeech(m.groupValues[1], digitsMode) + " " }
        t = PLAIN.replace(t) { m -> numberToSpeech(m.value, digitsMode) }
        return t
    }

    /** Sana qismlari (kun, oy, yil guruh raqamlari bo'yicha) so'zga aylanadi; sana bo'lmasa yoki raqam o'qilmasa matn o'zgarishsiz. */
    private fun dateOrRaw(m: MatchResult, dayGroup: Int, monthGroup: Int, yearGroup: Int, fluent: Boolean): String {
        val d = m.groupValues[dayGroup].toIntOrNull()
        val mo = m.groupValues[monthGroup].toIntOrNull()
        val y = m.groupValues[yearGroup].toIntOrNull()
        if (d == null || mo == null || y == null) return m.value
        return dateToSpeech(d, mo, y, fluent) ?: m.value
    }

    /** PLAIN bilan bir xil naqsh, lekin xonalar soni cheklanmagan: 13 xonadan uzun raqam qatori ham dvigatelga xom ketmasin. */
    private val LONG_PLAIN = Regex("""(?<![\p{L}\p{N}_.,])[0-9]{13,}(?![\p{L}\p{N}_]|[.,][0-9])""")

    // Probelsiz nuqta yoki vergul bilan ulangan raqam qatori: "10,90,105", "1.2.3", "3.14159". PLAIN va DECIMAL bunday qatorga tegmaydi,
    // shuning uchun ilgari u dvigatelga xom holda ketardi va dvigatel uni o'zicha (xato) o'qirdi.
    private val CHAIN = Regex("""[0-9]+(?:[.,][0-9]+)+""")
    private val ANY_RUN = Regex("""[0-9]+""")

    /**
     * Oxirgi himoya: o'zbekcha matnda qolib ketgan har qanday raqam so'zga aylanadi (13 xonadan uzun qatorlar va harfga
     * yopishgan 3+ xonali kodlar raqamma-raqam). Sababi: ovoz dvigateli raqamni o'zicha o'qiydi va o'zbekchada xato qiladi
     * ("10" - "on", "90" - "toqson", "105" - "yuzda 5", "1500" - "mingda 500"). Endi versiya (1.2.3), probelsiz ro'yxat (10,90),
     * uzun o'nlik kasr (3.14159) va harfga yopishgan kod (A10, user10) ham so'zga aylanadi.
     */
    fun sweepDigits(text: String): String {
        val src = asciiDigits(text)
        if (!src.any { it in '0'..'9' }) return src
        var t = PLAIN.replace(src) { m -> numberToSpeech(m.value, false) }
        t = LONG_PLAIN.replace(t) { m -> digitsToWords(m.value) }
        if (t.any { it in '0'..'9' }) t = sweepLeftovers(t)
        return t
    }

    /** PLAIN tegmagan qoldiqlar: ulangan qatorlar (CHAIN), so'ngra harfga yopishgan yoki boshqa yakka raqam qatorlari. */
    private fun sweepLeftovers(text: String): String {
        val s = CHAIN.replace(text) { m -> spaced(text, m, chainToSpeech(m.value)) }
        if (s.none { it in '0'..'9' }) return s
        return ANY_RUN.replace(s) { m ->
            val run = m.value
            val words = if (run.length > 12 || (run.length >= 3 && isGlued(s, m))) digitsToWords(run) else numberToSpeech(run, false)
            spaced(s, m, words)
        }
    }

    /** Raqam qatori yonida (oldida yoki ketida) harf turibdimi: "A10", "H264", "user10". */
    private fun isGlued(src: String, m: MatchResult): Boolean {
        val first = m.range.first
        val last = m.range.last
        return (first > 0 && src[first - 1].isLetter()) || (last + 1 < src.length && src[last + 1].isLetter())
    }

    /** Raqam qatori harf yoki pastki chiziqqa yopishib turgan bo'lsa, so'zlar qo'shilib ketmasligi uchun chetiga probel qo'yadi. */
    private fun spaced(src: String, m: MatchResult, words: String): String {
        val first = m.range.first
        val last = m.range.last
        val before = if (first > 0) src[first - 1] else ' '
        val after = if (last + 1 < src.length) src[last + 1] else ' '
        val pre = if (before.isLetter() || before == '_') " " else ""
        val post = if (after.isLetter() || after == '_') " " else ""
        return pre + words + post
    }

    /**
     * "10,90,105" - ro'yxat ("o'n, to'qson, yuz besh"); "1.2.3" - versiya ("bir nuqta ikki nuqta uch");
     * "3.14159" - uzun o'nlik kasr, kasr qismi raqamma-raqam ("uch butun bir to'rt bir besh to'qqiz").
     */
    private fun chainToSpeech(chain: String): String {
        val parts = chain.split('.', ',')
        if (parts.size == 2 && parts[1].length >= 3 && parts[0].length <= 12) {
            return numberToSpeech(parts[0], false) + " butun " + digitsToWords(parts[1])
        }
        val gap = if (chain.none { it == '.' }) ", " else " nuqta "
        return parts.joinToString(gap) { if (it.length > 12) digitsToWords(it) else numberToSpeech(it, false) }
    }

    /**
     * Matnda nechta raqam (har qanday yozuvdagi, supplementary ham) borligi: xato jurnaliga yozish uchun (matnning o'zi yozilmaydi).
     * "digitsOut" nolga teng bo'lmasa, raqam so'zga aylanmay dvigatelga ketgan.
     */
    fun countDigits(text: String): Int {
        var n = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (digitValue(cp) >= 0) n++
            i += Character.charCount(cp)
        }
        return n
    }
}
