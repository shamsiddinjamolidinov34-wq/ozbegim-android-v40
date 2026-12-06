package uz.ekranoquvchi.mvp.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import uz.ekranoquvchi.kalitlar.KeyProviders
import uz.ekranoquvchi.kalitlar.KeyVault
import uz.ekranoquvchi.mvp.R
import uz.ekranoquvchi.mvp.ReaderService
import uz.ekranoquvchi.mvp.diag.Diag
import uz.ekranoquvchi.mvp.net.AiKeys
import uz.ekranoquvchi.mvp.net.KeyFeatures
import uz.ekranoquvchi.mvp.net.Online
import uz.ekranoquvchi.mvp.util.SharedFiles
import uz.ekranoquvchi.mvp.util.SystemUtil
import uz.ekranoquvchi.mvp.util.UserFiles

class MainActivity : AppCompatActivity() {
    private fun click(id: Int, action: () -> Unit) {
        findViewById<Button>(id).setOnClickListener { action() }
    }

    private fun open(cls: Class<*>) = startActivity(Intent(this, cls))

    private fun editor(file: String, titleRes: Int, helpRes: Int) {
        startActivity(
            Intent(this, TextFileEditorActivity::class.java)
                .putExtra(TextFileEditorActivity.EXTRA_FILE, file)
                .putExtra(TextFileEditorActivity.EXTRA_TITLE, titleRes)
                .putExtra(TextFileEditorActivity.EXTRA_HELP, helpRes)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Diag.init(this)
        SharedFiles.dir(cacheDir) // eskirgan ulashish fayllarini (zaxira nusxa, jurnal) o'chiradi
        click(R.id.btn_enable) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        // "Pul tanuvchi": ikkinchi tugma; alohida jarayonda ochiladi (qarang: KeyUi.openPul)
        click(R.id.btn_pul) { KeyUi.openPul(this) }
        click(R.id.btn_settings) { open(SettingsActivity::class.java) }
        // Qo'shimchalar: O'zbegim bilan bir APK'da, alohida jarayonda ishlaydi; ochish faqat shu tugmalar orqali
        click(R.id.btn_keys) { open(KeysActivity::class.java) }
        click(R.id.btn_barchasi) { KeyUi.openBarchasi(this) }
        click(R.id.btn_youtube) { KeyUi.openYoutube(this) }
        click(R.id.btn_details) { open(DetailsActivity::class.java) }
        // Avtomatik tarjima: bitta tugma yoqadi va o'chiradi; yoqilgandan keyin hamma joyda o'zi ishlaydi
        click(R.id.btn_auto_translate) {
            if (AutoTranslateUi.isOn(this)) {
                AutoTranslateUi.turnOff(this)
                refreshAutoTranslateButton()
            } else {
                AutoTranslateUi.requestEnable(this) { refreshAutoTranslateButton() }
            }
        }
        click(R.id.btn_voices) { open(VoicesActivity::class.java) }
        // Tizim nutq dvigateli: bitta tugma O'zbegimni "Afzal ko'rilgan mexanizm" qiladi (yoqilgan bo'lsa, oldingisiga qaytaradi)
        click(R.id.btn_tts_engine) { TtsEngineUi.press(this) { refreshTtsButton() } }
        // TalkBack + O'zbegim ovozi: boshqaruvni TalkBack bajaradi, O'zbegim ovoz beradi (boshqaruv eng ishonchli tartib)
        click(R.id.btn_talkback) { TalkBackUi.press(this) { refreshTalkBackButton() } }
        click(R.id.btn_ai) { open(AiSettingsActivity::class.java) }
        click(R.id.btn_gestures) { open(GesturesActivity::class.java) }
        click(R.id.btn_tutorial) { open(TutorialActivity::class.java) }
        click(R.id.btn_test) {
            val service = ReaderService.instance
            if (service == null) {
                Toast.makeText(this, R.string.test_not_running, Toast.LENGTH_LONG).show()
            } else {
                service.speakTest()
            }
        }
        click(R.id.btn_health) { open(HealthActivity::class.java) }
        click(R.id.btn_log) { open(LogActivity::class.java) }
        click(R.id.btn_dictionary) { editor(UserFiles.DICTIONARY, R.string.btn_dictionary, R.string.help_dictionary) }
        click(R.id.btn_labels) { editor(UserFiles.LABELS, R.string.btn_labels, R.string.help_labels) }
        click(R.id.btn_profiles) { editor(UserFiles.PROFILES, R.string.btn_profiles, R.string.help_profiles) }
        click(R.id.btn_backup) { open(BackupActivity::class.java) }
        click(R.id.btn_contact) { open(ContactActivity::class.java) }
    }

    private fun refreshAutoTranslateButton() {
        findViewById<Button>(R.id.btn_auto_translate).setText(
            if (AutoTranslateUi.isOn(this)) R.string.auto_tr_btn_on else R.string.auto_tr_btn_off
        )
    }

    private fun refreshTtsButton() {
        findViewById<Button>(R.id.btn_tts_engine).text = TtsEngineUi.buttonText(this)
    }

    private fun refreshTalkBackButton() {
        findViewById<Button>(R.id.btn_talkback).text = TalkBackUi.buttonText(this)
    }

    /**
     * Qo'shilgan kalitlar xulosasi. Kalitlarni ochish Keystore'ga murojaat qiladi, shuning uchun orqa oqimda hisoblanadi.
     * "Barchasi bittada" boshqa jarayonda kalit qo'shgan bo'lishi mumkin: avval ombor qaytadan o'qiladi.
     */
    private fun refreshKeysSummary() {
        val app = applicationContext
        Online.async({
            KeyVault.refresh(app)
            val counts = HashMap<String, Int>()
            for (p in KeyProviders.all) counts[p] = AiKeys.count(app, p)
            KeyFeatures.summary(counts) { KeyUi.providerName(app, it) }
        }) { summary ->
            if (summary != null && !isFinishing && !isDestroyed) {
                val view = findViewById<TextView>(R.id.keys_summary)
                val text =
                    if (summary.isEmpty()) getString(R.string.main_keys_none) else getString(R.string.main_keys_some, summary)
                // Bir xil matnni qayta qo'ymaymiz: ekran o'quvchi uni qaytadan o'qib yubormasin
                if (view.text.toString() != text) view.text = text
                view.visibility = View.VISIBLE
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAutoTranslateButton()
        refreshTtsButton()
        refreshTalkBackButton()
        refreshKeysSummary()
        findViewById<TextView>(R.id.status).setText(
            if (SystemUtil.isServiceEnabled(this)) R.string.main_status_on else R.string.main_status_off
        )
    }
}
