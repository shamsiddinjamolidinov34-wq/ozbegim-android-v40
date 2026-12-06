package uz.barchasibittada

object T {
    const val SYSTEM_PROMPT = "Sen o'zbek tilida gaplashadigan yordamchisan. Javoblaring aniq va sodda bo'lsin. " +
        "Ekran o'quvchi bilan o'qilishini yodda tut: jadval, murakkab belgilar va ortiqcha bezaklardan foydalanma. " +
        "Savol bergan odamning tilida javob ber."

    /** Qisqa javob: eng ko'pi 2000 belgi. Model belgini aniq sanamaydi, shuning uchun maqsad biroz past (1700) qo'yiladi. */
    const val LEN_SHORT = "Javobni QISQA yoz: hammasi bo'lib ko'pi bilan 1700 belgi (taxminan 250 so'z), hech qachon 2000 belgidan oshirma. " +
        "Faqat savolga tegishli eng muhim fikrlarni ayt; kirish so'zlari, takror va ortiqcha izohlarni qo'shma."

    /** Batafsil javob: kamida 4000 belgi. Maqsad biroz yuqori (4500) qo'yiladi. */
    const val LEN_LONG = "Javobni BATAFSIL yoz: kamida 4500 belgi (taxminan 700 so'z), hech qachon 4000 belgidan qisqa bo'lmasin. " +
        "Savol nima haqida bo'lsa, o'sha narsani har tomonlama, keng va chuqur yorit: sababi, tafsiloti, tarixi, misollari va xulosasi bilan. " +
        "Faktlarni sanab qo'yish bilan cheklanma. Savoldan chetga chiqma: faqat savolga tegishli mazmunni yoz."

    /** Batafsil javob juda qisqa chiqqanda modelga beriladigan ikkinchi so'rov. */
    const val EXPAND = "Bu javob juda qisqa chiqdi. Shu mavzuni yanada batafsil yoritib, javobni to'liq qayta yoz: kamida 4500 belgi bo'lsin. " +
        "Oldingi javobdagi ma'lumotni saqla, uni chuqurlashtir va yangi tafsilotlar qo'sh. Faqat savolga tegishli bo'lsin."

    const val SEARCH_HINT = "Internetdan topilgan eng yangi ma'lumotga tayan va manbalarni hisobga ol."

    const val NO_KEY = "Hali birorta API kaliti qo'shilmagan. Sozlamalar bo'limida Gemini, Claude, ChatGPT yoki Grok " +
        "kalitini qo'shing. Kalitsiz ham ishlaydigan narsalar: hujjatlarni o'qish, lotin va kirill almashtirish."

    const val BOT_MAIN = "UzNaKo_bot"
    const val BOT_SECOND = "Girgittonei_bot"

    const val BOTS_TITLE = "Ilovaning Telegram botlari"
    const val BOTS_TEXT = "Bu ilovadagi imkoniyatlar Telegram botlarida ham mavjud. Botlarga havolalar:"

    const val HELP = "barchasibittada — o'zbek tilida ishlaydigan yordamchi. U savolga javob beradi, rasm, hujjat, audio va " +
        "videoni tushunadi, matnni ovozga aylantiradi, kitob yozadi va ko'proq.\n\n" +
        "SUHBAT\n" +
        "Suhbat bo'limida savolingizni yozing yoki mikrofon tugmasini bosib ovozli savol bering. " +
        "Savol yuborilganda ilova javob turini so'raydi: «Qisqa» (eng ko'pi 2000 belgi) yoki «Batafsil» (kamida 4000 belgi). " +
        "4096 belgidan uzun matn (masalan, audio yoki video matni) suhbatga to'liq tashlanmaydi, TXT fayl sifatida beriladi: " +
        "uni ochish, ulashish, saqlash yoki xabarda qismlab o'qish mumkin. " +
        "«Biriktirish» tugmasi bilan rasm, PDF, Word, kitob, audio yoki video fayl yuboring — ilova nima qilishni so'raydi. " +
        "Xabar tagidagi «Amallar» tugmasi orqali javobni o'qib berish, nusxa olish, ulashish, lotin yoki kirillga o'girish, tarjima va imlo tuzatish mumkin.\n\n" +
        "TABIIY BUYRUQLAR\n" +
        "Matn ichida shunday yozsangiz ham bo'ladi: «Salom dunyo, o'qib ber», «lotinga o'gir: <matn>», «ruschaga o'gir: <matn>», " +
        "«imlosini to'g'irla: <matn>», «Ona tili haqida 10 sahifali maqola yoz».\n\n" +
        "ASBOBLAR\n" +
        "Savol tuzish, konspekt, sodda tushuntirish, tarjima, test (interaktiv), maqola yozish, matn tahriri (imlo), " +
        "lotin va kirill almashtirish, rasm yaratish, kitob (sahifalarni kameradan o'qish) va matnni audiokitobga aylantirish.\n\n" +
        "OVOZ\n" +
        "Ovoz bo'limida audiolashtirish ishlari ko'rinadi: matn yoki kitob (skanerlangan PDF ham) Gemini ovozi bilan o'zbekcha audioga aylantiriladi. " +
        "Skanerlangan sahifalar AI bilan o'qiladi, imlosi kitob mazmuniga tayanib tuzatiladi va audiolashtiriladi. " +
        "Limit tugasa, ish to'xtagan joyidan o'zi davom etadi; to'xtagan joydagi matnni saqlab olish mumkin. " +
        "Ovoz, o'qish uslubi, modellar, imlo tuzatish sozlamalari va xato jurnali ham shu bo'limda. " +
        "Har javobga ovoz qo'shish va ovoz rejimini yoqish mumkin.\n\n" +
        "KALITLAR\n" +
        "Sozlamalar bo'limida o'z kalitlaringizni qo'shing — har bir xizmat uchun kamida 5 ta (eng ko'pi 10 ta) va ular saqlanadi. Biri limitga yetsa yoki ishlamasa, ilova keyingisiga o'tadi. " +
        "Kalit faqat shu qurilmada shifrlangan holda saqlanadi. " +
        "Grok kaliti qo'shilganda Grok ning matn, rasm tahlili, internet va X qidiruvi, rasm yaratish va ovozni matnga aylantirish imkoniyatlari ochiladi.\n\n" +
        "RASMIY MANZILLAR\n" +
        "Diniy va 18+ mavzudagi savollarga ilova javob bermaydi (bu cheklov doim yoniq, o'chirib bo'lmaydi). Bunday savolga javob o'rniga " +
        "O'zbekistondagi rasmiy manzillar ko'rsatiladi. Hammasi Sozlamalar bo'limidagi «Rasmiy manzillar» ekranida: qo'ng'iroq qilish, " +
        "sayt yoki Telegramni ochish tugmalari bilan.\n\n" +
        "TELEGRAM BOTLARI\n" +
        "Ilovaning Telegram botlari: @UzNaKo_bot va @Girgittonei_bot."
}
