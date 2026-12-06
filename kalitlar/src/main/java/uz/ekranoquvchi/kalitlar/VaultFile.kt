package uz.ekranoquvchi.kalitlar

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.util.TreeMap

/** Shifrlash qutisi. Haqiqiy ilovada Android Keystore (AES-GCM), sinovlarda oddiy dasturiy shifrlash. */
interface SecretBox {
    /** Shifrlangan matn (ochiq matn izi yo'q) yoki shifrlab bo'lmasa null. Ochiq matn zaxirasi YO'Q. */
    fun seal(plain: String): String?

    /** Ochilgan matn yoki ochib bo'lmasa null. */
    fun open(sealed: String): String?
}

/**
 * Shifrlangan kalitlar fayli. Android'ga bog'liq emas (sinash uchun oddiy JVM'da ham ishlaydi).
 *
 * Tuzilma: har bir xizmat (gemini, anthropic, openai, xai, custom) uchun 1..[MAX_SLOTS] o'rin; har bir o'rinda bitta kalit.
 * Faylda faqat shifrlangan matn turadi: "xizmat|o'rin|shifrlangan" qatorlari.
 *
 * Ikki jarayon (O'zbegim va ":barchasi") bir faylni ishlatadi:
 *  - o'qish: fayl atomik almashtiriladi, shuning uchun o'quvchi doim eski yoki yangi faylni to'liq ko'radi; o'zgarish fayl
 *    vaqti va hajmi bo'yicha bilinadi (har 0,4 soniyadan ko'p tekshirilmaydi);
 *  - yozish: fayl qulfi ostida faylni qayta o'qib (boshqa jarayon o'zgartirgan bo'lishi mumkin), o'zgartirib, vaqtinchalik
 *    faylga yozadi va nomini almashtiradi. Shuning uchun ikki jarayon bir vaqtda kalit qo'shsa ham biri ikkinchisini o'chirib yubormaydi.
 */
class VaultFile(private val dir: File, private val box: SecretBox) {

    companion object {
        const val MAX_SLOTS = 10
        const val MAX_KEY_CHARS = 512

        /** [add] natijasi: hamma o'rin band. */
        const val ADD_FULL = 0

        /** [add] natijasi: saqlab bo'lmadi (shifrlash ishlamadi, fayl yozilmadi, qulf olinmadi). */
        const val ADD_FAILED = -1

        private const val HEADER = "OZBEGIM-KALITLAR 1"
        private const val FILE = "ombor.txt"
        private const val LOCK = "ombor.lock"
        private const val STAT_EVERY_MS = 400L
        private const val LOCK_WAIT_MS = 3000L
        private const val BAD_RETRY_MS = 30_000L
        private val ID = Regex("[a-z0-9_]{1,24}")
    }

    private enum class Change { FAILED, SAME, CHANGED }

    private val file = File(dir, FILE)
    private val lockFile = File(dir, LOCK)

    // xizmat -> (o'rin -> shifrlangan matn). Faqat shu obyekt ichida, `this` qulfi ostida o'qiladi va almashtiriladi.
    private var snap: Map<String, Map<Int, String>> = emptyMap()
    private var stampTime = -1L
    private var stampSize = -1L
    private var checkedAt = 0L

    // Shifrlangan matn -> ochilgan matn (faqat xotirada). Ochib bo'lmaganlar 30 soniyadan keyin qayta sinab ko'riladi.
    private val plainCache = HashMap<String, String>()
    private val badUntil = HashMap<String, Long>()

    private fun nowMs(): Long = System.nanoTime() / 1_000_000L

    private fun valid(p: String): Boolean = ID.matches(p)

    // ------------------------------------------------------------------ o'qish

    @Synchronized
    fun get(p: String, slot: Int): String {
        if (!valid(p) || slot < 1 || slot > MAX_SLOTS) return ""
        val sealed = current()[p]?.get(slot) ?: return ""
        return openCached(sealed) ?: ""
    }

    /** Kalit bor (ochiladigan) o'rinlar raqamlari, o'sish tartibida. */
    @Synchronized
    fun slots(p: String): List<Int> {
        if (!valid(p)) return emptyList()
        val m = current()[p] ?: return emptyList()
        val out = ArrayList<Int>()
        for ((slot, sealed) in m) {
            if (openCached(sealed) != null) out.add(slot)
        }
        return out
    }

    /** Xizmatning barcha kalitlari, o'rin tartibida. */
    @Synchronized
    fun all(p: String): List<String> {
        if (!valid(p)) return emptyList()
        val m = current()[p] ?: return emptyList()
        val out = ArrayList<String>()
        for ((_, sealed) in m) {
            val plain = openCached(sealed)
            if (plain != null) out.add(plain)
        }
        return out
    }

