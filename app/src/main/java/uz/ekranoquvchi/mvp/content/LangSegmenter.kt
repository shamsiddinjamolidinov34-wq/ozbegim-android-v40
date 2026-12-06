package uz.ekranoquvchi.mvp.content

/**
 * Matnni tillar bo'yicha bo'laklarga ajratadi: o'zbekcha, ruscha va inglizcha (v35, "Tilni avtomatik aniqlash").
 * Maqsad: har bir matn (yoki matn ichidagi so'z) o'z tilidagi ovoz paketida o'qilsin: ruscha so'zlarni ruscha, inglizcha
 * so'zlarni inglizcha, o'zbekcha so'zlarni o'zbekcha ovoz. Tarmoqsiz, Android'siz: oddiy JVM'da sinaladi.
 *
 * Qoidalar (xato qilish ehtimoli bor, shuning uchun ehtiyotkor: shubhali matn o'z holicha, eski yo'l bilan o'qiladi):
 *  1. Har so'z yozuvi bo'yicha nomzodlarga ega: lotin - o'zbekcha yoki inglizcha, kirill - o'zbekcha yoki ruscha.
 *  2. Dalil: o'zbekcha harflar (o' g' q, ў қ ғ ҳ), ruscha harflar (ы щ ь), ro'yxatdagi so'zlar, qo'shimchalar, inglizcha
 *     harf birikmalari (th, ck, w, c...). Dalilsiz so'z "noma'lum" bo'ladi.
 *  3. Matnning asosiy tili: tayanch til (odatda o'zbekcha), faqat boshqa til dalil jihatidan [MARGIN] ball ustun bo'lsa
 *     almashadi. Noma'lum so'zlar asosiy tilga qo'shiladi.
 *  4. Asosiy tildan boshqa tilning aniq (kamida [OVERRIDE_MIN] ball) so'zi o'z tilida o'qiladi.
 *  5. Raqam o'zidan keyingi so'zning tiliga o'tadi (\"5 ta\", \"5 minutes\"); tinish belgilari oldingi so'zniki.
 *  6. Fayl nomi, havola, pochta (a.b, @, /, _) so'zlari tilga ega emas.
 *  7. Ovozi yo'q til (ovoz paketi yuklanmagan) bo'lagi asosiy tilga qo'shiladi: eski yo'l (til ko'prigi) bilan o'qiladi.
 * Dalil umuman bo'lmasa (raqamlar, nomlar, bitta harf) bo'sh ro'yxat qaytadi: chaqiruvchi eski yo'l bilan o'qiydi.
 */
object LangSegmenter {
    const val UZ = "uz"
    const val RU = "ru"
    const val EN = "en"

    /** Bir tildagi matn bo'lagi. lang == null: til belgilanmagan (ovozi yo'q til), eski yo'l bilan o'qiladi. */
    class Seg(val lang: String?, val text: String)

    private const val OTHER = 0
    private const val LAT = 1
    private const val CYR = 2
    private const val TECH = 3

    private const val K_GAP = 0
    private const val K_WORD = 1
    private const val K_TECH = 2

    /** Boshqa til asosiy til bo'lishi uchun asosiy tilga nisbatan ustun bo'lishi kerak bo'lgan ball. */
    private const val MARGIN = 3

    /** Asosiy tildan farqli so'z o'z tilida o'qilishi uchun kerakli ball. */
    private const val OVERRIDE_MIN = 2

    private const val UZ_ONLY_CYR = "\u045E\u049B\u0493\u04B3" // ў қ ғ ҳ
    private const val RU_ONLY_CYR = "\u044B\u0449\u044C"       // ы щ ь
    private const val APOSTROPHES = "\u02BB\u02BC\u2018\u2019\u0060\u00B4\u2032\u2035\u02B9"
    private const val NUM_OPENERS = "([+-\u20AC#\u2116~\u2248\u0024"

