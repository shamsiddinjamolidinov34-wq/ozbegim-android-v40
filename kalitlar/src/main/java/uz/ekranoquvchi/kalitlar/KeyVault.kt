package uz.ekranoquvchi.kalitlar

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API kalitlarining umumiy ombori: O'zbegim va "Barchasi bittada" shu yerdan o'qiydi va shu yerga yozadi.
 *
 * - Har bir AI xizmati uchun kamida [MIN_SLOTS] ta (eng ko'pi [MAX] ta) kalit saqlanadi.
 * - Kalitlar Android Keystore (AES-256-GCM) bilan shifrlanadi. Keystore ishlamasa kalit SAQLANMAYDI: ochiq matn zaxirasi yo'q.
 * - Fayl ilovaning zaxiraga tushmaydigan papkasida ([Context.getNoBackupFilesDir]) turadi; FileProvider yo'llariga kirmaydi.
 * - Ikki jarayon (asosiy va ":barchasi") bir faylni fayl qulfi bilan xavfsiz ishlatadi (batafsil: [VaultFile]).
 *
 * Barcha funksiyalar istisno chiqarmaydi: xato bo'lsa bo'sh natija yoki false qaytaradi.
 */
object KeyVault {
    /** Har bir xizmat uchun kamida shuncha kalit qo'shish kafolatlanadi. */
    const val MIN_SLOTS = 5

    /** Har bir xizmat uchun kalitlarning eng ko'pi. */
    const val MAX = VaultFile.MAX_SLOTS

    @Volatile
    private var vault: VaultFile? = null

    private fun vault(ctx: Context): VaultFile? {
        val v = vault
        if (v != null) return v
        synchronized(this) {
            val again = vault
            if (again != null) return again
            return try {
                val dir = File(ctx.applicationContext.noBackupFilesDir, "kalitlar")
                val created = VaultFile(dir, KeystoreBox)
                vault = created
                created
            } catch (t: Throwable) {
                null
            }
        }
    }

    /** Berilgan o'rindagi (1..MAX) kalit; bo'sh bo'lishi mumkin. */
    fun getSlot(ctx: Context, p: String, slot: Int): String = vault(ctx)?.get(p, slot) ?: ""

    /** Xizmatning barcha kalitlari, o'rin tartibida. */
    fun all(ctx: Context, p: String): List<String> = vault(ctx)?.all(p) ?: emptyList()

    /** Kalit bor o'rinlar raqamlari, o'sish tartibida. */
    fun slots(ctx: Context, p: String): List<Int> = vault(ctx)?.slots(p) ?: emptyList()

    fun count(ctx: Context, p: String): Int = vault(ctx)?.slots(p)?.size ?: 0

    fun has(ctx: Context, p: String): Boolean = count(ctx, p) > 0

    /** Birinchi bo'sh o'rin (1..MAX) yoki hammasi band bo'lsa 0. */
    fun freeSlot(ctx: Context, p: String): Int = vault(ctx)?.freeSlot(p) ?: 0

    /** Kalitni berilgan o'ringa yozadi. Bo'sh kalit o'rinni tozalaydi. Saqlab bo'lmasa false (masalan, Keystore ishlamasa). */
    fun setSlot(ctx: Context, p: String, slot: Int, key: String): Boolean {
        val clean = cleanKey(key)
        val v = vault(ctx) ?: return false
        return if (clean.isEmpty()) v.remove(p, slot) else v.set(p, slot, clean)
    }

    fun removeSlot(ctx: Context, p: String, slot: Int): Boolean = vault(ctx)?.remove(p, slot) ?: false

    /**
     * Kalitni birinchi bo'sh o'ringa qo'shadi (shu kalit allaqachon bor bo'lsa, takror qo'shilmaydi).
     * @return o'rin raqami (1..MAX), [VaultFile.ADD_FULL] (hamma o'rin band) yoki [VaultFile.ADD_FAILED]
     */
    fun add(ctx: Context, p: String, key: String): Int {
        val v = vault(ctx) ?: return VaultFile.ADD_FAILED
        return v.add(p, cleanKey(key))
    }

    /** Boshqa jarayon o'zgartirgan bo'lishi mumkin: keyingi o'qishda fayl qaytadan o'qiladi (ekran ochilganda chaqiring). */
    fun refresh(ctx: Context) {
        vault(ctx)?.invalidate()
    }

    /** Ko'rsatish uchun yashirilgan ko'rinish: faqat oxirgi 4 belgi. */
    fun hint(ctx: Context, p: String, slot: Int): String {
        val k = getSlot(ctx, p, slot)
        if (k.isEmpty()) return ""
        return if (k.length <= 8) "••••" else "••••" + k.takeLast(4)
    }

    /** Buferdan joylashda ortib qolgan bo'shliq, qo'shtirnoq va «key=» ni olib tashlaydi. */
    fun cleanKey(k: String): String {
        val sb = StringBuilder()
        for (ch in k) {
            if (ch.code in 33..126 && ch != '"' && ch != '\'' && ch != '`') sb.append(ch)
        }
        var s = sb.toString()
        if (s.startsWith("key=", ignoreCase = true)) s = s.substring(4)
        if (s.length > VaultFile.MAX_KEY_CHARS) s = s.substring(0, VaultFile.MAX_KEY_CHARS)
        return s
    }

    /** Keystore ishlaydimi: sinov matnini shifrlab, qaytarib ochib ko'radi. Ishlamasa kalitlarni saqlab bo'lmaydi. */
    fun keystoreWorks(ctx: Context): Boolean = vault(ctx)?.selfTest() ?: false
}

/** Android Keystore bilan AES-256-GCM. Kalit qurilmadan chiqmaydi; ochiq matn zaxirasi yo'q. */
internal object KeystoreBox : SecretBox {
    private const val ALIAS = "ozbegim_kalitlar_v1"
    private const val IV_BYTES = 12

    override fun seal(plain: String): String? {
        try {
            val secret = key(true) ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret)
            val iv = cipher.iv
            val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            return Base64.getEncoder().encodeToString(iv + body)
        } catch (t: Throwable) {
            return null
        }
    }

    override fun open(sealed: String): String? {
        try {
            val raw = Base64.getDecoder().decode(sealed)
            if (raw.size <= IV_BYTES) return null
            val secret = key(false) ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, raw, 0, IV_BYTES))
            return String(cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES), Charsets.UTF_8)
        } catch (t: Throwable) {
            return null
        }
    }

    /** Kalit yo'q bo'lsa va create=true bo'lsa yaratiladi. Yaratish faqat yozish qulfi ostida (VaultFile.mutate) chaqiriladi. */
    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        val existing = ks.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        if (!create) return null
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }
}
