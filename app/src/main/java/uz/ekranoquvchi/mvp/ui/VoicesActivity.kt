package uz.ekranoquvchi.mvp.ui

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import uz.ekranoquvchi.mvp.R
import uz.ekranoquvchi.mvp.content.ContentPipeline
import uz.ekranoquvchi.mvp.content.EngineProfiles
import uz.ekranoquvchi.mvp.diag.Diag
import uz.ekranoquvchi.mvp.diag.swallowed
import uz.ekranoquvchi.mvp.tts.EngineChoice
import uz.ekranoquvchi.mvp.util.Prefs
import uz.ekranoquvchi.mvp.util.SystemUtil

/**
 * Ovoz tanlash. Telefonda o'rnatilgan har qanday nutq dvigatelining (RHVoice, Google, Samsung va boshqalar) yuklab
 * olingan ovoz paketlaridan foydalanish mumkin: dvigatel tanlanadi, uning ovozlari ro'yxatda chiqadi (avval o'zbekcha, ruscha
 * va inglizcha, xohlansa hamma tillar). Ekran tepasida qisqacha qo'llanma: boshqa tildagi ovoz paketini qanday yuklab olish va
 * ishlatish, hamda "Tilni avtomatik aniqlash" tugmasi (standart: yoqiq): har bir matn o'z tilidagi ovoz paketida o'qiladi. Tanlangan ovoz kirill va lotinni qanday o'qishi ham shu yerda belgilanadi: matn baribir
 * O'zbegimning o'z qoidalari bo'yicha tayyorlanadi (raqamlar, Rim raqamlari, telefon raqamlari, yangi lotin, til ko'prigi),
 * faqat kirill lotinga o'tkaziladimi yoki o'zgarishsiz qoladimi, ovoz imkoniyatiga bog'liq.
 * RHVoice ovozlari (Islom, Dilnavoz, Sevinch) ilovaga qo'shilmagan (litsenziya: CC BY-NC-SA 4.0); ular RHVoice orqali o'rnatiladi.
 *
 * Ekran ikki MUSTAQIL bo'limdan iborat (v39): 1) ovoz paketini qo'lda tanlash va yuklab olish: tizim tili o'zbekcha bo'lsa ham
 * telefondagi istalgan tildagi ovoz paketi yuklab olinadi yoki yuklangani tanlanadi; 2) tilni avtomatik aniqlash: matn ichidagi
 * boshqa tildagi so'zlar shu tilning ovoz paketida o'qiladi. Birinchisi ikkinchisiga bog'liq emas: qo'lda tanlangan ovoz
 * avtomatik aniqlash yoqiq yoki o'chiq bo'lishidan qat'i nazar asosiy ovoz bo'lib qoladi.
 */
class VoicesActivity : AppCompatActivity() {
    private lateinit var container: LinearLayout

    /** Dvigatellar va ovozlar ro'yxati shu yerda quriladi: dvigatel almashganda faqat shu qism yangilanadi. */
    private lateinit var voicesBox: LinearLayout

    /** Hozir tanlangan (asosiy) ovoz: qo'lda tanlash bo'limida turadi, ovoz tanlanganda yangilanadi. */
    private lateinit var mainView: TextView

    /** Har til uchun tanlangan ovoz (qisqacha ro'yxat, tilni avtomatik aniqlash bo'limida): ovoz tanlanganda yangilanadi. */
    private lateinit var selectedView: TextView
    private var tts: TextToSpeech? = null
    private var engineName: String? = null
    private var showAll = false
    private var engineGeneration = 0

    /** Birinchi onResume'dan keyin true: boshqa ilovadan (masalan, RHVoice) qaytilganda ro'yxat yangilanadi. */
    private var resumedBefore = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        title = getString(R.string.btn_voices)
        container = findViewById(R.id.container)
        Diag.init(this)

        addText(getString(R.string.voices_intro))