    private val UZ_LAT_SUFFIX = arrayOf(
        "larni", "lardan", "larga", "laridan", "lari", "lar", "ning", "dagi", "ligi", "chilik", "miz", "ingiz",
        "dim", "dik", "ldi", "ndi", "rdi", "gan", "yotgan", "ayotgan", "moqda", "moq", "roq",
    )
    private val UZ_LAT_END2 = arrayOf("ga", "ni", "da", "di")
    private val EN_GUARD = arrayOf("th", "ck", "ou", "ea", "oo", "ee", "ght", "ph", "w")
    private val EN_CUE_PARTS = arrayOf("th", "wh", "ph", "ck", "ee", "oo", "ou", "ea", "tion", "ght", "sion")
    private val RU_SUF = arrayOf(
        "\u043E\u0433\u043E", "\u0435\u043C\u0443", "\u043E\u043C\u0443", "\u0430\u043C\u0438", "\u044B\u043C\u0438",
        "\u0430\u0442\u044C", "\u044F\u0442\u044C", "\u0438\u0442\u044C", "\u0435\u0442\u044C", "\u043D\u0438\u0435",
        "\u043D\u0438\u044F", "\u043E\u0441\u0442\u044C", "\u0441\u043A\u0438\u0439", "\u0441\u043A\u0430\u044F",
        "\u0441\u043A\u043E\u0435", "\u0441\u043A\u0438\u0435", "\u043D\u043E\u0439", "\u043D\u0430\u044F",
        "\u043D\u044B\u0435", "\u043D\u044B\u0445", "\u0430\u044E\u0442", "\u0443\u0435\u0442", "\u0430\u0435\u0442",
        "\u0435\u0448\u044C", "\u0435\u0442\u0435", "\u0438\u0442\u0435", "\u0438\u043B\u0430", "\u0438\u043B\u0438",
        "\u0430\u043B\u043E", "\u0435\u043B\u0438", "\u0442\u044C\u0441\u044F", "\u0442\u0441\u044F",
    )
    private val UZ_SUF_CYR = arrayOf(
        "\u043B\u0430\u0440", "\u043D\u0438\u043D\u0433", "\u0434\u0430\u043D", "\u043B\u0438\u043A", "\u043C\u0438\u0437",
        "\u0441\u0438\u0437", "\u043B\u0430\u0440\u043D\u0438", "\u043B\u0430\u0440\u0433\u0430", "\u043B\u0430\u0440\u0438",
    )

    private val SPACES = Regex("\\s+")
    private val CHUNK = Regex("\\S+")
    private val TECH_RE = Regex("[@_/\\\\]|://|[\\p{L}\\p{N}_]\\.[\\p{L}\\p{N}_]")

    private fun words(s: String): Set<String> = s.split(SPACES).filter { it.isNotEmpty() }.toHashSet()

