import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import uz.ekranoquvchi.kalitlar.AiRotation;
import uz.ekranoquvchi.kalitlar.ApiVerdict;
import uz.ekranoquvchi.kalitlar.KeyLimits;

/**
 * Kalit almashtirish mantig'ining sinovi: haqiqiy HTTP orqali (127.0.0.1 dagi soxta Gemini serveriga) so'rov yuboriladi.
 * Internet kerak emas, hech qanday haqiqiy kalit ishlatilmaydi. Ishga tushirish: tools/keytest/run.sh
 */
public class KeyTest {
    static int pass = 0;
    static int fail = 0;

    static void check(boolean cond, String name) {
        if (cond) {
            pass++;
            System.out.println("  ok    " + name);
        } else {
            fail++;
            System.out.println("  XATO  " + name);
        }
    }

    static void eq(Object expected, Object actual, String name) {
        if (Objects.equals(expected, actual)) {
            pass++;
            System.out.println("  ok    " + name);
        } else {
            fail++;
            System.out.println("  XATO  " + name + "  (kutilgan: " + expected + ", chiqqan: " + actual + ")");
        }
    }

    // ------------------------------------------------------------------ Gemini javoblariga o'xshash namunalar

    static String quotaBody(String quotaId, String model, String retry, String quotaValue) {
        return "{\"error\":{\"code\":429,\"message\":\"You exceeded your current quota, please check your plan and billing details. "
                + "For more information on this error, head to: https://ai.google.dev/gemini-api/docs/rate-limits.\\n"
                + "* Quota exceeded for metric: generativelanguage.googleapis.com/generate_content_free_tier_requests, limit: "
                + quotaValue + ", model: " + model + "\\nPlease retry in " + retry + ".\",\"status\":\"RESOURCE_EXHAUSTED\",\"details\":["
                + "{\"@type\":\"type.googleapis.com/google.rpc.QuotaFailure\",\"violations\":[{\"quotaMetric\":"
                + "\"generativelanguage.googleapis.com/generate_content_free_tier_requests\",\"quotaId\":\"" + quotaId + "\","
                + "\"quotaDimensions\":{\"location\":\"global\",\"model\":\"" + model + "\"},\"quotaValue\":\"" + quotaValue + "\"}]},"
                + "{\"@type\":\"type.googleapis.com/google.rpc.Help\",\"links\":[{\"description\":\"Learn more about Gemini API quotas\","
                + "\"url\":\"https://ai.google.dev/gemini-api/docs/rate-limits\"}]},"
                + "{\"@type\":\"type.googleapis.com/google.rpc.RetryInfo\",\"retryDelay\":\"" + retry + "\"}]}}";
    }

    static final String DAY = quotaBody("GenerateRequestsPerDayPerProjectPerModel-FreeTier", "gemini-x", "41s", "20");
    static final String MINUTE = quotaBody("GenerateRequestsPerMinutePerProjectPerModel-FreeTier", "gemini-x", "33s", "5");
    static final String ZERO = quotaBody("GenerateRequestsPerMinutePerProjectPerModel-FreeTier", "gemini-x", "10s", "0");
    static final String BAD_KEY = "{\"error\":{\"code\":400,\"message\":\"API key not valid. Please pass a valid API key.\","
            + "\"status\":\"INVALID_ARGUMENT\",\"details\":[{\"@type\":\"type.googleapis.com/google.rpc.ErrorInfo\",\"reason\":\"API_KEY_INVALID\"}]}}";
    static final String AQ_UNSUPPORTED = "{\"error\":{\"code\":401,\"message\":\"Request had invalid authentication credentials. Expected OAuth 2 "
            + "access token, login cookie or other valid authentication credential.\",\"status\":\"UNAUTHENTICATED\",\"details\":["
            + "{\"@type\":\"type.googleapis.com/google.rpc.ErrorInfo\",\"reason\":\"ACCESS_TOKEN_TYPE_UNSUPPORTED\"}]}}";
    static final String OVERLOADED = "{\"error\":{\"code\":503,\"message\":\"The model is overloaded. Please try again later.\",\"status\":\"UNAVAILABLE\"}}";
    static final String NOT_FOUND = "{\"error\":{\"code\":404,\"message\":\"models/x is not found for API version v1beta, or is not supported for generateContent.\",\"status\":\"NOT_FOUND\"}}";
    static final String BAD_REQUEST = "{\"error\":{\"code\":400,\"message\":\"Invalid JSON payload received. Unknown name \\\"foo\\\".\",\"status\":\"INVALID_ARGUMENT\"}}";
    static final String OK_BODY = "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Salom\"}]},\"finishReason\":\"STOP\"}]}";
    static final String EMPTY_BODY = "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\"}]}";

