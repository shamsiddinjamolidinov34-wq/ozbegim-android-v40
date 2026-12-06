package uz.ekranoquvchi.kalitlar;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Qaysi kalit (va qaysi model) qachongacha ishlatilmasligi kerakligi ro'yxati: kunlik limit tugagan, daqiqalik limit,
 * kalit yaroqsiz yoki hisobda mablag' yo'q. Android'ga bog'liq emas: oddiy JVM'da sinaladi (tools/keytest).
 *
 * Muhim qoidalar:
 *  - Vaqt devor soati bilan (System.currentTimeMillis) yuritiladi, shuning uchun ilova qayta ishga tushsa ham
 *    "kunlik limit tugagan" belgisi yo'qolmaydi va har safar behuda so'rov yuborilmaydi.
 *  - Kalitning o'zi saqlanmaydi: faqat uning SHA-256 izidan 8 bayt.
 *  - Limit [KeyLimits.ALL_MODELS] bilan belgilangan bo'lsa, kalitning hamma modeliga tegishli (yaroqsiz kalit, hisob tugagan);
 *    aks holda faqat shu modelga (Gemini limiti har bir model uchun alohida).
 *  - Barcha metodlar sinxronlashtirilgan va istisno chiqarmaydi.
 */
public final class KeyLimits {
    /** Saqlash joyi: Android'da SharedPreferences, sinovda xotira. */
    public interface Store {
        /** Oldin saqlangan matn; yo'q bo'lsa null yoki bo'sh. */
        String load();

        void save(String data);
    }

    /** Kalitning hamma modeliga tegishli to'siq belgisi. */
    public static final String ALL_MODELS = "*";

    public static final int STATUS_OK = 0;
    public static final int STATUS_LIMIT = 1;
    public static final int STATUS_INVALID = 2;

    private static final int MAX_ENTRIES = 400;

    private static final class Entry {
        final long until;
        final int kind;

        Entry(long until, int kind) {
            this.until = until;
            this.kind = kind;
        }
    }

    private final Store store;
    private final HashMap<String, Entry> map = new HashMap<String, Entry>();
    private final HashMap<String, Long> probes = new HashMap<String, Long>();

    public KeyLimits(Store store) {
        this.store = store;
        load();
    }

    /** Kalitning qisqa izi (SHA-256 ning birinchi 8 bayti, o'n oltilik). Kalitni tiklab bo'lmaydi. */
    public static String fingerprint(String key) {
        String k = key == null ? "" : key;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(k.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(Character.forDigit((d[i] >> 4) & 0xF, 16));
                sb.append(Character.forDigit(d[i] & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(k.hashCode());
        }
    }

    private static String clean(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '|' || c == '\t' || c == '\n' || c == '\r') continue;
            sb.append(c);
        }
        return sb.toString();
    }

    private static String id(String provider, String key, String model) {
        return clean(provider) + "|" + fingerprint(key) + "|" + clean(model);
    }

    // ------------------------------------------------------------------ yozish

    /** [key] ni [model] uchun (yoki [ALL_MODELS]) [until] (epoch ms) gacha to'siq qiladi. [kind] — [ApiVerdict] turi. */
    public synchronized void block(String provider, String key, String model, long now, long until, int kind) {
        if (key == null || key.isEmpty() || until <= now) return;
        map.put(id(provider, key, model), new Entry(until, kind));
        prune(now);
        save();
    }

    /** Muvaffaqiyatli so'rovdan keyin: kalit shu modelda ham, umuman ham ishlayapti, eski to'siqlar olib tashlanadi. */
    public synchronized void clear(String provider, String key, String model) {
        if (key == null || key.isEmpty()) return;
        boolean changed = map.remove(id(provider, key, model)) != null;
        if (map.remove(id(provider, key, ALL_MODELS)) != null) changed = true;
        if (changed) save();
    }