    /** Birinchi bo'sh o'rin (1..MAX_SLOTS) yoki hammasi band bo'lsa 0. Ochib bo'lmaydigan o'rin bo'sh hisoblanadi. */
    @Synchronized
    fun freeSlot(p: String): Int {
        if (!valid(p)) return 0
        val m = current()[p]
        for (slot in 1..MAX_SLOTS) {
            val sealed = m?.get(slot)
            if (sealed == null || openCached(sealed) == null) return slot
        }
        return 0
    }

    /** Keyingi o'qishda faylni qaytadan o'qitadi (masalan, ilova ekrani ochilganda). */
    @Synchronized
    fun invalidate() {
        checkedAt = 0L
        stampTime = -1L
        stampSize = -1L
    }

    // ------------------------------------------------------------------ yozish

    /** Kalitni berilgan o'ringa yozadi (borini almashtiradi). Saqlab bo'lmasa false: ochiq matn zaxirasi yo'q. */
    fun set(p: String, slot: Int, key: String): Boolean {
        val k = key.trim()
        if (!valid(p) || slot < 1 || slot > MAX_SLOTS) return false
        if (k.isEmpty() || k.length > MAX_KEY_CHARS) return false
        return mutate { data ->
            val m = data.getOrPut(p) { TreeMap() }
            val old = m[slot]
            if (old != null && openCached(old) == k) {
                Change.SAME
            } else {
                val sealed = box.seal(k)
                if (sealed == null) {
                    Change.FAILED
                } else {
                    m[slot] = sealed
                    plainCache[sealed] = k
                    Change.CHANGED
                }
            }
        }
    }

    /** O'rinni tozalaydi. Bo'sh o'rin bo'lsa ham true. */
    fun remove(p: String, slot: Int): Boolean {
        if (!valid(p) || slot < 1 || slot > MAX_SLOTS) return false
        return mutate { data ->
            val m = data[p]
            if (m == null || m.remove(slot) == null) Change.SAME else Change.CHANGED
        }
    }

    /**
     * Kalitni birinchi bo'sh o'ringa qo'shadi. Shu kalit allaqachon bor bo'lsa, o'sha o'rin raqamini qaytaradi (takror qo'shilmaydi).
     * @return o'rin raqami (1..MAX_SLOTS), [ADD_FULL] (hamma o'rin band) yoki [ADD_FAILED]
     */
    fun add(p: String, key: String): Int {
        val k = key.trim()
        if (!valid(p) || k.isEmpty() || k.length > MAX_KEY_CHARS) return ADD_FAILED
        var result = ADD_FAILED
        val ok = mutate { data ->
            val m = data.getOrPut(p) { TreeMap() }
            var free = 0
            var same = 0
            for (slot in 1..MAX_SLOTS) {
                val sealed = m[slot]
                val plain = if (sealed == null) null else openCached(sealed)
                if (plain != null) {
                    if (plain == k) same = slot
                } else if (free == 0) {
                    free = slot
                }
            }
            if (same != 0) {
                result = same
                Change.SAME
            } else if (free == 0) {
                result = ADD_FULL
                Change.FAILED
            } else {
                val sealed = box.seal(k)
                if (sealed == null) {
                    Change.FAILED
                } else {
                    m[free] = sealed
                    plainCache[sealed] = k
                    result = free
                    Change.CHANGED
                }
            }
        }
        return if (ok) result else if (result == ADD_FULL) ADD_FULL else ADD_FAILED
    }

    /**
     * Shifrlash ishlayaptimi: sinov matnini shifrlab, qaytarib ochib ko'radi. Keystore kaliti kerak bo'lsa, yozish qulfi
     * ostida yaratiladi (ikki jarayon bir vaqtda yaratib, bir-birining kalitini almashtirib yubormasligi uchun).
     */
    fun selfTest(): Boolean {
        var ok = false
        val done = mutate {
            val sealed = box.seal("ozbegim")
            ok = sealed != null && box.open(sealed) == "ozbegim"
            Change.SAME
        }
        return done && ok
    }

    // ------------------------------------------------------------------ ichki

    /** Joriy surat. Fayl o'zgargan bo'lsa (boshqa jarayon yozgan bo'lsa) qaytadan o'qiladi. `this` qulfi ostida chaqiriladi. */
    private fun current(): Map<String, Map<Int, String>> {
        val now = nowMs()
        if (checkedAt != 0L && now - checkedAt < STAT_EVERY_MS) return snap
        checkedAt = now
        val t = try {
            file.lastModified()
        } catch (e: Throwable) {
            0L
        }
        val s = try {
            file.length()
        } catch (e: Throwable) {
            0L
        }
        if (t == stampTime && s == stampSize) return snap
        snap = try {
            load(false)
        } catch (e: Throwable) {
            // O'qib bo'lmadi (masalan, qurilma hali ochilmagan): oldingi surat qoladi, keyingi urinishda qayta o'qiladi
            checkedAt = 0L
            return snap
        }
        stampTime = t
        stampSize = s
        prune()
        return snap
    }

