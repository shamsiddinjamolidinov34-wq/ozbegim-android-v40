package uz.ekranoquvchi.mvp.core

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import uz.ekranoquvchi.mvp.diag.swallowed
import uz.ekranoquvchi.mvp.tts.TtsDefaultEngine
import uz.ekranoquvchi.mvp.util.SystemUtil

/**
 * "TalkBack + O'zbegim ovozi" tartibi (tavsiya etiladigan, boshqaruv eng ishonchli tartib).
 *
 * Bu tartibda ishoralar, fokus va tugmalarni bosishni tizimning o'z ekran o'quvchisi (TalkBack) bajaradi: u Android bilan
 * bir xil qatlamda ishlaydi va hamma ilovada sinab ko'rilgan. O'zbegim esa tizimning "Afzal ko'rilgan mexanizm"i sifatida
 * ovoz beradi (OzbegimTtsService: o'zbekcha matn qoidalari, raqamlar so'zda, RHVoice). O'zbegim ekran o'quvchi xizmati
 * TalkBack yoqilganda o'zi kutish rejimiga o'tadi (ReaderService.enterStandby), vaqt, batareya va tovush signallari davom etadi;
 * TalkBack o'chirilsa, u o'zi qaytadi. Ikkita ekran o'quvchi bir vaqtda ishoralarni ushlamaydi.
 *
 * Bu obyekt shu tartibga o'tishning TalkBack tomonini bitta tugmaga keltiradi:
 *  - WRITE_SECURE_SETTINGS berilgan bo'lsa (adb shell pm grant ...: dvigatelni tanlash tugmasi ham shuni ishlatadi),
 *    TalkBack sozlamalardagi yoqilgan xizmatlar qatoriga qo'shiladi, boshqa xizmatlarga tegilmaydi;
 *  - berilmagan bo'lsa, "Maxsus imkoniyatlar" sozlamalari ochiladi va foydalanuvchi TalkBack'ni o'zi yoqadi;
 *  - TalkBack o'rnatilmagan bo'lsa, o'rnatish kerakligi aytiladi (Google'ning "Android Accessibility Suite" ilovasi).
 * Qaytish (TalkBack'ni o'chirish) faqat O'zbegim ekran o'quvchi xizmati yoqiq bo'lsa bajariladi: aks holda telefon butunlay
 * jim qolib, ko'rmaydigan foydalanuvchi uni boshqara olmay qolardi.
 */
object TalkBackMode {
    enum class Outcome { ALREADY, DIRECT, OPENED_SETTINGS, NOT_INSTALLED, NEED_OWN_READER, FAILED }

    private const val GOOGLE_TALKBACK = "com.google.android.marvin.talkback"

    /** Telefonda o'rnatilgan TalkBack (yoki unga o'xshash ma'lum ekran o'quvchi) xizmati; Google'nikiga ustunlik beriladi. Yo'q bo'lsa null. */
    fun installed(ctx: Context): ComponentName? {
        try {
            val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return null
            val list: List<AccessibilityServiceInfo> = am.installedAccessibilityServiceList ?: return null
            var found: ComponentName? = null
            for (info in list) {
                val si = info.resolveInfo?.serviceInfo ?: continue
                if (si.packageName == ctx.packageName) continue
                if (!ReaderRules.isKnownReader(si.packageName, si.name)) continue
                val comp = ComponentName(si.packageName, si.name)
                if (si.packageName == GOOGLE_TALKBACK) return comp
                if (found == null) found = comp
            }
            return found
        } catch (ex: Throwable) {
            swallowed("TalkBackMode.installed", ex)
            return null
        }
    }

    /** Sozlamalardagi "yoqilgan xizmatlar" ro'yxati (komponent nomlari). O'qib bo'lmasa bo'sh ro'yxat. */
    private fun enabledList(ctx: Context): List<ComponentName> {
        val out = ArrayList<ComponentName>()
        try {
            val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            if (!raw.isNullOrBlank()) {
                for (part in raw.split(':')) {
                    val c = ComponentName.unflattenFromString(part.trim()) ?: continue
                    out.add(c)
                }
            }
        } catch (ex: Throwable) {
            swallowed("TalkBackMode.enabledList", ex)
        }
        return out
    }

    /** TalkBack hozir sozlamalarda yoqilganmi. Telefonda yo'q bo'lsa false. */
    fun isEnabled(ctx: Context): Boolean {
        val comp = installed(ctx) ?: return false
        return enabledList(ctx).any { it == comp }
    }

    /** TalkBack'ni yoqadi (yuqoridagi izohga qarang). Natija foydalanuvchiga aytiladi. */
    fun enable(ctx: Context): Outcome {
        val comp = installed(ctx) ?: return Outcome.NOT_INSTALLED
        if (enabledList(ctx).any { it == comp }) return Outcome.ALREADY
        if (TtsDefaultEngine.canWriteDirectly(ctx) && writeEnabled(ctx, comp, true)) return Outcome.DIRECT
        return if (openAccessibilitySettings(ctx)) Outcome.OPENED_SETTINGS else Outcome.FAILED
    }

    /**
     * TalkBack'ni o'chiradi (O'zbegimning o'z ekran o'quvchisiga qaytish). Faqat O'zbegim ekran o'quvchi xizmati yoqiq bo'lsa:
     * aks holda NEED_OWN_READER, hech narsa o'zgarmaydi.
     */
    fun disable(ctx: Context): Outcome {
        val comp = installed(ctx) ?: return Outcome.NOT_INSTALLED
        if (!SystemUtil.isServiceEnabled(ctx)) return Outcome.NEED_OWN_READER
        if (enabledList(ctx).none { it == comp }) return Outcome.ALREADY
        if (TtsDefaultEngine.canWriteDirectly(ctx) && writeEnabled(ctx, comp, false)) return Outcome.DIRECT
        return if (openAccessibilitySettings(ctx)) Outcome.OPENED_SETTINGS else Outcome.FAILED
    }

    /**
     * Yoqilgan xizmatlar qatorida faqat shu komponentni qo'shadi yoki olib tashlaydi; qolgan xizmatlar o'zgarishsiz qoladi.
     * Natija sozlamadan qayta o'qib tekshiriladi.
     */
    private fun writeEnabled(ctx: Context, comp: ComponentName, on: Boolean): Boolean {
        return try {
            val cr = ctx.contentResolver
            val raw = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val parts = raw.split(':').map { it.trim() }.filter { it.isNotEmpty() }
            val kept = parts.filter { ComponentName.unflattenFromString(it) != comp }
            val next = if (on) kept + comp.flattenToString() else kept
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next.joinToString(":"))
            if (on) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            val now = enabledList(ctx).any { it == comp }
            now == on
        } catch (ex: Throwable) {
            swallowed("TalkBackMode.writeEnabled", ex)
            false
        }
    }

    private fun openAccessibilitySettings(ctx: Context): Boolean = try {
        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (ex: Throwable) {
        swallowed("TalkBackMode.openAccessibilitySettings", ex)
        false
    }
}
