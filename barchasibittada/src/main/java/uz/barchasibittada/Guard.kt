package uz.barchasibittada

/**
 * 18+ va diniy mavzudagi savollarni aniqlaydi. Filtr DOIM yoniq: foydalanuvchi uni o'chira olmaydi. Bunday savolga javob
 * berilmaydi, o'rniga O'zbekistondagi rasmiy manzillar ko'rsatiladi (qarang: [Official]).
 *
 * Qoidalar (o'zbek tilida qo'shimchalar ko'p bo'lgani uchun oddiy «matn ichida bor» tekshiruvi yaramaydi: u «o'qiding»,
 * «kundin» kabi oddiy so'zlarni ham «din» deb topib qo'yadi):
 *  - matn kichik harfga o'tkaziladi, apostroflar bir xil qilinadi, kirill yozuvi lotinga o'giriladi (kirillda yozib aylanib o'tib bo'lmaydi);
 *  - qisqa va ko'p ma'noli so'zlar (din, imom, halol...) faqat butun so'z yoki «so'z + o'zbekcha qo'shimchalar» ko'rinishida
 *    topiladi: «dinga», «dinimizdan» — ha; «kundin», «Islomov», «dinamika» — yo'q;
 *  - juda aniq uzun so'zlar (pornografiya, erotika...) so'z boshi bo'yicha topiladi;
 *  - «Islom Karimov», «Islom Xo'ja» kabi shaxs va joy nomlari diniy savol hisoblanmaydi.
 */
object Guard {
    const val NONE = ""
    const val ADULT = "18"
    const val RELIGION = "din"

    /** 18+: so'z boshi bo'yicha (aniq uzun o'zaklar). */
    private val ADULT_PREFIX = listOf(
        "pornograf", "porno", "erotik", "erotizm", "seksual", "seksolog", "yalang'och", "noznoj", "intim"
    )

    /** 18+: butun so'z yoki so'z + qo'shimchalar. */
    private val ADULT_WORD = listOf("seks", "sikish")

    /** Diniy: so'z boshi bo'yicha (rus va ingliz yozuvidagi uzun o'zaklar: ruscha qo'shimchalar boshqacha). */
    private val RELIGION_PREFIX = listOf("religi", "pravoslavi", "xristian", "musulman")

    /** Diniy: butun so'z yoki so'z + qo'shimchalar. */
    private val RELIGION_WORD = listOf(
        "islom", "islomiy", "islomshunos", "islomshunoslik",
        "islam", "islama", "islame", "islamu", "islamom", "islamskiy", "islamskoy", "islamskaya", "islamskie", "islamskogo",
        "musulmon",
        "din", "diniy",
        "qur'on", "quron", "quran", "qur'an", "qur'oniy", "koran", "korana", "korane",
        "hadis", "xadis", "fiqh", "fiqhiy", "shariat", "shar'iy",
        "namoz", "namaz", "namaza", "namaze", "ro'za", "zakot", "hajj", "haj", "umra",
        "alloh", "allox", "xudo", "payg'ambar", "paygambar", "rasulullo", "sahoba", "imom",
        "fatvo", "fatva", "halol", "harom", "haram", "xalol", "xarom", "sunniy", "shia", "mazhab",
        "nikoh", "nikox", "tavba", "ibodat", "sadaqa", "qibla", "janoza", "adhan", "azon",
        "qurbonlik", "ramazon", "mavlid"
    )

    /**
     * O'zbekcha qo'shimchalar (egalik, ko'plik, kelishik va boshqalar). So'z o'zagidan keyin faqat shular ketma-ket kelsa,
     * so'z o'sha o'zakka tegishli deb hisoblanadi.
     */
    private val SUFFIX = listOf(
        "lar", "ning", "ni", "ga", "ka", "qa", "da", "dan", "dagi", "gacha", "im", "ing", "i", "imiz", "ingiz", "si",
        "dek", "day", "cha", "chi", "mi", "dir", "ku", "ham", "lik", "siz", "li", "ng", "m", "miz", "ngiz", "ki", "aro",
        "ligi", "chilik"
    )

