package uz.ekranoquvchi.mvp.net

import android.content.Context
import android.os.SystemClock
import uz.ekranoquvchi.kalitlar.KeyLimits
import uz.ekranoquvchi.kalitlar.KeyProviders
import uz.ekranoquvchi.kalitlar.KeyVault
import uz.ekranoquvchi.mvp.diag.swallowed
import uz.ekranoquvchi.mvp.util.Prefs
import uz.ekranoquvchi.mvp.util.Secrets

/**
 * Sun'iy intellekt kalitlariga O'zbegim tomonidan kirish. Kalitlar "Barchasi bittada" bilan umumiy omborda
 * ([KeyVault]) turadi: har bir xizmat uchun kamida beshta, eng ko'pi o'nta kalit.
 *
 * Kalit limitga yetgan yoki yaroqsiz bo'lsa, [AiClient] keyingisini sinaydi ([uz.ekranoquvchi.kalitlar.AiRotation]).
 * Qaysi kalit (va qaysi model) qachongacha ishlatilmasligi [limits] ro'yxatida turadi va telefon xotirasida SAQLANADI:
 * kunlik limit tugagan kalitga Tinch okeani yarim tunigacha (Gemini kvotasi yangilanadigan payt) behuda so'rov yuborilmaydi,
 * ilova yoki xizmat qayta ishga tushsa ham.
 *
 * Eski versiyalarda har bir xizmat uchun bitta kalit [Secrets] ichida edi: [ensureMigrated] ularni omborga ko'chiradi.
 * Ko'chirib bo'lmasa (qurilma Keystore'si ishlamasa), eski kalit ko'chirilguncha zaxira sifatida o'qiladi.
 */
object AiKeys {
    /** Kalit hozircha ishlayapti yoki hali sinalmagan. */
    const val OK = 0

    /** Kalit limitga yetgan (so'rovlar yoki hisob tugagan); limit tiklangach avtomatik qayta ishlatiladi. */
    const val LIMIT = 1

    /** Kalit yaqinda rad etilgan (noto'g'ri, bekor qilingan yoki ruxsati yo'q). */
    const val INVALID = 2

    private const val RETRY_MIGRATE_MS = 60_000L

    /** Xizmat identifikatori -> eski versiyalarda kalit saqlangan Secrets nomi. */
    private val LEGACY: Map<String, String> = linkedMapOf(
        KeyProviders.ANTHROPIC to Prefs.AI_KEY,
        KeyProviders.GEMINI to Prefs.GEMINI_KEY,
        KeyProviders.OPENAI to Prefs.OPENAI_KEY,
        KeyProviders.CUSTOM to Prefs.CUSTOM_KEY,
    )

    private val lock = Any()

    @Volatile
    private var limitsRef: KeyLimits? = null

    @Volatile
    private var migrated = false
    private var nextTry = 0L

    /**
     * Limit holati ro'yxati. SharedPreferences'da saqlanadi; kalitning o'zi emas, faqat qisqa izi yoziladi.
     */
    fun limits(context: Context): KeyLimits {
        val cur = limitsRef
        if (cur != null) return cur
        synchronized(lock) {
            val again = limitsRef
            if (again != null) return again
            val sp = context.applicationContext.getSharedPreferences("ai_key_limits", Context.MODE_PRIVATE)
            val created = KeyLimits(
                object : KeyLimits.Store {
                    override fun load(): String? = sp.getString("s", "")

                    override fun save(data: String?) {
                        sp.edit().putString("s", data ?: "").apply()
                    }
                },
            )
            limitsRef = created
            return created
        }
    }

    /**
     * Eski kalitlarni omborga ko'chiradi (jarayon boshiga bir marta; ko'chirib bo'lmasa daqiqada bir marta qayta urinadi).
     * Kalit omborga yozilgandan keyingina eski nusxa o'chiriladi.
     */
    fun ensureMigrated(context: Context) {
        if (migrated) return
        synchronized(lock) {
            if (migrated) return
            val now = SystemClock.elapsedRealtime()
            if (now < nextTry) return
            val app = context.applicationContext
            var allDone = true
            for ((provider, name) in LEGACY) {
                try {
                    val old = Secrets.get(app, name)
                    if (old.isNullOrEmpty()) continue
                    val slot = KeyVault.add(app, provider, old)
                    if (slot >= 1) {
                        Secrets.put(app, name, null)
                    } else {
                        allDone = false
                    }
                } catch (t: Throwable) {
                    swallowed("AiKeys.ensureMigrated", t)
                    allDone = false
                }
            }
            if (allDone) {
                migrated = true
            } else {
                nextTry = now + RETRY_MIGRATE_MS
            }
        }
    }

    /**
     * Xizmatning kalitlari, o'rin tartibida. Ombor bo'sh va eski kalit hali ko'chirilmagan bo'lsa, o'sha eski kalit.
     * [provider] — [KeyProviders] identifikatori.
     */
    fun keys(context: Context, provider: String): List<String> {
        ensureMigrated(context)
        val app = context.applicationContext
        val stored = KeyVault.all(app, provider)
        if (stored.isNotEmpty()) return stored
        val legacyName = LEGACY[provider] ?: return emptyList()
        val old = Secrets.get(app, legacyName)
        return if (old.isNullOrEmpty()) emptyList() else listOf(old)
    }

    fun count(context: Context, provider: String): Int = keys(context, provider).size

    fun has(context: Context, provider: String): Boolean = count(context, provider) > 0

    /** Kamida bitta kaliti bor xizmatlar, [KeyProviders.all] tartibida. */
    fun providersWithKeys(context: Context): List<String> {
        val out = ArrayList<String>()
        for (p in KeyProviders.all) if (has(context, p)) out.add(p)
        return out
    }

    /** [OK], [LIMIT] yoki [INVALID]: kalitlar ekrani uchun (hamma xizmat va modellar bo'yicha). */
    fun status(context: Context, key: String): Int =
        when (limits(context).status(key, System.currentTimeMillis())) {
            KeyLimits.STATUS_INVALID -> INVALID
            KeyLimits.STATUS_LIMIT -> LIMIT
            else -> OK
        }

    /** Kalit qo'shilgan yoki o'chirilganda chaqiring: eski belgilar yangi kalitga tegishli bo'lib qolmasin. */
    fun forget(context: Context, key: String) {
        limits(context).forgetKey(key)
    }

    /** Hamma limit belgilarini tozalaydi (masalan, foydalanuvchi hisobini to'ldirgan yoki limit oshirilgan bo'lsa). */
    fun clearLimits(context: Context) {
        limits(context).clearAll()
    }
}