    static final String K1 = "AQ.TEST_KEY_ONE_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    static final String K2 = "AQ.TEST_KEY_TWO_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    static final String K3 = "AIzaTEST_KEY_THREE_cccccccccccccccccccccccc";
    static final String M1 = "gemini-main";
    static final String M2 = "gemini-lite";

    // ------------------------------------------------------------------ soxta server

    static final class Resp {
        final int code;
        final String body;

        Resp(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    static final class Mock {
        final HttpServer server;
        final String base;
        final List<String> log = Collections.synchronizedList(new ArrayList<String>());
        final Map<String, Resp> rules = Collections.synchronizedMap(new HashMap<String, Resp>());
        volatile Resp fallback = new Resp(200, OK_BODY);
        volatile boolean sawKeyHeader = true;

        Mock() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", new HttpHandler() {
                @Override
                public void handle(HttpExchange ex) throws IOException {
                    String path = ex.getRequestURI().getPath();
                    String key = ex.getRequestHeaders().getFirst("x-goog-api-key");
                    ex.getRequestBody().readAllBytes();
                    Matcher m = Pattern.compile("^/v1beta/models/([^:]+):generateContent$").matcher(path);
                    Resp r;
                    if (key == null || key.isEmpty() || !m.matches()) {
                        sawKeyHeader = false;
                        r = new Resp(404, NOT_FOUND);
                    } else {
                        String model = m.group(1);
                        log.add(key + "|" + model);
                        r = rules.get(key + "|" + model);
                        if (r == null) r = rules.get(key + "|*");
                        if (r == null) r = rules.get("*|" + model);
                        if (r == null) r = fallback;
                    }
                    byte[] out = r.body.getBytes(StandardCharsets.UTF_8);
                    ex.getResponseHeaders().add("content-type", "application/json");
                    ex.sendResponseHeaders(r.code, out.length);
                    try (OutputStream os = ex.getResponseBody()) {
                        os.write(out);
                    }
                }
            });
            server.start();
            base = "http://127.0.0.1:" + server.getAddress().getPort();
        }

        void stop() {
            server.stop(0);
        }

        int count(String key) {
            int n = 0;
            synchronized (log) {
                for (String s : log) if (s.startsWith(key + "|")) n++;
            }
            return n;
        }

