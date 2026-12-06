package uz.ekranoquvchi.mvp

import android.app.Application
import uz.barchasibittada.BarchasiBoot
import uz.pultanuvchi.PulBoot
import uz.tinglaymiz.app.YoutubeBoot

/**
 * Ilova sinfi. Android uni ilovaning HAR BIR jarayonida ishga tushiradi: O'zbegimning o'zida (ekran o'quvchi xizmati va
 * asosiy ekran) hech narsa qilmaydi, u hamma narsani o'zi ishga tushiradi (ReaderService, CrashGuard).
 *
 * Qo'shimchalar (YouTube, Barchasi bittada, Pul tanuvchi) esa o'z alohida jarayonlarida ishlaydi (":youtube", ":barchasi",
 * ":pul"), shuning uchun ularning qulashi yoki xotira yetishmasligi ekran o'quvchi xizmatiga tegmaydi va O'zbegimning
 * qulash hisobiga (xavfsiz rejimga o'tish) kirmaydi. Har bir qo'shimcha o'z jarayoni ochilganda boshlang'ich sozlashni
 * shu yerda oladi.
 *
 * Pul tanuvchi (":pul") ham sozlashni talab qiladi: ML Kit kutubxonasi o'zini ContentProvider orqali faqat ASOSIY
 * jarayonda ishga tushiradi, shuning uchun ":pul" da uni PulBoot ishga tushirmasa, matn aniqlash "MlKitContext has not
 * been initialized" xatosi bilan qulaydi. v38 dagi xato shu edi: Pul tanuvchi ochilgan zahoti foydalanuvchi ilovadan
 * chiqib ketardi.
 */
class OzbegimApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val process = try {
            Application.getProcessName()
        } catch (e: Throwable) {
            null
        }
        try {
            when (process) {
                packageName + ":youtube" -> YoutubeBoot.init(this)
                packageName + ":barchasi" -> BarchasiBoot.init(this)
                packageName + ":pul" -> PulBoot.init(this)
                else -> Unit
            }
        } catch (e: Throwable) {
            // Qo'shimcha ishga tushmasa ham ilovaning o'zi ishlashda davom etadi; xato qo'shimchaning o'z ekranida ko'rinadi
        }
    }
}