    /** «18+» yoki «+18» ko'rinishlari. */
    private val NUM_BEFORE = Regex("(^|[^0-9])18\\s*\\+")
    private val NUM_AFTER = Regex("\\+\\s*18([^0-9]|$)")

    private val TOKEN = Regex("[\\p{L}\\p{M}']+")

    /** «Islom» dan keyin kelsa, shaxs yoki joy nomi (diniy savol emas). */
    private val ISLOM_NAME_AFTER = listOf("karimov", "xo'ja", "xoja", "abdug'ani")

    /** «Din» dan oldin kelsa, ism qismi: Nosir ad-Din, Jalol ud-Din. */
    private val DIN_NAME_BEFORE = setOf("ad", "ud", "ed", "al")

    /**
     * Matn qaysi taqiqlangan mavzuga tegishli: [ADULT], [RELIGION] yoki [NONE]. 18+ birinchi tekshiriladi.
     * Faqat savol yoki so'rov matniga qo'llang; foydalanuvchi bergan matn ustidagi amallarga (o'qib berish, lotin-kirill
     * almashtirish, imlo tuzatish, tarjima) qo'llanmaydi.
     */
    fun check(text: String): String {
        if (text.isBlank()) return NONE
        val norm = normalize(text)
        if (NUM_BEFORE.containsMatchIn(norm) || NUM_AFTER.containsMatchIn(norm)) return ADULT
        val toks = tokens(norm)
        var religion = false
        for (i in toks.indices) {
            val t = toks[i]
            if (isAdult(t)) return ADULT
            if (!religion && isReligion(toks, i)) religion = true
        }
        return if (religion) RELIGION else NONE
    }

    private fun hasCyrillic(s: String): Boolean {
        for (ch in s) {
            if (ch in 'Ѐ'..'ӿ') return true
        }
        return false
    }

    /** Kichik harf, bir xil apostrof, lotin yozuvi. */
    fun normalize(s: String): String {
        var t = Uz.birXil(s.lowercase())
        if (hasCyrillic(t)) t = Uz.birXil(Uz.kirilToLotin(t).lowercase())
        return t
    }

    private fun tokens(norm: String): List<String> {
        val out = ArrayList<String>()
        for (m in TOKEN.findAll(norm)) {
            val w = m.value.trim('\'')
            if (w.isNotEmpty()) out.add(w)
        }
        return out
    }

    /** [rest] faqat qo'shimchalar ketma-ketligidan iboratmi (bo'sh qoldiq ham to'g'ri). */
    private fun isChain(rest: String): Boolean {
        val n = rest.length
        if (n == 0) return true
        if (n > 28) return false
        val ok = BooleanArray(n + 1)
        ok[n] = true
        var i = n - 1
        while (i >= 0) {
            for (s in SUFFIX) {
                if (i + s.length <= n && ok[i + s.length] && rest.startsWith(s, i)) {
                    ok[i] = true
                    break
                }
            }
            i -= 1
        }
        return ok[0]
    }

    private fun isWord(token: String, stem: String): Boolean {
        if (!token.startsWith(stem)) return false
        return isChain(token.substring(stem.length))
    }

    private fun isAdult(t: String): Boolean {
        for (p in ADULT_PREFIX) if (t.startsWith(p)) return true
        for (w in ADULT_WORD) if (isWord(t, w)) return true
        return false
    }

    private fun isReligion(toks: List<String>, i: Int): Boolean {
        val t = toks[i]
        for (p in RELIGION_PREFIX) if (t.startsWith(p)) return true
        for (w in RELIGION_WORD) {
            if (!isWord(t, w)) continue
            if (w == "din" && i > 0 && toks[i - 1] in DIN_NAME_BEFORE) return false
            if (w == "islom" && isIslomName(toks, i)) return false
            return true
        }
        return false
    }

    /** «Islom Karimov», «Karimov Islom», «Islom Xo'ja» kabi nomlar. */
    private fun isIslomName(toks: List<String>, i: Int): Boolean {
        if (toks[i] != "islom") return false
        if (i + 1 < toks.size) {
            val next = toks[i + 1]
            for (n in ISLOM_NAME_AFTER) if (next.startsWith(n)) return true
        }
        if (i > 0 && toks[i - 1].startsWith("karimov")) return true
        return false
    }
}