    private fun prune() {
        val live = HashSet<String>()
        for (m in snap.values) live.addAll(m.values)
        plainCache.keys.retainAll(live)
        badUntil.keys.retainAll(live)
    }

    private fun openCached(sealed: String): String? {
        val hit = plainCache[sealed]
        if (hit != null) return hit
        val until = badUntil[sealed]
        if (until != null && nowMs() < until) return null
        val plain = box.open(sealed)
        if (plain == null || plain.isEmpty()) {
            badUntil[sealed] = nowMs() + BAD_RETRY_MS
            return null
        }
        badUntil.remove(sealed)
        plainCache[sealed] = plain
        return plain
    }

    /**
     * Faylni o'qiydi. strict=true (yozishdan oldin) bo'lsa, o'qish xatosi istisno bo'lib chiqadi: yozish to'xtatiladi,
     * shunda vaqtinchalik xato tufayli mavjud kalitlar ustidan bo'sh fayl yozilib ketmaydi.
     */
    private fun load(strict: Boolean): TreeMap<String, TreeMap<Int, String>> {
        val out = TreeMap<String, TreeMap<Int, String>>()
        if (!file.exists()) return out
        val text = file.readText(Charsets.UTF_8)
        val lines = text.split('\n')
        if (lines[0].trim() != HEADER) {
            if (strict && text.isNotBlank()) {
                // Tanib bo'lmaydigan fayl ustidan yozishdan oldin nusxa saqlab qo'yiladi
                try {
                    file.copyTo(File(dir, FILE + ".bad"), true)
                } catch (e: Throwable) {
                    // nusxa olinmasa ham davom etadi
                }
            }
            return out
        }
        for (i in 1 until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            val parts = line.split('|')
            if (parts.size != 3) continue
            val p = parts[0]
            val slot = parts[1].toIntOrNull() ?: continue
            val sealed = parts[2]
            if (!valid(p) || slot < 1 || slot > MAX_SLOTS || sealed.isEmpty()) continue
            out.getOrPut(p) { TreeMap() }[slot] = sealed
        }
        return out
    }

    private fun write(data: TreeMap<String, TreeMap<Int, String>>): Boolean {
        val sb = StringBuilder(HEADER).append('\n')
        for ((p, m) in data) {
            for ((slot, sealed) in m) {
                sb.append(p).append('|').append(slot).append('|').append(sealed).append('\n')
            }
        }
        val tmp = File(dir, FILE + ".tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(sb.toString().toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                tmp.delete()
                return false
            }
        } catch (e: Throwable) {
            try {
                tmp.delete()
            } catch (e2: Throwable) {
                // e'tiborsiz
            }
            return false
        }
        // Boshqa jarayon shu orada yozgan bo'lishi mumkin: o'z suratimiz o'rniga fayl qaytadan o'qiladi
        checkedAt = 0L
        stampTime = -1L
        stampSize = -1L
        return true
    }

    /** O'qib-o'zgartirib-yozish: bir jarayon ichida `this` qulfi, jarayonlar orasida fayl qulfi ostida. */
    @Synchronized
    private fun mutate(change: (TreeMap<String, TreeMap<Int, String>>) -> Change): Boolean {
        try {
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return false
            var ok = false
            val locked = withFileLock {
                val data = load(true)
                ok = when (change(data)) {
                    Change.FAILED -> false
                    Change.SAME -> true
                    Change.CHANGED -> {
                        // Bo'sh qolgan xizmatlar faylga yozilmaydi
                        data.entries.removeAll { it.value.isEmpty() }
                        write(data)
                    }
                }
            }
            return locked && ok
        } catch (e: Throwable) {
            return false
        }
    }

    private fun withFileLock(block: () -> Unit): Boolean {
        RandomAccessFile(lockFile, "rw").use { raf ->
            val lock = acquire(raf.channel) ?: return false
            try {
                block()
            } finally {
                try {
                    lock.release()
                } catch (e: Throwable) {
                    // fayl yopilganda qulf o'zi bo'shaydi
                }
            }
            return true
        }
    }

    private fun acquire(channel: FileChannel): FileLock? {
        val deadline = System.nanoTime() + LOCK_WAIT_MS * 1_000_000L
        while (true) {
            try {
                val lock = channel.tryLock()
                if (lock != null) return lock
            } catch (e: OverlappingFileLockException) {
                // shu jarayondagi boshqa oqim ushlab turibdi: kutamiz
            }
            if (System.nanoTime() > deadline) return null
            try {
                Thread.sleep(15L)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
    }
}