        int count(String key, String model) {
            int n = 0;
            synchronized (log) {
                for (String s : log) if (s.equals(key + "|" + model)) n++;
            }
            return n;
        }
    }

    static AiRotation.Attempt http(final String base) {
        return new AiRotation.Attempt() {
            @Override
            public AiRotation.Reply call(String key, String model) throws Exception {
                URL u = java.net.URI.create(base + "/v1beta/models/" + model + ":generateContent").toURL();
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(2000);
                c.setReadTimeout(5000);
                c.setRequestProperty("x-goog-api-key", key);
                c.setRequestProperty("content-type", "application/json");
                c.getOutputStream().write("{\"contents\":[]}".getBytes(StandardCharsets.UTF_8));
                int code = c.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
                String text = "";
                if (is != null) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    is.transferTo(bos);
                    text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                }
                if (code >= 200 && code < 300) {
                    Matcher m = Pattern.compile("\"text\"\\s*:\\s*\"([^\"]+)\"").matcher(text);
                    return m.find() ? AiRotation.Reply.ok(m.group(1)) : AiRotation.Reply.empty();
                }
                return AiRotation.Reply.http(code, text);
            }
        };
    }

    static final class MemStore implements KeyLimits.Store {
        String data = "";

        @Override
        public String load() {
            return data;
        }

        @Override
        public void save(String d) {
            data = d;
        }
    }

    static final class FakeClock implements AiRotation.Clock {
        long t;

        FakeClock(long t) {
            this.t = t;
        }

        @Override
        public long now() {
            return t;
        }
    }

    static List<String> keys(String... k) {
        List<String> l = new ArrayList<String>();
        Collections.addAll(l, k);
        return l;
    }

    static long laMidnight(long now) {
        ZoneId la = ZoneId.of("America/Los_Angeles");
        ZonedDateTime z = Instant.ofEpochMilli(now).atZone(la);
        return z.toLocalDate().plusDays(1).atStartOfDay(la).toInstant().toEpochMilli();
    }

    // ------------------------------------------------------------------ sinovlar

    public static void main(String[] args) throws Exception {
        testVerdicts();
        testPacificMidnight();
        testDailyRotation();
        testInvalidKey();
        testAqUnsupported();
        testOverloadedModel();
        testMissingModel();
        testBadRequestAndNetwork();
        testMinuteLimit();
        testEmptyAnswers();
        testOtherProviders();
        testServerErrorsEverywhere();
        System.out.println();
        System.out.println("Natija: " + pass + " ta o'tdi, " + fail + " ta xato.");
        System.exit(fail == 0 ? 0 : 1);
    }

    static void testVerdicts() {
        System.out.println("[1] Gemini javoblarini tahlil qilish (ApiVerdict)");
        long now = 1_800_000_000_000L;
        ApiVerdict day = ApiVerdict.of("gemini", 429, DAY);
        eq(ApiVerdict.LIMIT_DAY, day.kind, "kunlik limit (PerDay) tanildi, retryDelay bo'lsa ham");
        eq(laMidnight(now), now + day.blockMs(now), "kunlik limit Tinch okeani yarim tunigacha to'siqlanadi");
        ApiVerdict min = ApiVerdict.of("gemini", 429, MINUTE);
        eq(ApiVerdict.LIMIT_MINUTE, min.kind, "daqiqalik limit (PerMinute) tanildi");
        eq(33000L, min.retryMs, "retryDelay 33s o'qildi");
        eq(34000L, min.blockMs(now), "daqiqalik to'siq = kutish + 1 soniya");
        eq(ApiVerdict.LIMIT_DAY, ApiVerdict.of("gemini", 429, ZERO).kind, "limit 0 (bepul rejim yo'q) kunlik deb olindi");
        eq(ApiVerdict.KEY_INVALID, ApiVerdict.of("gemini", 400, BAD_KEY).kind, "noto'g'ri kalit (400 API_KEY_INVALID)");
        ApiVerdict aq = ApiVerdict.of("gemini", 401, AQ_UNSUPPORTED);
        eq(ApiVerdict.KEY_INVALID, aq.kind, "401 ACCESS_TOKEN_TYPE_UNSUPPORTED: kalit rad etildi");
        eq(ApiVerdict.DETAIL_AQ_UNSUPPORTED, aq.detail, "AQ. kalit tafsiloti belgilandi");
        eq(ApiVerdict.SERVER, ApiVerdict.of("gemini", 503, OVERLOADED).kind, "503 xizmat band");
        eq(ApiVerdict.MODEL, ApiVerdict.of("gemini", 404, NOT_FOUND).kind, "404 model topilmadi");
        eq(ApiVerdict.OTHER, ApiVerdict.of("gemini", 400, BAD_REQUEST).kind, "400 noto'g'ri so'rov kalitga bog'lanmadi");
        eq(ApiVerdict.OK, ApiVerdict.of("gemini", 200, "").kind, "200 muvaffaqiyat");
    }

    static void testPacificMidnight() {
        System.out.println("[2] Google kunlik limiti yangilanadigan payt (yozgi/qishki vaqt bilan)");
        long[] samples = {
            Instant.parse("2026-11-22T12:00:00Z").toEpochMilli(), // qish (PST)
            Instant.parse("2026-07-01T12:00:00Z").toEpochMilli(), // yoz (PDT)
            Instant.parse("2026-11-01T08:30:00Z").toEpochMilli(), // yozgi vaqt tugaydigan kun
            Instant.parse("2027-03-14T09:30:00Z").toEpochMilli(), // yozgi vaqt boshlanadigan kun
            Instant.parse("2026-11-23T07:59:59Z").toEpochMilli(), // yarim tundan 1 soniya oldin
        };
        for (long s : samples) {
            eq(laMidnight(s), ApiVerdict.nextPacificMidnight(s), "yarim tun: " + Instant.ofEpochMilli(s));
        }
    }

    static void testDailyRotation() throws Exception {
        System.out.println("[3] Kunlik limit tugasa keyingi kalit va zaxira modelga o'tish");
        Mock mock = new Mock();
        try {
            MemStore store = new MemStore();
            KeyLimits limits = new KeyLimits(store);
            long start = System.currentTimeMillis();
            FakeClock clock = new FakeClock(start);
            AiRotation.Attempt at = http(mock.base);
            List<String> ks = keys(K1, K2, K3);
            List<String> ms = keys(M1, M2);

            mock.rules.put(K1 + "|" + M1, new Resp(429, DAY));
            AiRotation.Outcome o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            check(o.ok, "1-kalit kunlik limitda: so'rov baribir muvaffaqiyatli bo'ldi");
            eq(1, o.keyIndex, "2-kalitga o'tildi");
            eq(M1, o.model, "asosiy modelda qoldi");
            eq(2, o.attempts, "ikki so'rov: 1-kalit (limit), 2-kalit (ok)");
            eq(laMidnight(start), limits.blockedUntil("gemini", K1, M1, start), "1-kalit asosiy modelda Tinch okeani yarim tunigacha to'siqlandi");
            eq(0L, limits.blockedUntil("gemini", K1, M2, start), "1-kalit zaxira modelda to'siqlanmadi (limit har model uchun alohida)");
            eq(0L, limits.blockedUntil("gemini", K2, M1, start), "2-kalit to'siqlanmadi");
            eq(KeyLimits.STATUS_LIMIT, limits.status(K1, start), "kalitlar ekrani 1-kalitni 'limitga yetgan' deb ko'rsatadi");

            int before = mock.count(K1);
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            check(o.ok && o.keyIndex == 1, "ikkinchi so'rov: darrov 2-kalit bilan");
            eq(1, o.attempts, "faqat bitta so'rov (1-kalitga behuda so'rov yuborilmadi)");
            eq(before, mock.count(K1), "1-kalitga tarmoq so'rovi yuborilmagan");

            // 2-kalit tugadi, 3-kalit hali sog'lom: asosiy modelda 3-kalitga o'tadi (zaxira modelga shoshilmaydi)
            mock.rules.put(K2 + "|" + M1, new Resp(429, DAY));
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            check(o.ok, "2-kalit ham tugadi: natija baribir keldi");
            eq(2, o.keyIndex, "asosiy modelda 3-kalitga o'tildi");
            eq(M1, o.model, "zaxira modelga shoshilmadi: asosiy model hali ishlaydi");
            // 3-kalit ham tugadi: endi hamma kalitning asosiy modelda limiti yo'q, zaxira modelga o'tadi
            mock.rules.put(K3 + "|" + M1, new Resp(429, DAY));
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            check(o.ok, "hamma kalitning asosiy model limiti tugadi: natija baribir keldi");
            eq(M2, o.model, "zaxira modelga o'tildi");
            eq(0, o.keyIndex, "zaxira modelda 1-kalit ishladi");
            eq(2, o.attempts, "asosiy modelda faqat tugamagan 3-kalit sinaldi, zaxirada 1-kalit ishladi");

            mock.fallback = new Resp(429, DAY);
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            check(!o.ok, "hamma kalit va model tugadi: muvaffaqiyatsiz");
            eq(AiRotation.FAIL_LIMIT, o.failure, "sabab: limit");
            check(o.dailyLimit, "kunlik limit ekani aniqlandi");
            eq(laMidnight(start), o.retryAtMs, "qayta urinish vaqti = Tinch okeani yarim tuni");

            int sent = mock.log.size();
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            check(!o.ok && o.failure == AiRotation.FAIL_LIMIT, "hammasi to'silgan: tez muvaffaqiyatsiz");
            eq(1, o.attempts, "faqat bitta sinov so'rovi (limit tiklanganmi?)");
            eq(sent + 1, mock.log.size(), "serverga ortiqcha so'rov ketmadi");
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            eq(0, o.attempts, "darhol qayta so'ralsa, tarmoqqa umuman chiqmaydi");
            eq(sent + 1, mock.log.size(), "serverga yana so'rov ketmadi");

            clock.t = start + 11 * 60_000L;
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            eq(1, o.attempts, "10 daqiqadan keyin yana bitta sinov so'rovi");

            // Saqlash: ilova qayta ishga tushsa ham to'siq yo'qolmaydi, kalitning o'zi esa saqlanmaydi
            KeyLimits reloaded = new KeyLimits(store);
            check(reloaded.blockedUntil("gemini", K2, M1, clock.t) > clock.t, "ilova qayta ishga tushgandan keyin ham to'siq saqlangan");
            check(!store.data.contains("TEST_KEY") && !store.data.contains("AQ."), "saqlangan matnda kalit yo'q (faqat qisqa iz)");

            // Limit tiklangandan keyin (Tinch okeani yarim tunidan o'tgach) tizim o'zi tuzaladi
            mock.fallback = new Resp(200, OK_BODY);
            mock.rules.clear();
            clock.t = laMidnight(start) + 1000L;
            o = AiRotation.run("gemini", ks, ms, limits, clock, at);
            check(o.ok, "yarim tundan keyin so'rov yana muvaffaqiyatli");
            eq(0, o.keyIndex, "yana 1-kalitdan boshlandi");
            eq(M1, o.model, "yana asosiy modeldan boshlandi");
            eq(1, o.attempts, "bitta so'rov bilan");
            check(mock.sawKeyHeader, "hamma so'rovda x-goog-api-key sarlavhasi bor edi (AQ. va AIza kalitlar bilan)");
        } finally {
            mock.stop();
        }
    }

    static void testInvalidKey() throws Exception {
        System.out.println("[4] Noto'g'ri kalit: o'tkazib yuboriladi va keyingi kalit ishlatiladi");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            long start = System.currentTimeMillis();
            FakeClock clock = new FakeClock(start);
            mock.rules.put(K1 + "|*", new Resp(400, BAD_KEY));
            List<String> ks = keys(K1, K2);
            List<String> ms = keys(M1, M2);
            AiRotation.Outcome o = AiRotation.run("gemini", ks, ms, limits, clock, http(mock.base));
            check(o.ok && o.keyIndex == 1, "yaroqsiz kalitdan keyin 2-kalit ishladi");
            eq(KeyLimits.STATUS_INVALID, limits.status(K1, start), "kalitlar ekrani 'rad etilgan' deb ko'rsatadi");
            check(limits.blockedUntil("gemini", K1, "boshqa-model", start) > start, "yaroqsiz kalit hamma modelda to'siqlandi");
            int n = mock.count(K1);
            AiRotation.run("gemini", ks, ms, limits, clock, http(mock.base));
            eq(n, mock.count(K1), "yaroqsiz kalitga qayta so'rov yuborilmadi");
            clock.t = start + 11 * 60_000L;
            mock.rules.clear();
            o = AiRotation.run("gemini", ks, ms, limits, clock, http(mock.base));
            check(o.ok && o.keyIndex == 0, "10 daqiqadan keyin kalit qayta sinaldi (vaqtinchalik xato bo'lsa, tuzaladi)");
        } finally {
            mock.stop();
        }
    }

    static void testAqUnsupported() throws Exception {
        System.out.println("[5] Google «AQ.» kalitni qabul qilmasa: sababi aniq aytiladi");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            mock.fallback = new Resp(401, AQ_UNSUPPORTED);
            AiRotation.Outcome o = AiRotation.run("gemini", keys(K1, K2), keys(M1), limits, new FakeClock(System.currentTimeMillis()), http(mock.base));
            check(!o.ok, "muvaffaqiyatsiz");
            eq(AiRotation.FAIL_KEY_INVALID, o.failure, "sabab: kalit rad etildi");
            eq(ApiVerdict.DETAIL_AQ_UNSUPPORTED, o.detail, "tafsilot: ACCESS_TOKEN_TYPE_UNSUPPORTED");
            eq(2, o.attempts, "ikkala kalit ham sinab ko'rildi");
        } finally {
            mock.stop();
        }
    }

    static void testOverloadedModel() throws Exception {
        System.out.println("[6] Model band (503): zaxira modelga o'tadi, band model biroz dam oladi");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            long start = System.currentTimeMillis();
            FakeClock clock = new FakeClock(start);
            mock.rules.put("*|" + M1, new Resp(503, OVERLOADED));
            List<String> ks = keys(K1, K2);
            AiRotation.Outcome o = AiRotation.run("gemini", ks, keys(M1, M2), limits, clock, http(mock.base));
            check(o.ok, "503 dan keyin zaxira modelda javob keldi");
            eq(M2, o.model, "zaxira model ishlatildi");
            eq(2, o.attempts, "asosiy modelga bitta, zaxiraga bitta so'rov (hamma kalitni sinab o'tirmadi)");
            int n = mock.count(K1, M1) + mock.count(K2, M1);
            o = AiRotation.run("gemini", ks, keys(M1, M2), limits, clock, http(mock.base));
            eq(1, o.attempts, "band model dam olayotganda darrov zaxira modelga o'tadi");
            eq(n, mock.count(K1, M1) + mock.count(K2, M1), "band modelga so'rov yuborilmadi");
            check(limits.status(K1, start) == KeyLimits.STATUS_OK, "503 kalitni 'buzuq' deb belgilamaydi");
            clock.t = start + 25_000L;
            mock.rules.clear();
            o = AiRotation.run("gemini", ks, keys(M1, M2), limits, clock, http(mock.base));
            eq(M1, o.model, "20 soniyadan keyin asosiy model qayta sinaldi");
        } finally {
            mock.stop();
        }
    }

    static void testMissingModel() throws Exception {
        System.out.println("[7] Model topilmasa (404): zaxira modelga o'tadi, kalit buzuq hisoblanmaydi");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            long start = System.currentTimeMillis();
            mock.rules.put("*|" + M1, new Resp(404, NOT_FOUND));
            AiRotation.Outcome o = AiRotation.run("gemini", keys(K1, K2), keys(M1, M2), limits, new FakeClock(start), http(mock.base));
            check(o.ok && o.model.equals(M2), "zaxira model ishladi");
            eq(2, o.attempts, "ikkinchi kalitga ham behuda so'rov yuborilmadi");
            eq(KeyLimits.STATUS_OK, limits.status(K1, start), "kalit buzuq deb belgilanmadi");
        } finally {
            mock.stop();
        }
    }

    static void testBadRequestAndNetwork() throws Exception {
        System.out.println("[8] Noto'g'ri so'rov va tarmoq xatosi: kalit almashtirilmaydi");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            long start = System.currentTimeMillis();
            mock.fallback = new Resp(400, BAD_REQUEST);
            AiRotation.Outcome o = AiRotation.run("gemini", keys(K1, K2, K3), keys(M1, M2), limits, new FakeClock(start), http(mock.base));
            eq(AiRotation.FAIL_REQUEST, o.failure, "sabab: noto'g'ri so'rov");
            eq(1, o.attempts, "darrov to'xtadi (boshqa kalit yordam bermaydi)");
            eq(0, limits.activeCount(start), "hech narsa to'siqlanmadi");
            String dead = mock.base;
            mock.stop();
            o = AiRotation.run("gemini", keys(K1, K2), keys(M1), limits, new FakeClock(start), http(dead));
            eq(AiRotation.FAIL_NETWORK, o.failure, "tarmoq uzilgan: sabab 'tarmoq'");
            eq(1, o.attempts, "tarmoq xatosida kalitlar bo'yicha aylanib o'tirmaydi");
            eq(0, limits.activeCount(start), "tarmoq xatosi kalitni to'siqlamaydi");
        } finally {
            mock.stop();
        }
    }

    static void testMinuteLimit() throws Exception {
        System.out.println("[9] Daqiqalik limit: qisqa to'siq, keyin kalit qayta ishlatiladi");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            long start = System.currentTimeMillis();
            FakeClock clock = new FakeClock(start);
            mock.rules.put(K1 + "|" + M1, new Resp(429, MINUTE));
            List<String> ks = keys(K1, K2);
            AiRotation.Outcome o = AiRotation.run("gemini", ks, keys(M1, M2), limits, clock, http(mock.base));
            check(o.ok && o.keyIndex == 1, "daqiqalik limitda 2-kalit ishladi");
            eq(start + 34000L, limits.blockedUntil("gemini", K1, M1, start), "1-kalit 34 soniyaga to'siqlandi");
            clock.t = start + 20_000L;
            o = AiRotation.run("gemini", ks, keys(M1, M2), limits, clock, http(mock.base));
            eq(1, o.keyIndex, "20 soniyadan keyin hali 2-kalit");
            mock.rules.clear();
            clock.t = start + 35_000L;
            o = AiRotation.run("gemini", ks, keys(M1, M2), limits, clock, http(mock.base));
            eq(0, o.keyIndex, "35 soniyadan keyin 1-kalit yana ishlatildi");
            // Ikkala kalit ham daqiqalik limitda: sababi 'limit', lekin kunlik emas
            mock.fallback = new Resp(429, MINUTE);
            KeyLimits fresh = new KeyLimits(new MemStore());
            o = AiRotation.run("gemini", ks, keys(M1), fresh, new FakeClock(start), http(mock.base));
            eq(AiRotation.FAIL_LIMIT, o.failure, "ikkalasi ham daqiqalik limitda: sabab 'limit'");
            check(!o.dailyLimit, "kunlik emasligi aniqlandi");
            eq(start + 34000L, o.retryAtMs, "qayta urinish vaqti 34 soniyadan keyin");
        } finally {
            mock.stop();
        }
    }

    static void testEmptyAnswers() throws Exception {
        System.out.println("[10] Javob bo'sh kelsa (200, lekin matn yo'q): zaxira model sinaladi");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            long start = System.currentTimeMillis();
            mock.rules.put("*|" + M1, new Resp(200, EMPTY_BODY));
            AiRotation.Outcome o = AiRotation.run("gemini", keys(K1, K2), keys(M1, M2), limits, new FakeClock(start), http(mock.base));
            check(o.ok && o.model.equals(M2), "bo'sh javobdan keyin zaxira model ishladi");
            eq(0, limits.activeCount(start), "bo'sh javob kalitni to'siqlamadi");
            mock.rules.put("*|" + M2, new Resp(200, EMPTY_BODY));
            o = AiRotation.run("gemini", keys(K1, K2), keys(M1, M2), limits, new FakeClock(start), http(mock.base));
            eq(AiRotation.FAIL_PARSE, o.failure, "ikkala model ham bo'sh: sabab 'javob tushunarsiz'");
        } finally {
            mock.stop();
        }
    }

    static void testOtherProviders() throws Exception {
        System.out.println("[11] Boshqa xizmatlar (ChatGPT, Claude) javoblari");
        String openaiQuota = "{\"error\":{\"message\":\"You exceeded your current quota, please check your plan and billing details.\","
                + "\"type\":\"insufficient_quota\",\"code\":\"insufficient_quota\"}}";
        eq(ApiVerdict.CREDIT, ApiVerdict.of("openai", 429, openaiQuota).kind, "ChatGPT: hisobda mablag' tugagan (429 insufficient_quota)");
        String openaiRate = "{\"error\":{\"message\":\"Rate limit reached for gpt in organization on requests per min. Please try again in 20ms.\","
                + "\"type\":\"requests\",\"code\":\"rate_limit_exceeded\"}}";
        eq(ApiVerdict.LIMIT_MINUTE, ApiVerdict.of("openai", 429, openaiRate).kind, "ChatGPT: daqiqalik limit");
        String claudeKey = "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}";
        eq(ApiVerdict.KEY_INVALID, ApiVerdict.of("anthropic", 401, claudeKey).kind, "Claude: kalit noto'g'ri");
        String claudeCredit = "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Your credit balance is too low to access the Anthropic API.\"}}";
        eq(ApiVerdict.CREDIT, ApiVerdict.of("anthropic", 400, claudeCredit).kind, "Claude: hisobda kredit yo'q (400)");
        eq(ApiVerdict.LIMIT_MINUTE, ApiVerdict.of("anthropic", 429, "{\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\",\"message\":\"Number of request tokens has exceeded your per-minute rate limit\"}}").kind, "Claude: daqiqalik limit");

        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            mock.rules.put(K1 + "|*", new Resp(429, openaiQuota));
            AiRotation.Outcome o = AiRotation.run("openai", keys(K1, K2), keys(M1), limits, new FakeClock(System.currentTimeMillis()), http(mock.base));
            check(o.ok && o.keyIndex == 1, "ChatGPT hisobi tugagan kalitdan keyingisiga o'tildi");
        } finally {
            mock.stop();
        }
    }

    static void testServerErrorsEverywhere() throws Exception {
        System.out.println("[12] Hamma joyda xizmat xatosi / kalit yo'q");
        Mock mock = new Mock();
        try {
            KeyLimits limits = new KeyLimits(new MemStore());
            mock.fallback = new Resp(500, "{\"error\":{\"code\":500,\"message\":\"Internal error\",\"status\":\"INTERNAL\"}}");
            AiRotation.Outcome o = AiRotation.run("gemini", keys(K1, K2), keys(M1, M2), limits, new FakeClock(System.currentTimeMillis()), http(mock.base));
            eq(AiRotation.FAIL_SERVER, o.failure, "xizmat xatosi: sabab 'xizmat'");
            eq(2, o.attempts, "har bir modelga bittadan so'rov");
            o = AiRotation.run("gemini", new ArrayList<String>(), keys(M1), limits, new FakeClock(0L), http(mock.base));
            eq(AiRotation.FAIL_NO_KEYS, o.failure, "kalit yo'q: sabab 'kalit yo'q'");
        } finally {
            mock.stop();
        }
    }
}
