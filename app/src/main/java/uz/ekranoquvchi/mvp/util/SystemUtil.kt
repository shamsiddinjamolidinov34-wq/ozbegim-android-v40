package uz.ekranoquvchi.mvp.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.speech.tts.TextToSpeech
import uz.ekranoquvchi.mvp.ReaderService
import uz.ekranoquvchi.mvp.diag.swallowed

object SystemUtil {
    fun isServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val me = ComponentName(context, ReaderService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun openTtsSettings(context: Context) {
        try {
            context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    /**
     * Nutq dvigatelining ovoz paketini yuklab olish oynasini ochadi. enginePackage berilsa, so'rov aynan shu dvigatelga
     * yo'naltiriladi (telefonda bir nechta dvigatel bo'lsa, boshqasining oynasi ochilmasligi uchun). Dvigatel bunday oynani
     * bermasa, avval umumiy so'rov, u ham bo'lmasa nutq sintezi sozlamalari ochiladi.
     *
     * @return ovoz paketini yuklab olish oynasi ochilgan bo'lsa true; faqat sozlamalarga o'tilgan bo'lsa false
     */
    fun openInstallVoiceData(context: Context, enginePackage: String? = null): Boolean {
        if (!enginePackage.isNullOrEmpty()) {
            try {
                context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(enginePackage))
                return true
            } catch (_: Exception) {
                // bu dvigatel ovoz yuklash oynasini bermaydi: umumiy so'rov sinab ko'riladi
            }
        }
        return try {
            context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
            true
        } catch (_: Exception) {
            try {
                openTtsSettings(context)
            } catch (ex: Throwable) {
                swallowed("SystemUtil.openInstallVoiceData", ex)
            }
            false
        }
    }

    fun openBatterySettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Throwable) {
        false
    }

    /** Do'kon sahifasini ochadi (Google Play yoki boshqa do'kon); bo'lmasa F-Droid sahifasini brauzerda. */
    fun openStorePage(context: Context, pkg: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/$pkg/")))
            } catch (ex: Throwable) {
                swallowed("SystemUtil.openStorePage", ex)
            }
        }
    }
}