    /** O'zbekcha lotin so'zlari (ko'p uchraydigan): har biri o'zbekcha foydasiga 2 ball. */
    private val UZ_LAT: Set<String> = words(
        """
        adolat agar aka alaykum ammo ana assalomu avtobus aytdi aytmoq bahor batareya baxt bekor belgilangan
        berdi bermoq besh bilan bildi bildirishnoma bildirishnomalar bilmoq bir birinchi biz bizning bo'ldi
        bo'lmaydi bo'lmoq bo'lsa bo'pti bo'yicha bola bolalar bor bordi bormoq bosh boshlash bozor bu bugun
        bunday chiqish chunki daqiqa dars darslar davlat davom do'kon do'st do'stlar dollar dori dorixona ekran
        emas endi ertaga ertalab eski etish familiyasi fayl fayllar foydalanuvchi guruh guruhlar ha hafta ham
        haqida haqiqat hisob hozir hujjat hukumat ichida ikki ikkinchi ilova ilovalar iltimos inson ish ishda
        ishlayapti ismi javob javobi joylash juda kam kanal kanallar kasalxona katta kecha 
        kechirasiz kechqurun keldi kelmoq kelyapti kerak kerakmi ketdi ketmoq ketyapti keyin keyingi kichik kim
        kirish kitob kitoblar ko'cha ko'chirish ko'p ko'rdi ko'rmoq kontaktlar kuch kun kuz lekin ma'lumot
        maktab mana manzil manzili mashina matn mayli mazkur mehr men mening million ming muhabbat mumkin musiqa
        narx narxi necha nechanchi nechta nega nima nomer nomerlar nomi nusxa o'chirilgan o'chirish o'n o'qidi
        o'qildi o'qilgan o'qilmagan o'qimoq o'quvchi o'zbek o'zbekcha ochish odam odamlar oldi oldin oldinga
        oldingi olib olmoq olti ona opa oqshom orqaga orqali ota ovoz oy papka parol pastdagi poyezd profil pul
        qachon qalaysiz qanaqa qancha qanday qayerda qaysi qidirish qidiruv qildi qilindi qilish qilmoq qilyapti
        qish qishloq qo'ng'iroq qo'ng'iroqlar qo'shish qurilma qurilmalar quyidagi rahmat raqam raqami rasm
        rasmlar ro'yxat sahifa sakkiz salom salomatlik samolyot sana saqlash savdo savol savollar sen sening
        sevgi sevimli sevimlilar shahar shahri shifokor shu shunday singil siz sizning so'm so'z so'zlar soat
        sog'liq soniya sozlama sozlamalar sozlash talaba tanlangan tanlash tarmoq tasdiqlash tashlash telefon
        tezkor tibbiyot til tillar tinchlik to'qqiz to'rt tong tugatish tugma tuman tun turdi tushlik uch
        uchinchi uchrashamiz uchrashuv uchun uka ulangan ulanish ular ularning ulashish uning universitet urush
        ushbu uy uyda va vaqt viloyat xabar xabarlar xalq xayr xo'p xotira xursandchilik yangi
        yangilanish yangilash yangilik yangiliklar yaxshi yaxshilik yaxshimisiz yetti yil yo'l yo'q yoki yomon
        yomonlik yopish yoqilgan yoqish yordam yorqinlik yoz yozdi yozmoq yuborildi yuboring yuborish yuklab
        yuklandi yuklangan yuklash yuqoridagi yuz
        """,
    )

    /** O'zbekcha kirill so'zlari: lotin ro'yxatdan o'zbek yozuvi qoidalari bilan hosil qilinadi, ustiga qo'lda qo'shilganlari. */
    private val UZ_CYR: Set<String> = HashSet<String>().also { set ->
        for (w in UZ_LAT) set.add(UzScripts.latinToCyrillic(w))
        set.addAll(
            words(
                """
                агар аммо ана биз билан болалар бор бу бугун ва дарс дўст жуда илтимос ичида кам катта кейин керак кеча
                ким китоб кичик лекин мактаб мана матн мен мумкин нега нима одам олдин орқали рахмат рақам раҳмат салом
                саҳифа сен сиз сўз сўзлар улар учун хабар хабарлар хайр чунки шу эмас энди эртага эски янги яхши ёки
                ёмон ҳам ҳозир
                """,
            ),
        )
    }