        // 1-bo'lim: ovoz paketini qo'lda tanlash va yuklab olish (tilni avtomatik aniqlashdan mustaqil)
        addHeading(getString(R.string.voices_manual_title))
        addText(getString(R.string.voices_manual_note))
        addMainSummary()
        addGuide()
        addText(getString(R.string.voices_license))
        addButton(getString(R.string.btn_install_rhvoice)) { SystemUtil.openStorePage(this, EngineProfiles.RHVOICE) }
        addButton(getString(R.string.btn_open_rhvoice)) { launchRhvoice() }
        addButton(getString(R.string.btn_install_google_tts)) { SystemUtil.openStorePage(this, EngineProfiles.GOOGLE_TTS) }
        addButton(getString(R.string.btn_tts_settings)) { SystemUtil.openTtsSettings(this) }
        addButton(getString(R.string.pref_tts_engine)) { startActivity(Intent(this, TtsEngineActivity::class.java)) }
        addButton(getString(R.string.btn_default_voice)) { saveVoice("", null) }
        addScriptSection()
        voicesBox = LinearLayout(this)
        voicesBox.orientation = LinearLayout.VERTICAL
        container.addView(voicesBox)

        // 2-bo'lim: tilni avtomatik aniqlash (alohida imkoniyat)
        addHeading(getString(R.string.voices_auto_title))
        addText(getString(R.string.voices_auto_note))
        addAutoLangSwitch()
        addSelectedSummary()

