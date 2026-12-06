package uz.ekranoquvchi.kalitlar;

import java.util.HashSet;
import java.util.List;

/**
 * Sun'iy intellekt so'rovini kalitlar va modellar bo'yicha navbat bilan sinaydigan yagona mantiq.
 * Android'ga bog'liq emas: oddiy JVM'da soxta server bilan sinaladi (tools/keytest).
 *
 * Tartib: avval birinchi model — uning hamma kalitlari ketma-ket; ularning hammasi o'tmasa, keyingi (zaxira) model.
 * (Gemini limiti LOYIHA va MODEL bo'yicha hisoblanadi, kalit bo'yicha emas: bir modelning kunlik limiti tugasa,
 * kalit boshqa modelda ishlayveradi.)
 *
 * Har bir javob [ApiVerdict] bilan tahlil qilinadi:
 *  - kalit yaroqsiz / hisob tugagan  -> shu kalit hamma modelda to'siqlanadi, keyingi kalit;
 *  - kunlik limit                    -> shu kalit shu modelda Tinch okeani yarim tunigacha to'siqlanadi, keyingi kalit;
 *  - daqiqalik limit                 -> xizmat aytgan muddatga (10 soniyadan 10 daqiqagacha) to'siqlanadi, keyingi kalit;
 *  - model topilmadi (404)           -> shu model 6 soatga hamma kalitda o'chiriladi, keyingi model;
 *  - xizmat band (5xx)               -> shu model 20 soniyaga hamma kalitda dam oladi, keyingi model;
 *  - noto'g'ri so'rov (400 va h.k.)  -> to'xtaydi: boshqa kalit yoki model yordam bermaydi;
 *  - tarmoq xatosi                   -> to'xtaydi (kalitning aybi emas).
 *
 * To'siqlangan kalit/model juftliklariga so'rov YUBORILMAYDI (tarmoq ham, vaqt ham sarflanmaydi). Hammasi to'siqlangan
 * bo'lsa ham, har [DEFAULT_PROBE_MS] da bir marta eng erta tiklanadigan juftlikka sinov so'rovi yuboriladi: limit
 * ertaroq tiklangan yoki to'siq xato belgilangan bo'lsa, tizim o'zi tuzaladi.
 */
public final class AiRotation {
    private AiRotation() {
    }

    /** Bitta kalit va modelga bitta so'rov. Tarmoq xatosida istisno chiqaradi yoki null qaytaradi. */
    public interface Attempt {
        Reply call(String key, String model) throws Exception;
    }

    public interface Clock {
        long now();
    }

    public static final Clock SYSTEM = new Clock() {
        @Override
        public long now() {
            return System.currentTimeMillis();
        }
    };

    /** Bitta so'rovning natijasi: HTTP kodi, xato matni va (muvaffaqiyatda) tahlil qilingan qiymat. */
    public static final class Reply {
        public final int code;
        public final String body;
        public final Object value;

        public Reply(int code, String body, Object value) {
            this.code = code;
            this.body = body == null ? "" : body;
            this.value = value;
        }

        /** Muvaffaqiyat: [value] — javobdan olingan matn (bo'sh bo'lmasligi kerak). */
        public static Reply ok(Object value) {
            return new Reply(200, "", value);
        }

        /** Xato javob: HTTP kodi va javob matni (boshidan 8000 belgi yetarli). */
        public static Reply http(int code, String body) {
            return new Reply(code, body, null);
        }

        /** HTTP 200, lekin javobdan matn chiqmadi (bo'sh, bloklangan, tugallanmagan). */
        public static Reply empty() {
            return new Reply(200, "", null);
        }
    }

    public static final int FAIL_NONE = 0;
    public static final int FAIL_NO_KEYS = 1;
    /** Hamma kalit yoki model limitga yetgan. [Outcome.retryAtMs] — eng erta tiklanish vaqti. */
    public static final int FAIL_LIMIT = 2;
    public static final int FAIL_KEY_INVALID = 3;
    public static final int FAIL_CREDIT = 4;
    public static final int FAIL_NETWORK = 5;
    public static final int FAIL_SERVER = 6;
    public static final int FAIL_REQUEST = 7;
    public static final int FAIL_MODEL = 8;
    public static final int FAIL_PARSE = 9;

    /** Hamma juftlik to'siqlangan bo'lsa, sinov so'rovi orasidagi eng kam vaqt. */
    public static final long DEFAULT_PROBE_MS = 10L * 60_000L;