    /** Inglizcha so'zlar (o'zbekcha so'z bilan bir xil yoziladiganlari chiqarib tashlangan). Har biri 2 ball. */
    private val EN_STRONG: Set<String> = words(
        """
        about accept account actually add after again ago airplane alarm allow almost alone already also always
        and another any anyone anything archive are around ask attachment attachments back battery because
        become been before being best better between big block brightness but button buy calculator calendar
        call calls came camera can cancel channel channels clear clock close come comment comments compose
        conditions contacts continue could dark data date day decline delete deny did different disable disabled
        display documents does done download downloads drafts during each early edit enable enabled end enough
        error evening every everyone everything exactly explore false favorites feed few file files find first
        folder follow followers following for forward found free friend friends from full gallery gave get give
        going good got grant group groups had has have hello help her here hi hide high him his home hot hour
        hours how image inbox install into invite invited item items its joined just know language last late
        learn left less let light like likes list listen little live loading location log login long look
        looking looks love low made make many maps may maybe message messages might minute minutes mobile mode
        month more morning most much music must mute name need network never new news next night not notes
        nothing notification notifications now off often old one only open other our out outbox over page
        password pause pay people perhaps permission permissions photo photos pictures play please policy post
        posts previous privacy profile put read real really recent reply replying report request requests reset
        restart right ringtone roaming run same save say screen search second seconds see select selected send
        sent settings share she short should show sign skip small some someone something sometimes soon sound
        spam still stopwatch storage stories story subject such take tap tell terms text than thank thanks that
        the their them theme then there they third this through time timer today together told tomorrow took
        trash true try turn two typing under uninstall unmute unpin unread update updates use used username
        using version very vibration videos view views voice volume want was watch way weather week welcome were
        what when where which who why will with within without world worse worst would wrong year yes yesterday
        you your
        """,
    ) - UZ_LAT

    /** Qisqa inglizcha so'zlar: har biri 1 ball (yolg'iz o'zi tilni o'zgartira olmaydi). */
    private val EN_WEAK: Set<String> = words("am an as at be by he if is me my of or so to up us we") - UZ_LAT

    /** Ruscha so'zlar: har biri 2 ball. */
    private val RU_STRONG: Set<String> = words(
        """
        абонент адрес аккаунт баланс батарея без больше будет будильник были было быть вас ваш ваша вечер
        вибрация видеть включено включить вода восемь вот вперед вперёд время все всегда вход входящие входящий
        вчера вы выбрано выбрать вызов выключено выключить выход галерея где главная говорит город громкость
        далее дата два две девять делать день десять для добавить доброе добрый документы должен дом домой
        дорога доставка друг друзья думаю его если есть еще ещё её ждать жизнь жить за завтра загрузка загрузки
        заказ закончить закрыть заметки запретить зачем звонки звонок звук здесь здравствуйте знаю играть идти
        из избранное изменить изображение или имя иногда исходящий их как какая какие какое какой календарь
        калькулятор камера картинки карты кнопка когда контакты корзина кто купить логин любить любовь люди
        магазин машина между меньше меня местоположение мир мне могу можно мои мой молоко моя моё мы набрать над
        надо назад найти написать нас настройки начать наш наша недавние нельзя нет никогда них но новое новости
        новые новый номер ночь нужно один одна одно он она они оператор оплата оплатить опять от ответить
        открыть отмена отправить отправленные оттуда очень ошибка память папка пароль перед переслать писать
        платить плохо повторить погода под поделиться пожалуйста поиск пойти пока показать помочь помощь
        понимать пополнить после потом почему почта при привет про продать продолжить пропустить пропущенный
        профиль пять работа работать разрешение разрешения разрешить редко свидания свой своя сделать сегодня
        сейчас секундомер семь сеть сказал сказала скидка скрыть слушать смотреть снова создать сообщение
        сообщения сохранить спам спасибо список сто страна страница сюда таймер так также там твой твоя тебя
        текст телефон телефона теперь товар тогда того тоже только три туда тут ты тысяча удалить уже утро файл
        файлы хлеб хорошо хочешь хочу цена часто часы чем через черновики четыре читать что шесть школа экран
        элемент эта эти это этого этот язык яркость
        """,
    )

    /** Qisqa ruscha so'zlar: har biri 1 ball. */
    private val RU_WEAK: Set<String> = words("а бы в да же и к на не о по с то у я")


    private class Tok(var kind: Int, val text: String, val start: Int)

