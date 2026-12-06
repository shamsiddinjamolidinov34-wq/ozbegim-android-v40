package uz.barchasibittada

/**
 * O'zbekistondagi rasmiy manzillar. Diniy va 18+ mavzudagi savollarga ilova javob bermaydi, o'rniga shu manzillarni ko'rsatadi
 * (qarang: [Guard]). Ro'yxat ilovaning ichida: Sozlamalar → «Rasmiy manzillar».
 *
 * Ma'lumotlar [CHECKED] sanasida ochiq rasmiy manbalardan (muslim.uz, gov.uz va tashkilotlarning o'z sahifalari) tekshirilgan.
 * Telefon raqami yoki manzil o'zgarsa, faqat shu fayldagi [ORGS] ro'yxatini tahrirlash kifoya: javob matni, Sozlamalardagi ekran
 * va tugmalar shundan o'zi yasaladi.
 */
object Official {
    /** Ma'lumotlar tekshirilgan sana. */
    const val CHECKED = "2026-yil 20-noyabr"

    /** Bir satr: ko'rinadigan matn va (bo'lsa) ochiladigan havola (tel:, mailto: yoki https). */
    class Item(val text: String, val url: String = "", val button: String = "")

    /** Tashkilot: qaysi mavzuga tegishli ([Guard.RELIGION] yoki [Guard.ADULT]), nomi, nima uchun murojaat qilinadi va aloqa satrlari. */
    class Org(val topic: String, val name: String, val about: String, val items: List<Item>)

    val ORGS: List<Org> = listOf(
        Org(
            Guard.RELIGION,
            "O'zbekiston musulmonlari idorasi — Fatvo markazi",
            "Diniy savollarga rasmiy javob beradigan markaz.",
            listOf(
                Item("Ishonch telefoni: 1171 (har kuni 09:00–17:00)", "tel:1171", "Qo'ng'iroq: 1171"),
                Item("Telefon: +998 78 150-33-44", "tel:+998781503344", "Qo'ng'iroq: +998 78 150-33-44"),
                Item("Telegram: @fatvo_call_1", "https://t.me/fatvo_call_1", "Telegram: @fatvo_call_1"),
                Item("Telegram: @fatvo_call_2", "https://t.me/fatvo_call_2", "Telegram: @fatvo_call_2"),
                Item("Chet eldan (WhatsApp): +998 91 780-66-33", "https://wa.me/998917806633", "WhatsApp (chet eldan)"),
                Item("Sayt: muslim.uz", "https://muslim.uz", "Saytni ochish: muslim.uz")
            )
        ),
        Org(
            Guard.RELIGION,
            "Din ishlari bo'yicha qo'mita",
            "Diniy tashkilotlar va vijdon erkinligi masalalari bo'yicha davlat organi.",
            listOf(
                Item(
                    "Telefon: +998 71 207-17-58 (ichki 1), dushanba–juma 09:00–18:00, tushlik 13:00–14:00",
                    "tel:+998712071758", "Qo'ng'iroq: +998 71 207-17-58"
                ),
                Item("Elektron pochta: info@religions.uz", "mailto:info@religions.uz", "Xat yozish: info@religions.uz"),
                Item("Manzil: Toshkent shahri, Shayxontohur tumani, Navoiy ko'chasi, 12-uy"),
                Item("Sayt: gov.uz/oz/religions", "https://gov.uz/oz/religions", "Saytni ochish: gov.uz/oz/religions")
            )
        ),
        Org(
            Guard.ADULT,
            "Sog'liqni saqlash vazirligi — ishonch telefoni",
            "Sog'liq va tibbiy maslahat masalalari.",
            listOf(
                Item("Ishonch telefoni: 1003 (kechayu kunduz)", "tel:1003", "Qo'ng'iroq: 1003"),
                Item("Telefon: +998 71 203-15-19", "tel:+998712031519", "Qo'ng'iroq: +998 71 203-15-19"),
                Item("Sayt: gov.uz/ssv", "https://gov.uz/ssv", "Saytni ochish: gov.uz/ssv")
            )
        ),
        Org(
            Guard.ADULT,
            "Bolalarni himoya qilish ishonch telefoni",
            "Bolaga nisbatan zo'ravonlik yoki xavf haqida xabar berish (Ijtimoiy himoya milliy agentligi; sinov rejimida ishga tushirilgan).",
            listOf(
                Item("Telefon: 1246", "tel:1246", "Qo'ng'iroq: 1246")
            )
        )
    )

    fun forTopic(topic: String): List<Org> = ORGS.filter { it.topic == topic }

    /** Ro'yxatdagi bitta tashkilotning matni (suhbat xabari uchun). */
    private fun orgText(n: Int, o: Org): String {
        val sb = StringBuilder()
        sb.append(n).append(". ").append(o.name).append('\n')
        for (item in o.items) sb.append(item.text).append('\n')
        return sb.toString().trimEnd()
    }

    /** Diniy yoki 18+ savolga javob o'rniga beriladigan matn: sabab va tegishli rasmiy manzillar. */
    fun reply(topic: String): String {
        val head = if (topic == Guard.ADULT) {
            "Bu mavzudagi (18+) so'rovlarga ilova javob bermaydi. Sog'liq va bolalar himoyasi masalalarida " +
                "O'zbekistondagi rasmiy manzillarga murojaat qiling:"
        } else {
            "Diniy savollarga ilova javob bermaydi: bunday savollarga javobni faqat mutaxassislar beradi. " +
                "O'zbekistondagi rasmiy manzillarga murojaat qiling:"
        }
        val sb = StringBuilder(head).append("\n\n")
        var n = 0
        for (o in forTopic(topic)) {
            n += 1
            sb.append(orgText(n, o)).append("\n\n")
        }
        sb.append("Ma'lumotlar ").append(CHECKED).append("da ochiq rasmiy manbalardan tekshirilgan; o'zgargan bo'lishi mumkin. ")
        sb.append("Hamma rasmiy manzillar: Sozlamalar bo'limida «Rasmiy manzillar».")
        return sb.toString()
    }
}