    private static final long MODEL_GONE_MS = 6L * 3_600_000L;
    private static final long SERVER_REST_MS = 20_000L;

    public static final class Outcome {
        public final boolean ok;
        public final Object value;
        public final int failure;
        public final int lastCode;
        /** [ApiVerdict.DETAIL_NONE], [ApiVerdict.DETAIL_AQ_UNSUPPORTED] yoki [ApiVerdict.DETAIL_REGION]. */
        public final int detail;
        /** FAIL_LIMIT da: eng erta tiklanish vaqti (epoch ms); boshqa holatda 0. */
        public final long retryAtMs;
        /** FAIL_LIMIT da: eng erta tiklanadigan to'siq kunlik limitmi. */
        public final boolean dailyLimit;
        /** Tarmoqqa yuborilgan so'rovlar soni (to'siqlanganlari hisobga olinmaydi). */
        public final int attempts;
        /** Muvaffaqiyatda ishlatilgan kalitning ro'yxatdagi tartibi (0 dan), aks holda -1. */
        public final int keyIndex;
        public final String model;

        Outcome(boolean ok, Object value, int failure, int lastCode, int detail, long retryAtMs, boolean dailyLimit,
                int attempts, int keyIndex, String model) {
            this.ok = ok;
            this.value = value;
            this.failure = failure;
            this.lastCode = lastCode;
            this.detail = detail;
            this.retryAtMs = retryAtMs;
            this.dailyLimit = dailyLimit;
            this.attempts = attempts;
            this.keyIndex = keyIndex;
            this.model = model == null ? "" : model;
        }

        @Override
        public String toString() {
            return "Outcome(ok=" + ok + ", failure=" + failure + ", code=" + lastCode + ", attempts=" + attempts
                    + ", keyIndex=" + keyIndex + ", model=" + model + ", retryAt=" + retryAtMs + ", daily=" + dailyLimit + ")";
        }
    }

    private static final class State {
        int attempts;
        int lastCode;
        int detail;
        boolean sawLimit;
        boolean sawInvalid;
        boolean sawCredit;
        boolean sawServer;
        boolean sawModel;
        boolean sawParse;
        long limitUntil = Long.MAX_VALUE;
        int limitKind = ApiVerdict.OK;
        Outcome done;

        void noteBlocked(int kind, long until) {
            switch (kind) {
                case ApiVerdict.LIMIT_DAY:
                case ApiVerdict.LIMIT_MINUTE:
                    sawLimit = true;
                    if (until < limitUntil) {
                        limitUntil = until;
                        limitKind = kind;
                    }
                    break;
                case ApiVerdict.KEY_INVALID:
                    sawInvalid = true;
                    break;
                case ApiVerdict.CREDIT:
                    sawCredit = true;
                    break;
                case ApiVerdict.MODEL:
                    sawModel = true;
                    break;
                case ApiVerdict.SERVER:
                    sawServer = true;
                    break;
                default:
                    break;
            }
        }
    }

    private static final int NEXT_KEY = 0;
    private static final int NEXT_MODEL = 1;
    private static final int FINISHED = 2;

    public static Outcome run(String provider, List<String> keys, List<String> models, KeyLimits limits, Clock clock,
                              Attempt attempt) {
        return run(provider, keys, models, limits, clock, DEFAULT_PROBE_MS, attempt);
    }

    public static Outcome run(String provider, List<String> keys, List<String> models, KeyLimits limits, Clock clock,
                              long probeMs, Attempt attempt) {
        State st = new State();
        if (keys == null || keys.isEmpty() || models == null || models.isEmpty()) {
            return failure(st, FAIL_NO_KEYS);
        }
        HashSet<String> dead = new HashSet<String>();

        for (String model : models) {
            if (dead.contains(model)) continue;
            for (int ki = 0; ki < keys.size(); ki++) {
                String key = keys.get(ki);
                long now = clock.now();
                long until = limits.blockedUntil(provider, key, model, now);
                if (until > now) {
                    st.noteBlocked(limits.blockKind(provider, key, model, now), until);
                    continue;
                }
                int step = attemptOne(provider, keys, ki, model, limits, clock, attempt, st, dead);
                if (step == FINISHED) return st.done;
                if (step == NEXT_MODEL) break;
            }
        }

        if (st.attempts == 0) {
            // Hamma juftlik to'siqlangan: kamida probeMs da bir marta eng erta tiklanadigan juftlikni sinab ko'ramiz
            long now = clock.now();
            if (limits.tryProbe(provider, now, probeMs)) {
                String bestModel = null;
                int bestKey = -1;
                long bestUntil = Long.MAX_VALUE;
                for (String model : models) {
                    if (dead.contains(model)) continue;
                    for (int ki = 0; ki < keys.size(); ki++) {
                        long u = limits.blockedUntil(provider, keys.get(ki), model, now);
                        if (u > now && u < bestUntil) {
                            bestUntil = u;
                            bestModel = model;
                            bestKey = ki;
                        }
                    }
                }
                if (bestKey >= 0) {
                    int step = attemptOne(provider, keys, bestKey, bestModel, limits, clock, attempt, st, dead);
                    if (step == FINISHED) return st.done;
                }
            }
        }
        return failure(st, 0);
    }