    /** Bir so'zning bahosi: lang - aniq til (yoki null), strength - ball, script - yozuv, weak - zaif (1 ball) dalil tili. */
    private class Vote(val lang: String?, val strength: Int, val script: Int, val weak: String?)

    // ------------------------------------------------------------------ ochiq funksiya

    /**
     * Matnni tillar bo'yicha bo'laklarga ajratadi. Bo'laklarni ketma-ket qo'shsangiz, aynan asl matn chiqadi.
     *
     * @param base tayanch (asosiy) til: "uz", "ru" yoki "en"; boshqa qiymat yoki null bo'lsa o'zbekcha deb olinadi
     * @param usable shu tilda ovoz bormi (ovoz paketi yuklanganmi); yo'q bo'lsa bo'lak asosiy tilga qo'shiladi
     * @return bo'laklar; dalil umuman yo'q bo'lsa (raqamlar, nomlar) bo'sh ro'yxat
     */
    fun split(text: String, base: String?, usable: (String) -> Boolean): List<Seg> {
        if (text.isBlank()) return emptyList()
        val toks = tokenize(text)
        val n = toks.size
        val votes = arrayOfNulls<Vote>(n)
        val tot = IntArray(3)
        var evidence = false
        for (i in 0 until n) {
            val t = toks[i]
            if (t.kind == K_GAP) continue
            if (t.kind == K_TECH) {
                votes[i] = Vote(null, 0, TECH, null)
                continue
            }
            val w = lower(t.text)
            val v: Vote = when (wordScript(w)) {
                LAT -> {
                    val s = scoreLatin(w)
                    val uz = s.first
                    val en = s.second
                    if (uz > en) {
                        tot[0] += uz - en
                        Vote(UZ, uz - en, LAT, null)
                    } else if (en - uz >= 2) {
                        tot[2] += en - uz
                        Vote(EN, en - uz, LAT, null)
                    } else if (en > uz) {
                        tot[2] += en - uz
                        Vote(null, 0, LAT, EN)
                    } else {
                        Vote(null, 0, LAT, null)
                    }
                }
                CYR -> {
                    val s = scoreCyr(w)
                    val uz = s.first
                    val ru = s.second
                    if (uz > ru) {
                        tot[0] += uz - ru
                        Vote(UZ, uz - ru, CYR, null)
                    } else if (ru - uz >= 2) {
                        tot[1] += ru - uz
                        Vote(RU, ru - uz, CYR, null)
                    } else if (ru > uz) {
                        tot[1] += ru - uz
                        Vote(null, 0, CYR, RU)
                    } else {
                        Vote(null, 0, CYR, null)
                    }
                }
                else -> Vote(null, 0, OTHER, null)
            }
            if (v.lang != null || v.weak != null) evidence = true
            votes[i] = v
        }
        if (!evidence) return emptyList()

        // Matnning asosiy tili: tayanch til, faqat boshqa til MARGIN ball ustun bo'lsa almashadi
        val b: String = base ?: ""
        val d0: String = if (b == UZ || b == RU || b == EN) b else UZ
        var d: String = d0
        var bestV = tot[idx(d0)]
        for (l in arrayOf(UZ, RU, EN)) {
            if (l == d0) continue
            val v = tot[idx(l)]
            if (v - tot[idx(d0)] >= MARGIN && v > bestV) {
                d = l
                bestV = v
            }
        }

        // Aniq dalilli so'zlar
        val lang = arrayOfNulls<String>(n)
        for (i in 0 until n) {
            val v = votes[i] ?: continue
            val l = v.lang ?: continue
            lang[i] = if (l == d) {
                l
            } else if (l == UZ) {
                if (v.strength >= 2) UZ else if (compatible(d, v.script)) d else UZ
            } else {
                if (v.strength >= OVERRIDE_MIN) l else if (compatible(d, v.script)) d else l
            }
        }

        // Zaif dalilli so'z o'sha tildagi qo'shnisiga qo'shiladi ("See you later" kabi iboralar bo'linib ketmasligi uchun)
        var passes = 0
        var changed = true
        while (changed && passes < 12) {
            changed = false
            passes++
            for (i in 0 until n) {
                val v = votes[i] ?: continue
                val wl = v.weak ?: continue
                if (lang[i] != null) continue
                val left = prevWord(votes, i)
                val right = nextWord(votes, i)
                if ((left >= 0 && lang[left] == wl) || (right >= 0 && lang[right] == wl)) {
                    lang[i] = wl
                    changed = true
                }
            }
        }

        // Noma'lum so'zlar asosiy tilga (yozuvi mos bo'lsa)
        for (i in 0 until n) {
            val v = votes[i] ?: continue
            if (lang[i] != null) continue
            if (compatible(d, v.script)) lang[i] = d
        }
        // Yozuvi asosiy tilga mos kelmaydiganlar: eng yaqin mos qo'shni, bo'lmasa yozuvning standart tili
        for (i in 0 until n) {
            val v = votes[i] ?: continue
            if (lang[i] != null) continue
            var cand: String? = null
            var j = i - 1
            while (j >= 0 && cand == null) {
                val lj = lang[j]
                if (votes[j] != null && lj != null && compatible(lj, v.script)) cand = lj
                j--
            }
            j = i + 1
            while (j < n && cand == null) {
                val lj = lang[j]
                if (votes[j] != null && lj != null && compatible(lj, v.script)) cand = lj
                j++
            }
            lang[i] = cand ?: (if (compatible(d, v.script)) d else if (v.script == LAT) UZ else if (v.script == CYR) RU else d)
        }

        // Matnni qayta yig'ish: tinish belgilari oldingi so'zga, raqamlar keyingi so'zga
        val langs = ArrayList<String?>()
        val texts = ArrayList<StringBuilder>()
        for (i in 0 until n) {
            val t = toks[i]
            if (t.kind != K_GAP) {
                addPiece(langs, texts, lang[i], t.text)
                continue
            }
            val pi = prevWord(votes, i)
            val ni = nextWord(votes, i)
            val prev: String? = if (pi >= 0) lang[pi] else null
            val next: String? = if (ni >= 0) lang[ni] else null
            val cut = numberStart(t.text)
            if (cut >= 0 && next != null) {
                addPiece(langs, texts, prev ?: next, t.text.substring(0, cut))
                addPiece(langs, texts, next, t.text.substring(cut))
            } else {
                addPiece(langs, texts, prev ?: next, t.text)
            }
        }

        // Ovozi yo'q til asosiy tilga qo'shiladi (asosiy tilning ovozi ham yo'q bo'lsa, til belgilanmaydi)
        val known = HashMap<String, Boolean>()
        val fallback: String? = if (can(known, usable, d)) d else null
        val res = ArrayList<Seg>()
        var curLang: String? = null
        var cur: StringBuilder? = null
        for (k in langs.indices) {
            var l = langs[k]
            if (l != null && !can(known, usable, l)) l = fallback
            val sb = cur
            if (sb != null && curLang == l) {
                sb.append(texts[k].toString())
            } else {
                if (sb != null) res.add(Seg(curLang, sb.toString()))
                curLang = l
                cur = StringBuilder(texts[k].toString())
            }
        }
        val last = cur
        if (last != null) res.add(Seg(curLang, last.toString()))
        return res
    }

