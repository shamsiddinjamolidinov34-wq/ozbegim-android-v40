package uz.ekranoquvchi.mvp.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import uz.ekranoquvchi.kalitlar.ApiVerdict
import uz.ekranoquvchi.kalitlar.KeyDiagnostics
import uz.ekranoquvchi.kalitlar.KeyProviders
import uz.ekranoquvchi.kalitlar.KeyVault
import uz.ekranoquvchi.kalitlar.VaultFile
import uz.ekranoquvchi.mvp.R
import uz.ekranoquvchi.mvp.diag.swallowed
import uz.ekranoquvchi.mvp.net.AiKeys
import uz.ekranoquvchi.mvp.net.KeyFeatures
import uz.ekranoquvchi.mvp.util.Prefs

/**
 * «API kalitlari»: sun'iy intellekt xizmatlarining kalitlarini qo'shish va o'chirish.
 *
 *  - Har bir xizmat (Gemini, Claude, ChatGPT, Grok, boshqa) uchun kamida [KeyVault.MIN_SLOTS], ko'pi bilan [KeyVault.MAX] kalit.
 *    Ombor O'zbegim va «Barchasi bittada» uchun umumiy ([KeyVault]); kalitlar Android Keystore bilan shifrlanadi.
 *  - Ekran tarmoqqa chiqmaydi va onlayn rejimni yoqmaydi: kalit qo'shish faqat kalitni saqlaydi. Onlayn rejim «Sun'iy intellekt va
 *    onlayn imkoniyatlar» ekranida alohida yoqiladi (u yerda nima yuborilishi tushuntiriladi va tasdiq so'raladi).
 *  - Pastda «Kalitga bog'liq imkoniyatlar»: qo'shilgan kalitlarga qarab O'zbegim va «Barchasi bittada»ning qaysi imkoniyati ochiqligi.
 *  - Skrinshot va so'nggi ilovalar rasmiga tushmasligi uchun FLAG_SECURE qo'yilgan.
 */
class KeysActivity : AppCompatActivity() {
    private class Card(
        val provider: String,
        val heading: TextView,
        val slots: LinearLayout,
        val input: EditText,
        val add: Button,
    )

