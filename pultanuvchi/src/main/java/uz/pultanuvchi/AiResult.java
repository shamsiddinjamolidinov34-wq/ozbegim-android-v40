package uz.pultanuvchi;

import uz.ekranoquvchi.kalitlar.AiRotation;
import uz.ekranoquvchi.kalitlar.ApiVerdict;

/**
 * Sun'iy intellekt (Gemini) so'rovining natijasi: xato turi, topilgan banknotaning {@link Banknotes#ALL} dagi indeksi
 * va foydalanuvchiga to'g'ri xabar berish uchun tafsilotlar.
 *
 * Android'ga bog'liq emas: umumiy kalit almashtirish mantig'ining ({@link AiRotation}) natijasini Pul tanuvchining
 * xato turlariga aylantiradi (tools/pultanuvchi sinaydi).
 */
public final class AiResult {
    public static final int OK = 0;
    public static final int NETWORK = 1;
    public static final int KEY = 2;
    public static final int QUOTA = 3;
    public static final int OTHER = 4;
    /** Umumiy omborda Gemini kaliti yo'q. */
    public static final int NO_KEY = 5;
    /** Hisobda mablag' yoki kredit tugagan. */
    public static final int CREDIT = 6;
    /** Xizmat band yoki vaqtincha ishlamayapti (HTTP 5xx). */
    public static final int SERVER = 7;
    /** Google bu joylashuvdan Gemini API'ga ruxsat bermaydi ("User location is not supported"). */
    public static final int REGION = 8;

    public final int error;
    /** Banknotaning Banknotes.ALL dagi indeksi; -1 - topilmadi. */
    public final int note;
    /** Oxirgi HTTP kodi (0 - yo'q). */
    public final int httpCode;
    /** Google yangi "AQ." kalitni Gemini API'da qabul qilmadi: kalitni qaytadan yaratish kerak. */
    public final boolean aqUnsupported;
    /** Limit kunlikmi (aks holda daqiqalik). */
    public final boolean dailyLimit;

    public AiResult(int error, int note, int httpCode, boolean aqUnsupported, boolean dailyLimit) {
        this.error = error;
        this.note = note;
        this.httpCode = httpCode;
        this.aqUnsupported = aqUnsupported;
        this.dailyLimit = dailyLimit;
    }

    public AiResult(int error, int note, int httpCode) {
        this(error, note, httpCode, false, false);
    }

    /** Xatosiz javob keldi va undan haqiqiy banknota ajratildi. */
    public boolean found() {
        return error == OK && note >= 0;
    }

    /** {@link AiRotation#run} natijasini Pul tanuvchining natijasiga aylantiradi. */
    public static AiResult of(AiRotation.Outcome o) {
        if (o == null) {
            return new AiResult(OTHER, -1, 0);
        }
        if (o.ok) {
            int index = o.value instanceof Integer ? ((Integer) o.value).intValue() : -1;
            return new AiResult(OK, index, o.lastCode);
        }
        switch (o.failure) {
            case AiRotation.FAIL_NO_KEYS:
                return new AiResult(NO_KEY, -1, 0);
            case AiRotation.FAIL_NETWORK:
                return new AiResult(NETWORK, -1, 0);
            case AiRotation.FAIL_LIMIT:
                return new AiResult(QUOTA, -1, o.lastCode, false, o.dailyLimit);
            case AiRotation.FAIL_KEY_INVALID:
                return new AiResult(KEY, -1, o.lastCode, o.detail == ApiVerdict.DETAIL_AQ_UNSUPPORTED, false);
            case AiRotation.FAIL_CREDIT:
                return new AiResult(CREDIT, -1, o.lastCode);
            case AiRotation.FAIL_SERVER:
                return new AiResult(SERVER, -1, o.lastCode);
            case AiRotation.FAIL_REQUEST:
                if (o.detail == ApiVerdict.DETAIL_REGION) {
                    return new AiResult(REGION, -1, o.lastCode);
                }
                return new AiResult(OTHER, -1, o.lastCode);
            default:
                // model topilmadi, bo'sh javob va h.k.: kalitga bog'liq emas
                return new AiResult(OTHER, -1, o.lastCode);
        }
    }
}
