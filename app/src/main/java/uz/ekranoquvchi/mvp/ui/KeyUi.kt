package uz.ekranoquvchi.mvp.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import uz.ekranoquvchi.kalitlar.KeyProviders
import uz.ekranoquvchi.mvp.R
import uz.ekranoquvchi.mvp.diag.swallowed

/**
 * Bosh ekran va «API kalitlari» ekrani uchun umumiy yordamchilar: xizmat nomlari va qo'shimcha ilovalarni ochish.
 *
 * Qo'shimchalar (barchasibittada, YouTubeni endi tinglaymiz, Pul tanuvchi) O'zbegim bilan bir APK'da, alohida jarayonlarda ishlaydi
 * va faqat bosh ekrandagi tugmalar orqali ochiladi (ularning o'z LAUNCHER belgisi yo'q).
 */
internal object KeyUi {
    /** «barchasibittada» qo'shimchasining bosh ekrani (modul `:barchasibittada`). */
    const val BARCHASI = "uz.barchasibittada.MainActivity"

    /** «YouTubeni endi tinglaymiz» qo'shimchasining bosh ekrani (modul `:youtube`). */
    const val YOUTUBE = "uz.tinglaymiz.app.MainActivity"

    /** «Pul tanuvchi» qo'shimchasining bosh ekrani (modul `:pultanuvchi`, jarayon `:pul`). */
    const val PUL = "uz.pultanuvchi.MainActivity"

    /** Xizmat nomi hozirgi tilda ("Boshqa xizmat" tarjima qilinadi, qolganlari brend nomlari). */
    fun providerName(context: Context, provider: String): String =
        if (provider == KeyProviders.CUSTOM) context.getString(R.string.keys_name_custom) else KeyProviders.name(provider)

    fun openBarchasi(context: Context) = openAddon(context, BARCHASI)

    fun openYoutube(context: Context) = openAddon(context, YOUTUBE)

    fun openPul(context: Context) = openAddon(context, PUL)

    private fun openAddon(context: Context, className: String) {
        try {
            context.startActivity(Intent().setClassName(context.packageName, className))
        } catch (t: Throwable) {
            swallowed("KeyUi.openAddon", t)
            Toast.makeText(context, R.string.addon_missing, Toast.LENGTH_LONG).show()
        }
    }
}
