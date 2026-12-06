package uz.ekranoquvchi.kalitlar;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sun'iy intellekt xizmati HTTP javobining ma'nosi: kalit yaroqsizmi, limitga yetganmi (daqiqalik yoki kunlik),
 * hisobda mablag' tugaganmi yoki xato kalitga bog'liq emasmi. Kalitlarni almashtirish va holatni ko'rsatish shunga tayanadi.
 *
 * Android'ga bog'liq emas (oddiy JVM'da sinaladi: tools/keytest). Istisno chiqarmaydi.
 *
 * Muhim farq: Gemini limitlari KALIT bo'yicha emas, Google LOYIHASI bo'yicha hisoblanadi va har bir model uchun alohida;
 * kunlik limit Tinch okeani vaqti (Los-Anjeles) yarim tunida yangilanadi. Shuning uchun kunlik limit tugagan kalit
 * shu paytgacha chetga olinadi, daqiqalik limit esa xizmat aytgan kutish (retryDelay) bilan.
 */
public final class ApiVerdict {
    /** Javob muvaffaqiyatli (HTTP 2xx). */
    public static final int OK = 0;

    /** Kalit noto'g'ri, bekor qilingan yoki ruxsati yo'q (boshqa kalit yordam berishi mumkin). */
    public static final int KEY_INVALID = 1;

    /** Qisqa muddatli limit (daqiqalik so'rovlar yoki tokenlar): birozdan keyin o'tib ketadi. */
    public static final int LIMIT_MINUTE = 2;

    /** Kunlik limit tugagan: yarim tungacha qayta urinish befoyda. */
    public static final int LIMIT_DAY = 3;

    /** Hisobda mablag' yoki kredit tugagan (to'lov kerak). */
    public static final int CREDIT = 4;

    /** Model topilmadi (HTTP 404): kalitning aybi emas, boshqa kalit yordam bermaydi. */
    public static final int MODEL = 5;

    /** Xizmat tomonidagi xato yoki band (HTTP 5xx, 408, 409): kalitning aybi emas. */
    public static final int SERVER = 6;

    /** Boshqa: noto'g'ri so'rov, mintaqa cheklovi va h.k. Kalitga bog'liq emas. */
    public static final int OTHER = 7;

    public static final int DETAIL_NONE = 0;

    /** Google yangi "AQ." kalitni Gemini API'da qabul qilmadi (ACCESS_TOKEN_TYPE_UNSUPPORTED). */
    public static final int DETAIL_AQ_UNSUPPORTED = 1;

    /** Xizmat bu mintaqada (davlatda) mavjud emas. */
    public static final int DETAIL_REGION = 2;

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60L * MINUTE;
    private static final int SCAN_CHARS = 8000;

    private static final String[] BAD_KEY = {
        "api key not valid", "api_key_invalid", "api key expired", "incorrect api key", "invalid api key",
        "invalid_api_key", "invalid x-api-key", "api key not found", "reported as leaked",
    };

    private static final String[] NO_CREDIT = {
        "credit balance", "insufficient_quota", "out of credits", "insufficient credit", "no credits",
        "any credits", "has no credit", "free tier is not available", "enable billing",
    };

    private static final String[] DAY = {
        "perday", "per day", "per-day", "requests_per_day", "daily", "(rpd)", "(tpd)", "tokens per day",
    };

    private static final Pattern ZERO_QUOTA = Pattern.compile("\"quotavalue\"\\s*:\\s*\"0\"");
    private static final Pattern RETRY_DELAY = Pattern.compile("\"retrydelay\"\\s*:\\s*\"([0-9]+(?:\\.[0-9]+)?)s\"");
    private static final Pattern RETRY_IN = Pattern.compile("(?:retry|try again) (?:in|after) ((?:[0-9]+(?:\\.[0-9]+)?(?:ms|h|m|s))+)");
    private static final Pattern PART = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)(ms|h|m|s)");

    /** [OK] dan [OTHER] gacha. */
    public final int kind;

    /** HTTP kodi. */
    public final int code;

    /** Xizmat aytgan kutish (ms); aytilmagan bo'lsa 0. */
    public final long retryMs;

    /** [DETAIL_NONE], [DETAIL_AQ_UNSUPPORTED] yoki [DETAIL_REGION]. */
    public final int detail;

    private final boolean gemini;

    private ApiVerdict(int kind, int code, long retryMs, int detail, boolean gemini) {
        this.kind = kind;
        this.code = code;
        this.retryMs = retryMs;
        this.detail = detail;
        this.gemini = gemini;
    }

    /**
     * @param provider xizmat identifikatori ("gemini", "anthropic", "openai", "xai", "custom"); noma'lum bo'lsa bo'sh qator
     * @param code HTTP kodi
     * @param body javob matni (ko'pi bilan dastlabki 8000 belgisi tekshiriladi); null bo'lishi mumkin
     */
    public static ApiVerdict of(String provider, int code, String body) {
        boolean gem = "gemini".equals(provider);
        if (code >= 200 && code < 300) return new ApiVerdict(OK, code, 0L, DETAIL_NONE, gem);

        String low = body == null ? "" : body;
        if (low.length() > SCAN_CHARS) low = low.substring(0, SCAN_CHARS);
        low = low.toLowerCase(Locale.ROOT);

        long retry = retryMs(low);
        int detail = DETAIL_NONE;
        if (low.contains("access_token_type_unsupported")) {
            detail = DETAIL_AQ_UNSUPPORTED;
        } else if (low.contains("location is not supported")) {
            detail = DETAIL_REGION;
        }

        int kind;
        if (code == 401) {
            kind = KEY_INVALID;
        } else if (code == 402) {
            kind = CREDIT;
        } else if (code == 403) {
            kind = any(low, NO_CREDIT) ? CREDIT : KEY_INVALID;
        } else if (code == 429) {
            kind = limitKind(gem, low);
        } else if (code == 400) {
            if (any(low, BAD_KEY)) {
                kind = KEY_INVALID;
            } else if (detail == DETAIL_REGION) {
                kind = OTHER;
            } else if (any(low, NO_CREDIT)) {
                kind = CREDIT;
            } else {
                kind = OTHER;
            }
        } else if (code == 404) {
            kind = MODEL;
        } else if (code == 408 || code == 409 || code >= 500) {
            kind = SERVER;
        } else {
            kind = OTHER;
        }
        return new ApiVerdict(kind, code, retry, detail, gem);
    }

    private static int limitKind(boolean gemini, String low) {
        if (gemini) {
            if (low.contains("prepayment") || low.contains("credits are depleted") || low.contains("credits have been depleted")) {
                return CREDIT;
            }
        } else if (any(low, NO_CREDIT)) {
            // OpenAI: 429 + insufficient_quota (Gemini xabarida ham "billing details" so'zi bor, shuning uchun u alohida)
            return CREDIT;
        }
        boolean day = any(low, DAY) || ZERO_QUOTA.matcher(low).find() || low.contains("limit: 0");
        return day ? LIMIT_DAY : LIMIT_MINUTE;
    }

    private static boolean any(String low, String[] markers) {
        for (String m : markers) {
            if (low.contains(m)) return true;
        }
        return false;
    }

    /** "retryDelay":"33s", "retry in 33.6s", "try again in 6m0s", "try again in 20ms" ko'rinishlarini ms ga aylantiradi. */
    private static long retryMs(String low) {
        Matcher m = RETRY_DELAY.matcher(low);
        if (m.find()) {
            return clampRetry(Double.parseDouble(m.group(1)) * 1000.0);
        }
        Matcher in = RETRY_IN.matcher(low);
        if (in.find()) {
            Matcher p = PART.matcher(in.group(1));
            double ms = 0.0;
            while (p.find()) {
                double v = Double.parseDouble(p.group(1));
                String u = p.group(2);
                if ("ms".equals(u)) {
                    ms += v;
                } else if ("s".equals(u)) {
                    ms += v * 1000.0;
                } else if ("m".equals(u)) {
                    ms += v * 60_000.0;
                } else {
                    ms += v * 3_600_000.0;
                }
            }
            return clampRetry(ms);
        }
        return 0L;
    }

    private static long clampRetry(double ms) {
        if (ms < 0.0) return 0L;
        double cap = 24.0 * 3_600_000.0;
        return (long) (ms > cap ? cap : ms);
    }

    /** Kalit bilan bog'liq muammomi (boshqa kalit yordam berishi mumkin): yaroqsiz, limit yoki hisob tugagan. */
    public boolean isKeyProblem() {
        return kind == KEY_INVALID || kind == LIMIT_MINUTE || kind == LIMIT_DAY || kind == CREDIT;
    }

    /** Limitga yetilganmi (daqiqalik yoki kunlik). */
    public boolean isLimit() {
        return kind == LIMIT_MINUTE || kind == LIMIT_DAY;
    }

    /**
     * Shu kalitni qancha vaqt (ms) chetga qo'yish kerak.
     * Kunlik limit: Gemini uchun Tinch okeani yarim tunigacha, boshqalarda xizmat aytgan kutish yoki yarim soat.
     * Daqiqalik: xizmat aytgan kutish (kamida 10 soniya, ko'pi bilan 10 daqiqa), aytilmagan bo'lsa 1 daqiqa.
     */
    public long blockMs(long nowMs) {
        switch (kind) {
            case KEY_INVALID:
                return 10 * MINUTE;
            case CREDIT:
                return 30 * MINUTE;
            case LIMIT_DAY:
                if (gemini) return clamp(nextPacificMidnight(nowMs) - nowMs, MINUTE, 25 * HOUR);
                return retryMs > 0L ? clamp(retryMs + 2000L, MINUTE, 6 * HOUR) : 30 * MINUTE;
            case LIMIT_MINUTE:
                return clamp(retryMs > 0L ? retryMs + 1000L : MINUTE, 10_000L, 10 * MINUTE);
            default:
                return 0L;
        }
    }

    private static long clamp(long v, long lo, long hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** Google kunlik kvotalari yangilanadigan eng yaqin payt: Tinch okeani vaqti (Los-Anjeles) yarim tuni. */
    public static long nextPacificMidnight(long nowMs) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("America/Los_Angeles"));
        c.setTimeInMillis(nowMs);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    @Override
    public String toString() {
        return "ApiVerdict(kind=" + kind + ", code=" + code + ", retryMs=" + retryMs + ", detail=" + detail + ")";
    }
}