    // ------------------------------------------------------------------ yordamchi funksiyalar

    private fun can(memo: HashMap<String, Boolean>, usable: (String) -> Boolean, l: String): Boolean {
        val c = memo[l]
        if (c != null) return c
        val r = try {
            usable(l)
        } catch (_: Throwable) {
            false
        }
        memo[l] = r
        return r
    }

    private fun addPiece(langs: ArrayList<String?>, texts: ArrayList<StringBuilder>, l: String?, s: String) {
        if (s.isEmpty()) return
        val last = langs.size - 1
        if (last >= 0 && langs[last] == l) {
            texts[last].append(s)
        } else {
            langs.add(l)
            texts.add(StringBuilder(s))
        }
    }

    private fun idx(l: String): Int = when (l) {
        UZ -> 0
        RU -> 1
        else -> 2
    }

    /** Til shu yozuvdagi so'zga nomzod bo'la oladimi: lotin - o'zbekcha yoki inglizcha, kirill - o'zbekcha yoki ruscha. */
    private fun compatible(l: String, script: Int): Boolean = when (script) {
        LAT -> l == UZ || l == EN
        CYR -> l == UZ || l == RU
        else -> true
    }

    private fun prevWord(votes: Array<Vote?>, i: Int): Int {
        var j = i - 1
        while (j >= 0) {
            if (votes[j] != null) return j
            j--
        }
        return -1
    }

