package uz.barchasibittada

/** Javob uzunligi turlari: savol berilganda foydalanuvchi tanlaydi. */
object Len {
    const val SHORT = "qisqa"
    const val LONG = "batafsil"

    fun label(len: String): String = if (len == LONG) "batafsil" else "qisqa"
}

/**
 * Matn uzunligi chegaralari (barchasi belgilarda).
 *
 * Qisqa javob eng ko'pi [SHORT_MAX], batafsil javob kamida [LONG_MIN] belgi bo'ladi. Telegram bir xabarga [CHAT_MAX] belgigacha
 * sig'diradi; shundan uzun matn ilovada ham suhbatga to'liq tashlanmaydi, TXT fayl sifatida beriladi.
 */
object Limits {
    /** Telegram xabar chegarasi: shundan uzun matn TXT fayl sifatida beriladi. */
    const val CHAT_MAX = 4096

    /** Qisqa javobning eng ko'p belgisi (manbalar ro'yxati bilan birga). */
    const val SHORT_MAX = 2000

    /** Batafsil javobning eng kam belgisi. */
    const val LONG_MIN = 4000

    /** Uzun matnning suhbatdagi dastlabki ko'rinishi (belgi). */
    const val PREVIEW = 800

    /** «Davomini ko'rsatish» bosilganda suhbatga qo'shiladigan bo'lak hajmi (belgi). */
    const val PAGE = 4000

    /** Suhbatda bir xabar ichida ko'rsatiladigan eng ko'p belgi: qolgani faqat faylda. */
    const val VIEW_MAX = 40000

    /** Fayl sifatida ham beriladigan eng kam uzunlik: bundan qisqa natija faqat suhbatda ko'rsatiladi. */
    const val FILE_FROM = 1500

    /**
     * Matnni [max] belgidan oshirmay, imkon bo'lsa gap oxirida (bo'lmasa so'z oxirida) kesadi.
     * Matn allaqachon sig'sa, o'zgarishsiz qaytariladi. Kesilgan matn oxirida qo'shimcha belgi qo'shilmaydi.
     */
    fun cut(text: String, max: Int): String {
        if (max <= 0) return ""
        if (text.length <= max) return text
        var end = max
        // Surrogat juftligining o'rtasidan kesilmasin
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) end -= 1
        val head = text.substring(0, end)
        val minKeep = end * 6 / 10
        var at = -1
        var i = head.length - 1
        while (i >= minKeep && i >= 0) {
            val c = head[i]
            if (c == '.' || c == '!' || c == '?' || c == '…' || c == '\n') {
                at = i + 1
                break
            }
            i -= 1
        }
        if (at < 0) {
            i = head.length - 1
            while (i >= minKeep && i >= 0) {
                if (head[i].isWhitespace()) {
                    at = i
                    break
                }
                i -= 1
            }
        }
        val r = if (at > 0) head.substring(0, at) else head
        return r.trimEnd()
    }

    /** Uzun matnning boshidan [n] belgi (gap yoki so'z oxirida kesiladi). */
    fun head(text: String, n: Int): String = cut(text, n)

    /** Matn suhbatga sig'madimi (TXT fayl sifatida beriladi). */
    fun tooLong(text: String): Boolean = text.length > CHAT_MAX

    /**
     * Berilgan uzunlik turiga javob mos keladimi: qisqada [SHORT_MAX] dan oshmasligi, batafsilda kamida [LONG_MIN] bo'lishi kerak.
     */
    fun fits(len: String, text: String): Boolean = if (len == Len.LONG) text.length >= LONG_MIN else text.length <= SHORT_MAX
}