    /** Kalit o'chirilganda yoki almashtirilganda: shu kalitga tegishli hamma to'siq yo'qoladi. */
    public synchronized void forgetKey(String key) {
        if (key == null || key.isEmpty()) return;
        String mid = "|" + fingerprint(key) + "|";
        boolean changed = false;
        Iterator<Map.Entry<String, Entry>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getKey().contains(mid)) {
                it.remove();
                changed = true;
            }
        }
        if (changed) save();
    }

    /** Hamma to'siqni tozalaydi (foydalanuvchi "holatni tozalash" bosganda). */
    public synchronized void clearAll() {
        if (map.isEmpty()) return;
        map.clear();
        save();
    }

    // ------------------------------------------------------------------ o'qish

    /**
     * [key] [model] da qachongacha ishlatilmasligi kerak (epoch ms); to'siq yo'q yoki tugagan bo'lsa 0.
     * Modelga xos va butun kalitga xos to'siqdan uzoqrog'i olinadi.
     */
    public synchronized long blockedUntil(String provider, String key, String model, long now) {
        Entry e = active(provider, key, model, now);
        return e == null ? 0L : e.until;
    }

    /** Amaldagi to'siqning turi ([ApiVerdict] kodi); to'siq yo'q bo'lsa [ApiVerdict.OK]. */
    public synchronized int blockKind(String provider, String key, String model, long now) {
        Entry e = active(provider, key, model, now);
        return e == null ? ApiVerdict.OK : e.kind;
    }

    private Entry active(String provider, String key, String model, long now) {
        if (key == null || key.isEmpty()) return null;
        Entry a = map.get(id(provider, key, model));
        Entry b = map.get(id(provider, key, ALL_MODELS));
        if (a != null && a.until <= now) a = null;
        if (b != null && b.until <= now) b = null;
        if (a == null) return b;
        if (b == null) return a;
        return b.until > a.until ? b : a;
    }

    /** Kalitlar ekrani uchun: [STATUS_OK], [STATUS_LIMIT] yoki [STATUS_INVALID] (hamma xizmat va modellar bo'yicha). */
    public synchronized int status(String key, long now) {
        if (key == null || key.isEmpty()) return STATUS_OK;
        String mid = "|" + fingerprint(key) + "|";
        int result = STATUS_OK;
        for (Map.Entry<String, Entry> e : map.entrySet()) {
            if (!e.getKey().contains(mid) || e.getValue().until <= now) continue;
            int kind = e.getValue().kind;
            if (kind == ApiVerdict.KEY_INVALID) return STATUS_INVALID;
            if (kind == ApiVerdict.LIMIT_DAY || kind == ApiVerdict.LIMIT_MINUTE || kind == ApiVerdict.CREDIT) {
                result = STATUS_LIMIT;
            }
        }
        return result;
    }

    /**
     * Hamma kalit to'silganda ham ba'zan bitta "sinov so'rovi" yuborish kerak (limit allaqachon tiklangan yoki to'siq noto'g'ri
     * belgilangan bo'lishi mumkin). Shu xizmat uchun oxirgi sinovdan [intervalMs] o'tgan bo'lsa true qaytaradi va vaqtni eslab qoladi.
     */
    public synchronized boolean tryProbe(String provider, long now, long intervalMs) {
        String p = clean(provider);
        Long last = probes.get(p);
        if (last != null && now - last.longValue() < intervalMs) return false;
        probes.put(p, Long.valueOf(now));
        return true;
    }

    /** Faol to'siqlar soni (sinov va tashxis uchun). */
    public synchronized int activeCount(long now) {
        int n = 0;
        for (Entry e : map.values()) if (e.until > now) n++;
        return n;
    }

    // ------------------------------------------------------------------ saqlash

    private void prune(long now) {
        Iterator<Map.Entry<String, Entry>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().until <= now) it.remove();
        }
        while (map.size() > MAX_ENTRIES) {
            String oldest = null;
            long best = Long.MAX_VALUE;
            for (Map.Entry<String, Entry> e : map.entrySet()) {
                if (e.getValue().until < best) {
                    best = e.getValue().until;
                    oldest = e.getKey();
                }
            }
            if (oldest == null) break;
            map.remove(oldest);
        }
    }

    private void load() {
        try {
            String data = store == null ? null : store.load();
            if (data == null || data.isEmpty()) return;
            String[] lines = data.split("\n");
            for (String line : lines) {
                String[] f = line.split("\t");
                if (f.length != 3) continue;
                long until;
                int kind;
                try {
                    until = Long.parseLong(f[1]);
                    kind = Integer.parseInt(f[2]);
                } catch (NumberFormatException e) {
                    continue;
                }
                if (f[0].split("\\|", -1).length != 3) continue;
                map.put(f[0], new Entry(until, kind));
            }
            prune(System.currentTimeMillis());
        } catch (Throwable t) {
            map.clear();
        }
    }

    private void save() {
        if (store == null) return;
        try {
            ArrayList<String> lines = new ArrayList<String>(map.size());
            for (Map.Entry<String, Entry> e : map.entrySet()) {
                lines.add(e.getKey() + "\t" + e.getValue().until + "\t" + e.getValue().kind);
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                if (i > 0) sb.append('\n');
                sb.append(lines.get(i));
            }
            store.save(sb.toString());
        } catch (Throwable t) {
            // saqlab bo'lmasa, holat faqat shu jarayonda qoladi
        }
    }
}