        addAzureSection()
        startTts(initialListEngine())
    }

    /** Tanlangan ovoz paketi qaysi yozuvni o'qiy oladi: matn shunga qarab tayyorlanadi (kirill lotinga o'tkaziladimi). */
    private fun addScriptSection() {
        addText(getString(R.string.voice_reads_intro))
        addButton(getString(R.string.voice_reads_auto)) { saveReads("auto") }
        addButton(getString(R.string.voice_reads_latin)) { saveReads("latin") }
        addButton(getString(R.string.voice_reads_both)) { saveReads("both") }
    }

    /**
     * Qisqacha qo'llanma: boshqa tildagi (masalan, ruscha yoki inglizcha) ovoz paketini qanday yuklab olish va ishlatish.
     * Foydalanuvchi tizim tili o'zbekcha bo'lgani uchun boshqa tildagi ovoz paketini yuklab bo'lmaydi deb o'ylashi mumkin;
     * qo'llanma shu yerda, ovoz tanlanadigan joyning o'zida turadi. Har qadam alohida matn: ekran o'quvchi bilan birma-bir o'qiladi.
     */
    private fun addGuide() {
        addHeading(getString(R.string.voices_guide_title))
        addText(getString(R.string.voices_guide_1))
        addText(getString(R.string.voices_guide_2))
        addText(getString(R.string.voices_guide_3))
        addText(getString(R.string.voices_guide_4))
        addText(getString(R.string.voices_guide_5))
        addText(getString(R.string.voices_guide_note))
    }

    /** Tilni avtomatik aniqlash (standart: yoqiq): har bir matn o'z tilidagi ovoz paketida o'qiladi. */
    private fun addAutoLangSwitch() {
        val sw = SwitchCompat(this)
        sw.text = getString(R.string.auto_lang_title)
        sw.textSize = 17f
        sw.isChecked = Prefs.autoLang(this)
        sw.setPadding(0, 16, 0, 16)
        sw.setOnCheckedChangeListener { _, on ->
            Prefs.get(this).edit().putBoolean(Prefs.AUTO_LANG, on).apply()
            Toast.makeText(this, if (on) R.string.auto_lang_on else R.string.auto_lang_off, Toast.LENGTH_SHORT).show()
        }
        container.addView(sw)
    }

    private fun addMainSummary() {
        mainView = TextView(this)
        mainView.textSize = 17f
        mainView.setPadding(0, 16, 0, 16)
        mainView.isFocusable = true
        container.addView(mainView)
        refreshSelected()
    }

    private fun addSelectedSummary() {
        selectedView = TextView(this)
        selectedView.textSize = 17f
        selectedView.setPadding(0, 16, 0, 16)
        selectedView.isFocusable = true
        container.addView(selectedView)
        refreshSelected()
    }

    /**
     * "Hozir tanlangan ovoz: ..." (qo'lda tanlangan asosiy ovoz) va "Tanlangan ovozlar: O'zbekcha: Islom; Ruscha: ..."
     * (har til uchun, tilni avtomatik aniqlash ishlatadi) matnlarini yangilaydi.
     */
    private fun refreshSelected() {
        val none = getString(R.string.voices_selected_none)
        if (::mainView.isInitialized) {
            val current = if (Prefs.engine(this) == EngineProfiles.AZURE) Prefs.azureVoice(this) else Prefs.voice(this).ifEmpty { none }
            mainView.text = getString(R.string.voices_main_line, current)
        }
        if (!::selectedView.isInitialized) return
        val sb = StringBuilder(getString(R.string.voices_selected_title))
        sb.append('\n').append(getString(R.string.voices_selected_line, getString(R.string.lang_name_uz), Prefs.voiceFor(this, "uz").ifEmpty { none }))
        sb.append('\n').append(getString(R.string.voices_selected_line, getString(R.string.lang_name_ru), Prefs.voiceFor(this, "ru").ifEmpty { none }))
        sb.append('\n').append(getString(R.string.voices_selected_line, getString(R.string.lang_name_en), Prefs.voiceFor(this, "en").ifEmpty { none }))
        selectedView.text = sb.toString()
    }

    private fun saveReads(value: String) {
        Prefs.get(this).edit().putString(Prefs.VOICE_READS, value).apply()
        Toast.makeText(this, R.string.voice_saved, Toast.LENGTH_SHORT).show()
    }

    /** Microsoft Azure ovozlari (onlayn): Madina, Sardor, shuningdek ruscha va inglizcha. Tanlansa, dvigatel "azure" bo'ladi. */
    private fun addAzureSection() {
        addText(getString(R.string.azure_voices_intro))
        val labels = resources.getStringArray(R.array.azure_voice_entries)
        val ids = resources.getStringArray(R.array.azure_voice_values)
        for (i in ids.indices) {
            val id = ids[i]
            val label = if (i < labels.size) labels[i] else id
            addButton(getString(R.string.voice_choose, label)) { saveAzureVoice(id, label) }
        }
        addButton(getString(R.string.btn_back_to_local)) { backToLocal() }
    }

    private fun saveAzureVoice(id: String, label: String) {
        Prefs.get(this).edit()
            .putString(Prefs.AZURE_VOICE, id)
            .putString(Prefs.ENGINE, EngineProfiles.AZURE)
            .apply()
        Toast.makeText(this, getString(R.string.azure_voice_saved, label), Toast.LENGTH_LONG).show()
    }

    private fun backToLocal() {
        Prefs.get(this).edit().putString(Prefs.ENGINE, "auto").apply()
        Toast.makeText(this, R.string.local_voice_restored, Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        // RHVoice yoki tizim sozlamalaridan qaytilganda yangi ovoz paketi yuklab olingan bo'lishi mumkin. Ilgari ro'yxat faqat
        // ekran ochilganda tuzilardi, shuning uchun yangi (masalan, ruscha) ovozlar ekranni yopib qayta ochmaguncha ko'rinmasdi.
        if (resumedBefore && ::voicesBox.isInitialized) startTts(engineName)
        resumedBefore = true
        refreshSelected()
    }

    override fun onDestroy() {
        engineGeneration++
        try {
            tts?.shutdown()
        } catch (ex: Throwable) {
            swallowed("VoicesActivity.onDestroy", ex)
        }
        tts = null
        super.onDestroy()
    }

    private fun addText(text: String, parent: LinearLayout = container) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 17f
        tv.setPadding(0, 16, 0, 16)
        tv.isFocusable = true
        parent.addView(tv)
    }

    /** Sarlavha: qalin, ekran o'quvchida sarlavha deb belgilanadi (sarlavhalar bo'yicha yurish mumkin). */
    private fun addHeading(text: String, parent: LinearLayout = container) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 19f
        tv.setTypeface(tv.typeface, Typeface.BOLD)
        tv.setPadding(0, 24, 0, 16)
        tv.isFocusable = true
        ViewCompat.setAccessibilityHeading(tv, true)
        parent.addView(tv)
    }

    private fun addButton(text: String, parent: LinearLayout = container, action: () -> Unit) {
        val b = Button(this)
        b.text = text
        b.setOnClickListener { action() }
        parent.addView(b)
    }

    private fun launchRhvoice() {
        val intent = packageManager.getLaunchIntentForPackage(EngineProfiles.RHVOICE)
        if (intent == null) {
            Toast.makeText(this, R.string.rhvoice_missing, Toast.LENGTH_LONG).show()
        } else {
            startActivity(intent)
        }
    }

    /** Ovozlar ro'yxati qaysi dvigateldan boshlanadi: hozir tanlangani (RHVoice yoki boshqa o'rnatilgan dvigatel), aks holda tizim standarti. */
    private fun initialListEngine(): String? {
        val chosen = when (Prefs.engine(this)) {
            "rhvoice" -> if (SystemUtil.isInstalled(this, EngineProfiles.RHVOICE)) EngineProfiles.RHVOICE else null
            "custom" -> Prefs.enginePackage(this).takeIf { it.isNotEmpty() && it != packageName && SystemUtil.isInstalled(this, it) }
            else -> null
        }
        if (chosen != null) return chosen
        // O'zbegimning o'z dvigateli tizim standarti bo'lsa, ro'yxat uning ortidagi haqiqiy dvigateldan boshlanadi
        return if (EngineChoice.isDefault(this)) EngineChoice.backendPackage(this) else null
    }

    /** engine == null: tizim standart dvigateli. Dvigatel almashganda eski ro'yxat tozalanib, yangisi quriladi. */
    private fun startTts(engine: String?) {
        val gen = ++engineGeneration
        try {
            tts?.shutdown()
        } catch (ex: Throwable) {
            swallowed("VoicesActivity.startTts", ex)
        }
        tts = null
        engineName = engine
        voicesBox.removeAllViews()
        val listener = TextToSpeech.OnInitListener { status ->
            runOnUiThread { if (gen == engineGeneration) showVoices(status) }
        }
        tts = try {
            if (engine == null) TextToSpeech(this, listener) else TextToSpeech(this, listener, engine)
        } catch (_: Throwable) {
            null
        }
        if (tts == null) addText(getString(R.string.health_tts_failed), voicesBox)
    }

    private fun showVoices(status: Int) {
        val t = tts
        voicesBox.removeAllViews()
        if (status != TextToSpeech.SUCCESS || t == null) {
            addText(getString(R.string.health_tts_failed), voicesBox)
            return
        }
        if (engineName == null) engineName = t.defaultEngine
        val engines: List<TextToSpeech.EngineInfo> = try {
            t.engines.orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        val currentLabel = engines.firstOrNull { it.name == engineName }?.label ?: engineName.orEmpty()
        addText(getString(R.string.voices_engine_now, currentLabel), voicesBox)
        // Ovoz paketini yuklab olish: shu dvigatelning o'z oynasi (masalan, Google nutq xizmatida til va ovozlar ro'yxati)
        addButton(getString(R.string.btn_install_voice_data, currentLabel), voicesBox) { downloadVoiceData() }

        // Telefonda o'rnatilgan boshqa dvigatellar (yuklab olingan ovoz paketlari)
        val others = engines.filter { it.name != engineName && it.name != packageName }
        if (others.isNotEmpty()) addText(getString(R.string.voices_engines_intro), voicesBox)
        for (e in others) {
            val engine = e.name
            addButton(getString(R.string.engine_choose, e.label ?: engine), voicesBox) { startTts(engine) }
        }

        val all: List<Voice> = try {
            t.voices?.toList().orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        // Qaysi tilning ovoz paketi bu dvigatelda yo'q: foydalanuvchiga qo'llanma bo'yicha yuklab olish eslatiladi
        // O'zbekcha ovoz yo'q bo'lsa, istalgan boshqa tildagi ovozni tanlash mumkinligi aytiladi (tizim tili o'zbekcha bo'lsa ham)
        for ((key, nameRes) in listOf("uz" to R.string.lang_name_uz, "ru" to R.string.lang_name_ru, "en" to R.string.lang_name_en)) {
            if (all.none { voiceLang(it) == key }) {
                if (key == "uz") addText(getString(R.string.voices_uz_missing_hint), voicesBox)
                else addText(getString(R.string.voices_missing_hint, getString(nameRes)), voicesBox)
            }
        }
        // Odatda o'zbekcha, ruscha va inglizcha ovozlar ko'rsatiladi (ilgari faqat o'zbekcha edi, ruscha ovoz paketlari yashirin
        // qolardi). Ular yo'q bo'lsa, hamma ovoz ko'rsatiladi: ro'yxat bo'sh qolmaydi.
        val listed = all.filter { isListedLang(it) }
        // Almashtirish tugmasi faqat boshqa tillarning ovozlari ham bo'lganda kerak. U ro'yxatdan OLDIN turadi: uzun ro'yxatni
        // oxirigacha aylantirmasdan, istalgan tildagi ovoz paketini topish mumkin bo'lsin.
        if (listed.isNotEmpty() && all.size > listed.size) {
            addButton(getString(if (showAll) R.string.voices_show_uz else R.string.voices_show_all), voicesBox) {
                showAll = !showAll
                showVoices(TextToSpeech.SUCCESS)
            }
        }
        val shown = (if (showAll || listed.isEmpty()) all else listed)
            .sortedWith(compareBy<Voice>({ langRank(it) }, { it.name }))
        if (shown.isEmpty()) addText(getString(R.string.voices_none), voicesBox)
        var lastGroup = -1
        for (v in shown) {
            val group = langRank(v)
            if (group != lastGroup) {
                lastGroup = group
                addHeading(getString(groupTitle(group)), voicesBox)
            }
            val notInstalled = isNotInstalled(v)
            val flags = StringBuilder()
            if (notInstalled) flags.append(getString(R.string.voice_flag_not_installed))
            if (isOnlineVoice(v)) flags.append(getString(R.string.voice_flag_online))
            addText(v.name + " (" + v.locale.toLanguageTag() + ")" + flags, voicesBox)
            if (notInstalled) {
                // Yuklab olinmagan ovozni tinglab ham, tanlab ham bo'lmaydi: avval dvigatelning ovoz yuklash oynasi ochiladi
                addButton(getString(R.string.voice_download, v.name), voicesBox) { downloadVoiceData() }
            } else {
                addButton(getString(R.string.voice_listen, v.name), voicesBox) { listen(v) }
                addButton(getString(R.string.voice_choose, v.name), voicesBox) { saveVoice(v.name, engineName, v.locale.language) }
            }
        }
    }

    /** Ovoz dvigatelda ro'yxatda bor, lekin hali yuklab olinmagan (Google nutq xizmati kabi dvigatellar shunday belgilaydi). */
    private fun isNotInstalled(v: Voice): Boolean = try {
        v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
    } catch (_: Throwable) {
        false
    }

    /** Ovoz internet orqali gapiradi (yuklab olinmaydi, ishlashi uchun tarmoq kerak). */
    private fun isOnlineVoice(v: Voice): Boolean = try {
        v.isNetworkConnectionRequired
    } catch (_: Throwable) {
        false
    }

    /** Hozirgi ro'yxat dvigatelining ovoz paketlarini yuklab olish oynasini ochadi; ochilmasa, yo'l-yo'riq aytiladi. */
    private fun downloadVoiceData() {
        val opened = SystemUtil.openInstallVoiceData(this, engineName)
        if (!opened) Toast.makeText(this, R.string.voice_install_data_missing, Toast.LENGTH_LONG).show()
    }

    /** Ovozning til kaliti: "uz", "ru", ... (dvigatellar "uzb", "rus" ham beradi). */
    private fun voiceLang(v: Voice): String = Prefs.langKey(v.locale.language) ?: v.locale.language

    /** Ro'yxatda odatda ko'rsatiladigan tillar: o'zbekcha, ruscha va inglizcha. */
    private fun isListedLang(v: Voice): Boolean {
        val l = voiceLang(v)
        return l == "uz" || l == "ru" || l == "en"
    }

    /** Tartib: avval o'zbekcha, keyin ruscha, inglizcha, so'ng qolganlari. */
    private fun langRank(v: Voice): Int = when (voiceLang(v)) {
        "uz" -> 0
        "ru" -> 1
        "en" -> 2
        else -> 3
    }

    /** Ovozlar guruhining sarlavhasi (langRank bo'yicha). */
    private fun groupTitle(rank: Int): Int = when (rank) {
        0 -> R.string.voices_group_uz
        1 -> R.string.voices_group_ru
        2 -> R.string.voices_group_en
        else -> R.string.voices_group_other
    }

    /**
     * Namuna ovoz. Matn amaldagi qoidalar bilan tayyorlanadi: "Ovoz yozuvi" sozlamasi "lotin va kirill" bo'lsa, namunadagi
     * kirill so'z o'zgarishsiz yuboriladi. Ovoz uni o'qiy olmasa, "faqat lotin"ni tanlang.
     */
    private fun listen(v: Voice) {
        val t = tts ?: return
        try {
            t.setVoice(v)
            // Ruscha va inglizcha ovozga o'zbekcha namuna aytilmaydi: o'z tilidagi namuna eshittiriladi
            val sample = when (voiceLang(v)) {
                "ru" -> getString(R.string.tts_sample_ru)
                "en" -> getString(R.string.tts_sample_en)
                else -> {
                    val opts = Prefs.pipelineOptions(this, Prefs.engineReadsCyrillic(this, engineName))
                    ContentPipeline.process(getString(R.string.voice_sample), opts).text
                }
            }
            t.speak(sample, TextToSpeech.QUEUE_FLUSH, null, "sample")
        } catch (ex: Throwable) {
            swallowed("VoicesActivity.listen", ex)
        }
    }

    /** Tizimning standart dvigateli nomi (tanlangan ovoz shunisidan bo'lsa, dvigatel "system" deb saqlanadi). */
    private fun systemDefaultEngine(): String? = try {
        tts?.defaultEngine
    } catch (_: Throwable) {
        null
    }

    private fun saveVoice(name: String, engine: String?, lang: String = "") {
        val e = Prefs.get(this).edit().putString(Prefs.VOICE, name)
        if (name.isEmpty()) {
            e.remove(Prefs.VOICE_LANG).remove(Prefs.VOICE_LANG_FOR)
            Prefs.clearVoicesFor(this)
        } else {
            // Har til uchun ovoz alohida eslab qolinadi: tizim dvigateli (O'zbegim afzal ko'rilgan mexanizm) o'zbekcha matnga
            // o'zbek ovozini, ruscha matnga ruscha ovozni beradi
            Prefs.setVoiceFor(this, lang, name)
            // Ovoz tili: Tafsilotlar > Matn tili "Avtomatik" bo'lsa, matn shu tilga qarab tayyorlanadi
            e.putString(Prefs.VOICE_LANG, lang).putString(Prefs.VOICE_LANG_FOR, name)
            // Ilgari "rhvoice" qolib ketsa, tizim dvigatelidan tanlangan ovoz hech qachon qo'llanmasdi.
            // Boshqa o'rnatilgan dvigatelning ovozi tanlansa, dvigatel "custom" bo'lib, paket nomi alohida saqlanadi.
            when {
                engine == EngineProfiles.RHVOICE -> e.putString(Prefs.ENGINE, "rhvoice")
                engine == null || engine == systemDefaultEngine() -> e.putString(Prefs.ENGINE, "system")
                else -> e.putString(Prefs.ENGINE, "custom").putString(Prefs.ENGINE_PACKAGE, engine)
            }
            // Yangi ovoz tanlansa, yozuv imkoniyati dvigatel profiliga qaytadi (kerak bo'lsa, yuqoridagi tugmalar bilan o'zgartiriladi)
            e.putString(Prefs.VOICE_READS, "auto")
        }
        e.apply()
        refreshSelected()
        Toast.makeText(this, R.string.voice_saved, Toast.LENGTH_SHORT).show()
    }
}