    private lateinit var container: LinearLayout
    private lateinit var keystoreText: TextView
    private lateinit var onlineText: TextView
    private lateinit var featuresBox: LinearLayout
    private val cards = ArrayList<Card>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_list)
        title = getString(R.string.keys_title)
        container = findViewById(R.id.container)
        build()
    }

    override fun onResume() {
        super.onResume()
        // «Barchasi bittada» boshqa jarayonda kalit qo'shgan yoki o'chirgan bo'lishi mumkin
        KeyVault.refresh(this)
        AiKeys.ensureMigrated(this)
        refreshStatus()
        for (card in cards) refreshCard(card)
        refreshFeatures()
    }

    // ------------------------------------------------------------------ tuzilma

    private fun build() {
        addText(getString(R.string.keys_intro, KeyVault.MIN_SLOTS, KeyVault.MAX))
        keystoreText = addText(getString(R.string.health_keystore_bad))
        keystoreText.visibility = View.GONE
        onlineText = addText("")
        addButton(getString(R.string.btn_ai)) { startActivity(Intent(this, AiSettingsActivity::class.java)) }
        addText(getString(R.string.keys_project_note))
        addButton(getString(R.string.keys_btn_test)) { chooseTest() }
        addButton(getString(R.string.keys_btn_reset_limits)) {
            AiKeys.clearLimits(this)
            for (card in cards) refreshCard(card)
            say(getString(R.string.keys_limits_reset))
        }

        for (p in KeyProviders.all) buildCard(p)

        addHeading(getString(R.string.keys_features_title))
        addText(getString(R.string.keys_features_intro))
        featuresBox = LinearLayout(this)
        featuresBox.orientation = LinearLayout.VERTICAL
        container.addView(featuresBox)
        addButton(getString(R.string.keys_btn_open_barchasi)) { KeyUi.openBarchasi(this) }
    }

    private fun buildCard(provider: String) {
        val name = KeyUi.providerName(this, provider)
        val heading = addHeading("")
        val slots = LinearLayout(this)
        slots.orientation = LinearLayout.VERTICAL
        container.addView(slots)

        val input = EditText(this)
        input.hint = getString(R.string.keys_input_hint, name)
        // Kalit matni ko'rinadi (ekran o'quvchi bilan tekshirish mumkin), klaviatura eslab qolmaydi
        input.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        input.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        container.addView(input)

        val add = addButton(getString(R.string.keys_btn_add, name)) { }
        val card = Card(provider, heading, slots, input, add)
        add.setOnClickListener { addKey(card) }
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) {
                addKey(card)
                true
            } else {
                false
            }
        }
        cards.add(card)

        val site = KeyProviders.site(provider)
        if (site.isNotEmpty()) {
            addButton(getString(R.string.keys_btn_site, name, KeyProviders.siteShort(provider))) { openSite(site) }
        }
        if (provider == KeyProviders.CUSTOM) addText(getString(R.string.keys_custom_note))
    }

    // ------------------------------------------------------------------ yangilash

    private fun refreshStatus() {
        onlineText.setText(if (Prefs.onlineEnabled(this)) R.string.keys_online_on else R.string.keys_online_off)
        // Shifrlash ishlamasa, kalit saqlanmaydi: buni oldindan aytamiz
        keystoreText.visibility = if (KeyVault.keystoreWorks(this)) View.GONE else View.VISIBLE
    }

    private fun refreshCard(card: Card) {
        val p = card.provider
        val name = KeyUi.providerName(this, p)
        val slots = KeyVault.slots(this, p)
        card.heading.text = getString(R.string.keys_service_heading, name, slots.size, KeyVault.MAX)
        card.slots.removeAllViews()
        if (slots.isEmpty()) {
            card.slots.addView(plainText(getString(R.string.keys_none_yet)))
        }
        for (slot in slots) {
            val key = KeyVault.getSlot(this, p, slot)
            var line = getString(R.string.keys_slot_line, slot, KeyVault.hint(this, p, slot))
            // Ekran o'quvchi nuqtalarni bittalab o'qimasligi uchun faqat oxirgi belgilar aytiladi
            val tail = if (key.length <= 8) "" else key.takeLast(4)
            var spoken = getString(R.string.keys_slot_line, slot, tail).trimEnd(' ', ':')
            val status = when (AiKeys.status(this, key)) {
                AiKeys.LIMIT -> getString(R.string.keys_slot_limit)
                AiKeys.INVALID -> getString(R.string.keys_slot_invalid)
                else -> ""
            }
            if (status.isNotEmpty()) {
                line += " ($status)"
                spoken += ", $status"
            }

            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val text = plainText(line)
            text.contentDescription = spoken
            text.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            val delete = Button(this)
            delete.setText(R.string.keys_delete)
            delete.contentDescription = getString(R.string.keys_delete_desc, name, slot)
            delete.setOnClickListener { confirmDelete(p, slot) }
            row.addView(text)
            row.addView(delete)
            card.slots.addView(row)
        }
        val full = slots.size >= KeyVault.MAX
        card.input.visibility = if (full) View.GONE else View.VISIBLE
        card.add.visibility = if (full) View.GONE else View.VISIBLE
    }

    private fun refreshFeatures() {
        featuresBox.removeAllViews()
        val have = HashSet<String>()
        for (p in KeyProviders.all) if (AiKeys.has(this, p)) have.add(p)
        val has = { p: String -> p in have }
        val online = Prefs.onlineEnabled(this)
        val orWord = getString(R.string.keys_or)
        val nameOf = { p: String -> KeyUi.providerName(this, p) }
        var lastApp = -1
        for (f in KeyFeatures.ALL) {
            if (f.app != lastApp) {
                lastApp = f.app
                val label = when (f.app) {
                    KeyFeatures.APP_OZBEGIM -> R.string.keys_app_ozbegim
                    KeyFeatures.APP_PUL -> R.string.keys_app_pul
                    else -> R.string.keys_app_barchasi
                }
                featuresBox.addView(subHeading(getString(label)))
            }
            val title = getString(featureTitle(f.id))
            val line = when {
                f.needs.isEmpty() -> getString(R.string.keys_feature_free, title)
                !KeyFeatures.keyReady(f, has) ->
                    getString(R.string.keys_feature_closed, title, KeyFeatures.neededNames(f, orWord, nameOf))
                f.needsOnline && !online ->
                    getString(R.string.keys_feature_online_off, title, KeyFeatures.openedBy(f, has, nameOf).joinToString(", "))
                else ->
                    getString(R.string.keys_feature_open, title, KeyFeatures.openedBy(f, has, nameOf).joinToString(", "))
            }
            featuresBox.addView(plainText(line))
        }
    }

    private fun featureTitle(id: String): Int = when (id) {
        "ozb_translate" -> R.string.kf_ozb_translate
        "ozb_describe" -> R.string.kf_ozb_describe
        "qa" -> R.string.kf_qa
        "image_read" -> R.string.kf_image_read
        "pdf_scan" -> R.string.kf_pdf_scan
        "audio_text" -> R.string.kf_audio_text
        "video" -> R.string.kf_video
        "image_make" -> R.string.kf_image_make
        "voices_cloud" -> R.string.kf_voices_cloud
        "voices_free" -> R.string.kf_voices_free
        "pul_ai" -> R.string.kf_pul_ai
        else -> R.string.keys_features_title
    }

    // ------------------------------------------------------------------ amallar

    private fun addKey(card: Card) {
        val input = card.input
        val p = card.provider
        val name = KeyUi.providerName(this, p)
        val key = KeyVault.cleanKey(input.text.toString())
        if (key.isEmpty()) {
            say(getString(R.string.keys_add_empty))
            input.requestFocus()
            return
        }
        when (val slot = KeyVault.add(this, p, key)) {
            VaultFile.ADD_FULL -> say(getString(R.string.keys_add_full, name, KeyVault.MAX))
            VaultFile.ADD_FAILED -> {
                say(getString(R.string.secrets_unavailable))
                refreshStatus()
            }
            else -> {
                input.setText("")
                AiKeys.forget(this, key)
                var message = getString(R.string.keys_added, name, slot)
                if (!KeyProviders.looksValid(p, key)) message += " " + getString(R.string.keys_add_odd)
                refreshCard(card)
                refreshFeatures()
                say(message)
            }
        }
    }

    private fun confirmDelete(provider: String, slot: Int) {
        val name = KeyUi.providerName(this, provider)
        val hint = KeyVault.hint(this, provider, slot)
        AlertDialog.Builder(this)
            .setTitle(R.string.keys_delete)
            .setMessage(getString(R.string.keys_delete_confirm, name, slot, hint))
            .setPositiveButton(R.string.keys_delete) { _, _ -> deleteKey(provider, slot) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun deleteKey(provider: String, slot: Int) {
        val key = KeyVault.getSlot(this, provider, slot)
        if (KeyVault.removeSlot(this, provider, slot)) {
            AiKeys.forget(this, key)
            say(getString(R.string.keys_deleted))
        }
        for (card in cards) if (card.provider == provider) refreshCard(card)
        refreshFeatures()
    }

    private fun openSite(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (t: Throwable) {
            swallowed("KeysActivity.openSite", t)
        }
    }


    // ------------------------------------------------------------------ kalitlarni jonli sinash

    private class TestJob(val provider: String, val slot: Int, val key: String)

    @Volatile
    private var testRunning = false

    /** Tez yoki to'liq sinashni tanlash oynasi. */
    private fun chooseTest() {
        if (testRunning) {
            say(getString(R.string.keytest_busy))
            return
        }
        val items = arrayOf(getString(R.string.keytest_quick), getString(R.string.keytest_full))
        AlertDialog.Builder(this)
            .setTitle(R.string.keytest_title)
            .setItems(items) { _, which -> startTest(which == 1) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Qo'shilgan har bir kalitni telefonning o'z internetidan sinaydi ([KeyDiagnostics]) va natijani birin-ketin ko'rsatadi.
     * To'liq sinashda ovoz, rasm yaratish, audio va fayl yo'li faqat har bir xizmatning birinchi ishlaydigan kalitida tekshiriladi
     * (limit behuda sarflanmasligi uchun). Natija kalitlar ekranidagi holatga ham yoziladi.
     */
    private fun startTest(full: Boolean) {
        KeyVault.refresh(this)
        val jobs = ArrayList<TestJob>()
        for (p in KeyProviders.all) {
            val slots = KeyVault.slots(this, p)
            val keys = AiKeys.keys(this, p)
            for ((i, k) in keys.withIndex()) {
                jobs.add(TestJob(p, if (i < slots.size) slots[i] else i + 1, k))
            }
        }
        if (jobs.isEmpty()) {
            say(getString(R.string.keytest_no_keys))
            return
        }
        val out = TextView(this)
        out.textSize = 18f
        out.setPadding(dp(20), dp(12), dp(20), dp(12))
        out.text = getString(R.string.keytest_running)
        val scroll = ScrollView(this)
        scroll.addView(out)
        AlertDialog.Builder(this)
            .setTitle(R.string.keytest_title)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        testRunning = true
        Thread {
            val fullDone = HashSet<String>()
            for (job in jobs) {
                val doFull = full && !fullDone.contains(job.provider)
                var anyOk = false
                KeyDiagnostics.run(
                    job.provider, job.key, doFull, testConfig(job.provider),
                    object : KeyDiagnostics.Listener {
                        override fun onItem(item: KeyDiagnostics.Item) {
                            if (item.ok()) anyOk = true
                            syncLimits(job, item)
                            val line = lineFor(job, item)
                            runOnUiThread { appendResult(out, line) }
                        }
                    },
                )
                if (doFull && anyOk) fullDone.add(job.provider)
            }
            runOnUiThread {
                testRunning = false
                appendResult(out, getString(R.string.keytest_done))
                for (card in cards) refreshCard(card)
            }
        }.start()
    }

    /** Sinov sozlamalari: har bir xizmat uchun foydalanuvchi tanlagan model ([AiClient] ishlatadigan model bilan bir xil). */
    private fun testConfig(provider: String): KeyDiagnostics.Config {
        val c = KeyDiagnostics.Config()
        c.textModel = when (provider) {
            KeyProviders.GEMINI -> Prefs.geminiModel(this)
            KeyProviders.ANTHROPIC -> Prefs.aiModel(this)
            KeyProviders.OPENAI -> Prefs.openaiModel(this)
            KeyProviders.XAI -> Prefs.xaiModel(this)
            else -> Prefs.customModel(this)
        }
        val base = Prefs.customUrl(this).trim().trimEnd('/')
        if (base.isNotEmpty()) c.customUrl = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        return c
    }

    /** Matn sinovi natijasi kalit holatiga ham yoziladi: ishlasa to'siq olinadi, limit tugagan bo'lsa to'siq qo'yiladi. */
    private fun syncLimits(job: TestJob, item: KeyDiagnostics.Item) {
        if (item.id != KeyDiagnostics.TEXT || item.model.isEmpty()) return
        val limits = AiKeys.limits(this)
        val now = System.currentTimeMillis()
        when {
            item.ok() -> limits.clear(job.provider, job.key, item.model)
            item.status == KeyDiagnostics.LIMIT_DAY && item.retryAtMs > now ->
                limits.block(job.provider, job.key, item.model, now, item.retryAtMs, ApiVerdict.LIMIT_DAY)
            item.status == KeyDiagnostics.LIMIT_MINUTE && item.retryAtMs > now ->
                limits.block(job.provider, job.key, item.model, now, item.retryAtMs, ApiVerdict.LIMIT_MINUTE)
        }
    }

    private fun lineFor(job: TestJob, item: KeyDiagnostics.Item): String =
        getString(R.string.keytest_line, KeyUi.providerName(this, job.provider), job.slot, itemName(item.id), statusText(item))

    private fun itemName(id: String): String = when (id) {
        KeyDiagnostics.LIST -> getString(R.string.keytest_item_list)
        KeyDiagnostics.TEXT -> getString(R.string.keytest_item_text)
        KeyDiagnostics.VISION -> getString(R.string.keytest_item_vision)
        KeyDiagnostics.TTS -> getString(R.string.keytest_item_tts)
        KeyDiagnostics.IMAGE -> getString(R.string.keytest_item_image)
        KeyDiagnostics.AUDIO -> getString(R.string.keytest_item_audio)
        KeyDiagnostics.FILES -> getString(R.string.keytest_item_files)
        else -> id
    }

    private fun statusText(item: KeyDiagnostics.Item): String = when (item.status) {
        KeyDiagnostics.OK -> getString(R.string.keytest_ok)
        KeyDiagnostics.LIMIT_DAY -> getString(R.string.keytest_s_limit_day, timeOf(item.retryAtMs))
        KeyDiagnostics.LIMIT_MINUTE -> getString(R.string.keytest_s_limit_min)
        KeyDiagnostics.NO_QUOTA -> getString(R.string.keytest_s_noquota)
        KeyDiagnostics.KEY_INVALID -> getString(R.string.keytest_s_invalid)
        KeyDiagnostics.KEY_AQ -> getString(R.string.keytest_s_aq)
        KeyDiagnostics.CREDIT -> getString(R.string.keytest_s_credit)
        KeyDiagnostics.MODEL -> getString(R.string.keytest_s_model, item.model)
        KeyDiagnostics.NO_ACCESS -> getString(R.string.keytest_s_noaccess, item.model)
        KeyDiagnostics.NETWORK -> getString(R.string.keytest_s_network)
        KeyDiagnostics.SERVER -> getString(R.string.keytest_s_server, item.code)
        KeyDiagnostics.REGION -> getString(R.string.keytest_s_region)
        KeyDiagnostics.SKIPPED -> getString(R.string.keytest_s_skipped)
        else -> getString(R.string.keytest_s_other, item.code, item.detail)
    }

    private fun timeOf(ms: Long): String =
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms))

    private fun appendResult(tv: TextView, line: String) {
        if (isFinishing) return
        tv.append("\n\n" + line)
        // Ekran o'quvchi foydalanuvchi natijani darrov eshitishi uchun
        tv.announceForAccessibility(line)
    }

    // ------------------------------------------------------------------ ko'rinish yordamchilari

    private fun say(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun plainText(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 18f
        tv.setPadding(0, dp(8), 0, dp(8))
        tv.isFocusable = true
        return tv
    }

    private fun addText(text: String): TextView {
        val tv = plainText(text)
        container.addView(tv)
        return tv
    }

    private fun addHeading(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 20f
        tv.setTypeface(tv.typeface, android.graphics.Typeface.BOLD)
        tv.setPadding(0, dp(20), 0, dp(6))
        tv.isFocusable = true
        ViewCompat.setAccessibilityHeading(tv, true)
        container.addView(tv)
        return tv
    }

    private fun subHeading(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 18f
        tv.setTypeface(tv.typeface, android.graphics.Typeface.BOLD)
        tv.setPadding(0, dp(12), 0, dp(4))
        tv.isFocusable = true
        ViewCompat.setAccessibilityHeading(tv, true)
        return tv
    }

    private fun addButton(text: String, action: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.setOnClickListener { action() }
        container.addView(b)
        return b
    }
}