    private fun nextWord(votes: Array<Vote?>, i: Int): Int {
        var j = i + 1
        while (j < votes.size) {
            if (votes[j] != null) return j
            j++
        }
        return -1
    }

    /** Oraliqdagi (so'zlar orasidagi) belgilarda raqam boshlanadigan joy (ochuvchi belgilar bilan: "(3", "+99"); yo'q bo'lsa -1. */
    private fun numberStart(s: String): Int {
        var i = 0
        while (i < s.length && !s[i].isDigit()) i++
        if (i >= s.length) return -1
        var j = i
        while (j > 0 && NUM_OPENERS.indexOf(s[j - 1]) >= 0) j--
        return j
    }

    private fun isApostrophe(c: Char): Boolean = c == '\'' || APOSTROPHES.indexOf(c) >= 0

    /** Apostrof variantlari bitta ko'rinishga keltiriladi, kichik harfga o'tkaziladi. */
    private fun lower(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (APOSTROPHES.indexOf(c) >= 0) '\'' else c)
        return sb.toString().lowercase()
    }

    private fun tokenize(text: String): List<Tok> {
        val toks = ArrayList<Tok>()
        val n = text.length
        var i = 0
        while (i < n) {
            if (text[i].isLetter()) {
                var j = i + 1
                while (j < n) {
                    val cj = text[j]
                    if (cj.isLetter()) {
                        j++
                        continue
                    }
                    if (isApostrophe(cj) && j + 1 < n && text[j + 1].isLetter()) {
                        j++
                        continue
                    }
                    break
                }
                toks.add(Tok(K_WORD, text.substring(i, j), i))
                i = j
            } else {
                var j = i + 1
                while (j < n && !text[j].isLetter()) j++
                toks.add(Tok(K_GAP, text.substring(i, j), i))
                i = j
            }
        }
        if (TECH_RE.containsMatchIn(text)) markTechnical(text, toks)
        return toks
    }

    /** Fayl nomi, havola, pochta va shunga o'xshash bo'laklardagi so'zlar tilga ega emas (masalan, "report.pdf"). */
    private fun markTechnical(text: String, toks: List<Tok>) {
        var ti = 0
        for (m in CHUNK.findAll(text)) {
            val from = m.range.first
            val to = m.range.last + 1
            while (ti < toks.size && toks[ti].start < from) ti++
            if (!TECH_RE.containsMatchIn(m.value)) continue
            var k = ti
            while (k < toks.size && toks[k].start < to) {
                val t = toks[k]
                if (t.kind == K_WORD && t.start + t.text.length <= to) t.kind = K_TECH
                k++
            }
        }
    }

    /** OTHER: boshqa yoki aralash yozuv; LAT: lotin; CYR: kirill. */
    private fun wordScript(w: String): Int {
        var lat = 0
        var cyr = 0
        for (c in w) {
            if (!c.isLetter()) continue
            when (Character.UnicodeScript.of(c.code)) {
                Character.UnicodeScript.LATIN -> lat++
                Character.UnicodeScript.CYRILLIC -> cyr++
                else -> return OTHER
            }
        }
        return if (lat > 0 && cyr == 0) LAT else if (cyr > 0 && lat == 0) CYR else OTHER
    }

    private fun endsWithAny(w: String, ends: Array<String>): Boolean {
        for (e in ends) if (w.endsWith(e)) return true
        return false
    }

    private fun containsAny(w: String, parts: Array<String>): Boolean {
        for (p in parts) if (w.contains(p)) return true
        return false
    }

    /** O'zbek lotin imlosining ishonchli belgilari: o' / g' va "q" harfi (inglizcha "qu" emas). */
    private fun uzLatinCue(w: String): Boolean {
        if (w.contains("o'") || w.contains("g'")) return true
        val q = w.indexOf('q')
        return q >= 0 && (q == w.length - 1 || w[q + 1] != 'u')
    }

    /** Yangi lotin harflari (ş ç ö ğ): o'zbek yangi alifbosining belgisi. */
    private fun hasNewLatin(w: String): Boolean {
        for (c in w) if ("\u015F\u0219\u00E7\u00F6\u011F".indexOf(c) >= 0) return true
        return false
    }

    /** "c" harfi "h" siz kelgan (inglizcha: code, music); o'zbek lotinida "c" faqat "ch" ichida. */
    private fun hasCNotCh(w: String): Boolean {
        var i = w.indexOf('c')
        while (i >= 0) {
            if (i + 1 >= w.length || w[i + 1] != 'h') return true
            i = w.indexOf('c', i + 1)
        }
        return false
    }

    /** Lotin so'zning (o'zbekcha ball, inglizcha ball) bahosi. */
    private fun scoreLatin(w: String): Pair<Int, Int> {
        var uz = 0
        var en = 0
        if (uzLatinCue(w)) uz += 3
        if (hasNewLatin(w)) uz += 3
        if (UZ_LAT.contains(w)) uz += 2
        if (w.length >= 5) {
            if (endsWithAny(w, UZ_LAT_SUFFIX)) {
                uz += 1
            } else if (endsWithAny(w, UZ_LAT_END2) && !containsAny(w, EN_GUARD)) {
                uz += 1
            }
        }
        if (EN_STRONG.contains(w)) {
            en += 2
        } else if (EN_WEAK.contains(w)) {
            en += 1
        }
        if (en == 0 && w.length >= 4) {
            var cues = 0
            if (w.indexOf('w') >= 0) cues++
            if (hasCNotCh(w)) cues++
            if (containsAny(w, EN_CUE_PARTS)) cues++
            if (w.length >= 5 && w.endsWith("ing") && !w.endsWith("ning")) cues++
            if (w.length >= 5 && (w.endsWith("ed") || w.endsWith("ly") || w.endsWith("er"))) cues++
            if (cues >= 2) {
                en += 2
            } else if (cues == 1 && uz == 0) {
                en += 1
            }
        }
        return Pair(uz, en)
    }

    /** Kirill so'zning (o'zbekcha ball, ruscha ball) bahosi. */
    private fun scoreCyr(w: String): Pair<Int, Int> {
        var uz = 0
        var ru = 0
        if (w.any { UZ_ONLY_CYR.indexOf(it) >= 0 }) uz += 3
        if (w.any { RU_ONLY_CYR.indexOf(it) >= 0 }) ru += 3
        if (UZ_CYR.contains(w)) uz += 2
        if (RU_STRONG.contains(w)) {
            ru += 2
        } else if (RU_WEAK.contains(w)) {
            ru += 1
        }
        if (w.length >= 5) {
            if (endsWithAny(w, RU_SUF)) ru += 1
            if (endsWithAny(w, UZ_SUF_CYR) && ru == 0) uz += 1
        }
        return Pair(uz, ru)
    }
}