    private static int attemptOne(String provider, List<String> keys, int ki, String model, KeyLimits limits, Clock clock,
                                  Attempt attempt, State st, HashSet<String> dead) {
        String key = keys.get(ki);
        st.attempts++;
        Reply r;
        try {
            r = attempt.call(key, model);
        } catch (Throwable t) {
            r = null;
        }
        if (r == null) {
            st.done = failure(st, FAIL_NETWORK);
            return FINISHED;
        }
        st.lastCode = r.code;

        if (r.code >= 200 && r.code < 300) {
            if (r.value != null) {
                limits.clear(provider, key, model);
                st.done = new Outcome(true, r.value, FAIL_NONE, r.code, 0, 0L, false, st.attempts, ki, model);
                return FINISHED;
            }
            // Javob keldi, lekin matn yo'q (bo'sh, bloklangan, tugallanmagan): kalitning aybi emas, zaxira modelni sinaymiz
            st.sawParse = true;
            return NEXT_MODEL;
        }

        ApiVerdict v = ApiVerdict.of(provider, r.code, r.body);
        if (v.detail != ApiVerdict.DETAIL_NONE) st.detail = v.detail;
        long now = clock.now();
        switch (v.kind) {
            case ApiVerdict.KEY_INVALID:
                limits.block(provider, keys.get(ki), KeyLimits.ALL_MODELS, now, now + v.blockMs(now), v.kind);
                st.sawInvalid = true;
                return NEXT_KEY;
            case ApiVerdict.CREDIT:
                limits.block(provider, keys.get(ki), KeyLimits.ALL_MODELS, now, now + v.blockMs(now), v.kind);
                st.sawCredit = true;
                return NEXT_KEY;
            case ApiVerdict.LIMIT_DAY:
            case ApiVerdict.LIMIT_MINUTE: {
                long until = now + v.blockMs(now);
                limits.block(provider, keys.get(ki), model, now, until, v.kind);
                st.noteBlocked(v.kind, until);
                return NEXT_KEY;
            }
            case ApiVerdict.MODEL:
                for (String k : keys) limits.block(provider, k, model, now, now + MODEL_GONE_MS, ApiVerdict.MODEL);
                dead.add(model);
                st.sawModel = true;
                return NEXT_MODEL;
            case ApiVerdict.SERVER:
                for (String k : keys) limits.block(provider, k, model, now, now + SERVER_REST_MS, ApiVerdict.SERVER);
                st.sawServer = true;
                return NEXT_MODEL;
            default:
                st.done = failure(st, FAIL_REQUEST);
                return FINISHED;
        }
    }

    private static Outcome failure(State st, int forced) {
        int f = forced;
        long retryAt = 0L;
        boolean daily = false;
        if (f == 0) {
            if (st.sawLimit) {
                f = FAIL_LIMIT;
            } else if (st.sawServer) {
                f = FAIL_SERVER;
            } else if (st.sawCredit) {
                f = FAIL_CREDIT;
            } else if (st.sawInvalid) {
                f = FAIL_KEY_INVALID;
            } else if (st.sawParse) {
                f = FAIL_PARSE;
            } else if (st.sawModel) {
                f = FAIL_MODEL;
            } else {
                f = FAIL_REQUEST;
            }
        }
        if (f == FAIL_LIMIT && st.limitUntil != Long.MAX_VALUE) {
            retryAt = st.limitUntil;
            daily = st.limitKind == ApiVerdict.LIMIT_DAY;
        }
        return new Outcome(false, null, f, st.lastCode, st.detail, retryAt, daily, st.attempts, -1, "");
    }
}
