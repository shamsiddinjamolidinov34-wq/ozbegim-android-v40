package uz.ekranoquvchi.mvp.tts

import android.content.Context
import uz.ekranoquvchi.mvp.content.LangSegmenter
import uz.ekranoquvchi.mvp.util.Prefs
import java.util.Locale

/**
 * Tilni avtomatik aniqlash (v35): har bir matn (yoki matn ichidagi so'z) o'z tilidagi ovoz paketida o'qiladi. Tilni aniqlash
 * content/LangSegmenter da (tarmoqsiz, Android'siz); bu yerda uning Android bilan bog'lanishi: til kaliti - Locale, tayanch til,
 * yoqilgan-yoqilmagani. Ikkala yo'l ham (ekran o'quvchi - SpeechManager, tizim dvigateli - OzbegimTtsService) shuni ishlatadi.
 *
 * Ishonchlilik qoidasi: til aniqlanmasa, aniqlangan til tayanch til bilan bir xil bo'lsa yoki shu tilda ovoz bo'lmasa, matn
 * oldingidek (eski yo'l bilan) o'qiladi: foydalanuvchi hech qachon jim qolmaydi va hech narsa yomonlashmaydi.
 */
internal object AutoLang {

    /** Til kalitiga ("uz", "ru", "en") mos Locale. So'rov tili shu til bo'lsa, so'rovning o'zi (mamlakat belgisi bilan) olinadi. */
    fun localeFor(lang: String, requested: Locale?): Locale {
        if (requested != null && Prefs.langKey(requested.language) == lang) return requested
        return if (lang == LangSegmenter.UZ) Locale("uz", "UZ") else Locale(lang)
    }

    /** Ekran o'quvchining tayanch tili: matn tili sozlamasiga, tizim tiliga va tanlangan ovozga qarab (Prefs.speechLocale). */
    fun baseLang(c: Context): String? = Prefs.langKey(Prefs.speechLocale(c).language)

    /**
     * Matnni tillar bo'yicha bo'ladi. null: bo'lish kerak emas (o'chirilgan, til aniqlanmadi yoki hammasi tayanch tilda):
     * matn eski yo'l bilan o'qiladi.
     *
     * @param base tayanch til (til aniqlanmagan yoki bahsli so'zlar shu tilga qo'shiladi)
     * @param usable shu tilda ovoz bormi
     */
    fun plan(c: Context, text: String, base: String?, usable: (String) -> Boolean): List<LangSegmenter.Seg>? {
        if (text.isBlank() || !Prefs.autoLang(c)) return null
        val segs = LangSegmenter.split(text, base, usable)
        if (segs.isEmpty()) return null
        if (segs.size == 1 && segs[0].lang == base) return null
        return segs
    }
}
