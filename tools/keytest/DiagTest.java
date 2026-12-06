import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import uz.ekranoquvchi.kalitlar.ApiVerdict;
import uz.ekranoquvchi.kalitlar.KeyDiagnostics;
import uz.ekranoquvchi.kalitlar.Redact;

/**
 * Kalit imkoniyatlarini sinash moduli (KeyDiagnostics) sinovi: 127.0.0.1 dagi soxta Gemini, Claude va ChatGPT serveriga
 * haqiqiy HTTP so'rovlar yuboradi. Internet va haqiqiy kalit kerak emas.
 */
public class DiagTest {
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

    static final String KEY = "AQ.TEST_KEY_ONE_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    static final String MODELS = "{\"models\":[{\"name\":\"models/gemini-3.6-flash\"},{\"name\":\"models/gemini-3.8-flash-tts\"},"
            + "{\"name\":\"models/gemini-3.1-flash-image\"},{\"name\":\"models/gemini-3.8-live\"}]}";
    static final String TEXT_OK = "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Xayrli tong, qalaysiz?\"}]}}]}";
    static final String AUDIO_OK = "{\"candidates\":[{\"content\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/L16;codec=pcm;rate=24000\",\"data\":\"AAAAAAAA\"}}]}}]}";
    static final String IMAGE_OK = "{\"candidates\":[{\"content\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"image/png\",\"data\":\"iVBORw0KGgo=\"}}]}}]}";
    static final String DAY = "{\"error\":{\"code\":429,\"message\":\"You exceeded your current quota.\",\"status\":\"RESOURCE_EXHAUSTED\",\"details\":["
            + "{\"@type\":\"type.googleapis.com/google.rpc.QuotaFailure\",\"violations\":[{\"quotaId\":\"GenerateRequestsPerDayPerProjectPerModel-FreeTier\",\"quotaValue\":\"10\"}]}]}}";

    static final class Resp {
        final int code;
        final String body;

        Resp(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    interface Rule {
        Resp handle(String method, String path, String key, String body);
    }

    static final class Req {
        final String method;
        final String path;
        final String key;
        final String body;

        Req(String method, String path, String key, String body) {
            this.method = method;
            this.path = path;
            this.key = key;
            this.body = body;
        }
    }

    static final class Mock {
        final HttpServer server;
        final String base;
        final List<Req> log = Collections.synchronizedList(new ArrayList<Req>());
        volatile Rule rule;

        Mock(Rule rule) throws IOException {
            this.rule = rule;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", new HttpHandler() {
                @Override
                public void handle(HttpExchange ex) throws IOException {
                    String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    String key = ex.getRequestHeaders().getFirst("x-goog-api-key");
                    if (key == null) key = ex.getRequestHeaders().getFirst("x-api-key");
                    if (key == null) {
                        String a = ex.getRequestHeaders().getFirst("Authorization");
                        if (a != null && a.startsWith("Bearer ")) key = a.substring(7);
                    }
                    String path = ex.getRequestURI().getRawPath()
                            + (ex.getRequestURI().getRawQuery() == null ? "" : "?" + ex.getRequestURI().getRawQuery());
                    log.add(new Req(ex.getRequestMethod(), path, key, body));
                    Resp r = Mock.this.rule.handle(ex.getRequestMethod(), path, key, body);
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

        Req findBody(String method, String pathPart, String bodyPart) {
            synchronized (log) {
                for (Req r : log) {
                    if (r.method.equals(method) && r.path.contains(pathPart) && r.body.contains(bodyPart)) return r;
                }
            }
            return null;
        }

        Req find(String method, String pathPart) {
            synchronized (log) {
                for (Req r : log) if (r.method.equals(method) && r.path.contains(pathPart)) return r;
            }
            return null;
        }
    }

    /** Hammasi yaxshi ishlaydigan Gemini. */
    static final Rule HEALTHY = new Rule() {
        @Override
        public Resp handle(String method, String path, String key, String body) {
            if (path.startsWith("/v1beta/models?")) return new Resp(200, MODELS);
            if (path.startsWith("/v1beta/files")) return new Resp(200, "{}");
            if (body.contains("\"AUDIO\"")) return new Resp(200, AUDIO_OK);
            if (body.contains("\"IMAGE\"")) return new Resp(200, IMAGE_OK);
            return new Resp(200, TEXT_OK);
        }
    };

    static KeyDiagnostics.Config cfg(String base) {
        KeyDiagnostics.Config c = new KeyDiagnostics.Config();
        c.geminiBase = base + "/v1beta";
        c.claudeUrl = base + "/v1/messages";
        c.openaiUrl = base + "/v1/chat/completions";
        c.xaiUrl = base + "/xai/chat/completions";
        c.customUrl = base + "/custom/chat/completions";
        c.textModel = "gemini-3.6-flash";
        c.connectMs = 2000;
        c.readMs = 5000;
        return c;
    }

    static KeyDiagnostics.Item get(List<KeyDiagnostics.Item> items, String id) {
        for (KeyDiagnostics.Item i : items) if (i.id.equals(id)) return i;
        return null;
    }

    public static void main(String[] args) throws Exception {
        testMedia();
        testFullSuccess();
        testQuickMode();
        testKeyRejected();
        testPerFeatureFailures();
        testModelSelection();
        testThinkingFallback();
        testNetwork();
        testOtherProviders();
        testZeroQuota();
        testRedact();
        System.out.println();
        System.out.println("Natija: " + pass + " ta o'tdi, " + fail + " ta xato.");
        System.exit(fail == 0 ? 0 : 1);
    }

    static void testMedia() throws Exception {
        System.out.println("[1] Sinov uchun yaratiladigan rasm va ovoz yaroqlimi");
        Mock mock = new Mock(HEALTHY);
        try {
            KeyDiagnostics.run("gemini", KEY, true, cfg(mock.base), null);
            Req vision = null;
            Req audio = null;
            synchronized (mock.log) {
                for (Req r : mock.log) {
                    if (r.body.contains("image/png") && r.body.contains("inline_data")) vision = r;
                    if (r.body.contains("audio/wav")) audio = r;
                }
            }
            check(vision != null, "rasm so'rovi yuborildi");
            Matcher m = Pattern.compile("\"data\":\"([A-Za-z0-9+/=]+)\"").matcher(vision.body);
            check(m.find(), "rasm base64 shaklida");
            byte[] png = Base64.getDecoder().decode(m.group(1));
            java.awt.image.BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
            check(img != null && img.getWidth() == 96 && img.getHeight() == 96, "PNG to'g'ri ochiladi (96x96)");
            int center = img.getRGB(48, 38) & 0xFFFFFF;
            eq(0xDC1E1E, center, "rasm markazida qizil doira bor");
            eq(0xFFFFFF, img.getRGB(2, 2) & 0xFFFFFF, "rasm foni oq");
            check(audio != null, "audio so'rovi yuborildi");
            Matcher am = Pattern.compile("\"data\":\"([A-Za-z0-9+/=]+)\"").matcher(audio.body);
            check(am.find(), "audio base64 shaklida");
            byte[] wav = Base64.getDecoder().decode(am.group(1));
            AudioInputStream ais = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav));
            eq(16000f, ais.getFormat().getSampleRate(), "WAV: 16 kHz");
            eq(1, ais.getFormat().getChannels(), "WAV: mono");
            eq(16, ais.getFormat().getSampleSizeInBits(), "WAV: 16 bit");
            eq(9600L, ais.getFrameLength(), "WAV: 0,6 soniya");
        } finally {
            mock.stop();
        }
    }

    static void testFullSuccess() throws Exception {
        System.out.println("[2] To'liq sinash: hamma imkoniyat ishlaydigan kalit");
        Mock mock = new Mock(HEALTHY);
        try {
            final List<String> order = new ArrayList<String>();
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, true, cfg(mock.base), new KeyDiagnostics.Listener() {
                @Override
                public void onItem(KeyDiagnostics.Item item) {
                    order.add(item.id);
                }
            });
            eq(7, items.size(), "7 ta tekshiruv: tekshiruv, matn, rasm, ovoz, rasm yaratish, audio, fayl");
            boolean allOk = true;
            for (KeyDiagnostics.Item i : items) if (!i.ok()) allOk = false;
            check(allOk, "hammasi 'ishlayapti'");
            eq("[list, text, vision, tts, image, audio, files]", order.toString(), "natijalar tayyor bo'lishi bilan, shu tartibda berildi");
            synchronized (mock.log) {
                boolean headers = true;
                for (Req r : mock.log) if (!KEY.equals(r.key)) headers = false;
                check(headers, "hamma so'rovda kalit x-goog-api-key sarlavhasida (manzilda emas)");
                boolean urlClean = true;
                for (Req r : mock.log) if (r.path.contains("key=") || r.path.contains("AQ.")) urlClean = false;
                check(urlClean, "kalit manzilga (URL) yozilmagan");
            }
            Req text = mock.find("POST", "/models/gemini-3.6-flash:generateContent");
            check(text != null && text.body.contains("\"thinkingLevel\":\"low\""), "Gemini 3.x uchun fikrlash darajasi 'low' qo'yildi (tez javob)");
            Req tts = mock.find("POST", "/models/gemini-3.8-flash-tts:generateContent");
            check(tts != null && tts.body.contains("\"voiceConfig\":{\"voice\":\"Charon\"}") && tts.body.contains("\"AUDIO\""),
                    "Gemini 3.8 ovoz so'rovi to'g'ri tuzilmada (voiceConfig.voice)");
            Req image = mock.find("POST", "/models/gemini-3.1-flash-image:generateContent");
            check(image != null && image.body.contains("\"responseModalities\":[\"TEXT\",\"IMAGE\"]"), "rasm yaratish so'rovi to'g'ri tuzilmada");
            check(mock.find("GET", "/v1beta/files?pageSize=1") != null, "Files API ga kirish tekshirildi");
        } finally {
            mock.stop();
        }
    }

    static void testQuickMode() throws Exception {
        System.out.println("[3] Tez sinash: faqat tekshiruv, matn va rasm");
        Mock mock = new Mock(HEALTHY);
        try {
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, false, cfg(mock.base), null);
            eq(3, items.size(), "3 ta tekshiruv");
            check(mock.find("POST", "gemini-3.8-flash-tts") == null, "ovoz yaratilmadi (limit sarflanmadi)");
            check(mock.find("POST", "gemini-3.1-flash-image") == null, "rasm yaratilmadi (limit sarflanmadi)");
        } finally {
            mock.stop();
        }
    }

    static void testKeyRejected() throws Exception {
        System.out.println("[4] Kalit rad etilsa: aniq sabab, ortiqcha so'rov yo'q");
        Mock mock = new Mock(new Rule() {
            @Override
            public Resp handle(String m, String p, String k, String b) {
                return new Resp(400, "{\"error\":{\"code\":400,\"message\":\"API key not valid. Please pass a valid API key. (received " + KEY + ")\",\"status\":\"INVALID_ARGUMENT\"}}");
            }
        });
        try {
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, true, cfg(mock.base), null);
            eq(1, items.size(), "faqat tekshiruv natijasi (qolganlari ma'nosiz)");
            eq(KeyDiagnostics.KEY_INVALID, items.get(0).status, "sabab: kalit noto'g'ri");
            check(!items.get(0).detail.contains("TEST_KEY"), "xato matnidan kalit yashirildi: " + items.get(0).detail);
            eq(1, mock.log.size(), "serverga bitta so'rov yuborildi");
        } finally {
            mock.stop();
        }
        Mock aq = new Mock(new Rule() {
            @Override
            public Resp handle(String m, String p, String k, String b) {
                return new Resp(401, "{\"error\":{\"code\":401,\"message\":\"Request had invalid authentication credentials.\",\"status\":\"UNAUTHENTICATED\","
                        + "\"details\":[{\"reason\":\"ACCESS_TOKEN_TYPE_UNSUPPORTED\"}]}}");
            }
        });
        try {
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, false, cfg(aq.base), null);
            eq(KeyDiagnostics.KEY_AQ, items.get(0).status, "AQ. kalit qabul qilinmasa: alohida sabab (ACCESS_TOKEN_TYPE_UNSUPPORTED)");
        } finally {
            aq.stop();
        }
    }

    static void testPerFeatureFailures() throws Exception {
        System.out.println("[5] Bitta imkoniyat ishlamasa, qolganlari baribir tekshiriladi");
        Mock mock = new Mock(new Rule() {
            @Override
            public Resp handle(String method, String path, String key, String body) {
                if (path.contains("gemini-3.8-flash-tts")) return new Resp(429, DAY);
                if (path.contains("gemini-3.1-flash-image")) {
                    return new Resp(403, "{\"error\":{\"code\":403,\"message\":\"Image generation is not available on the free tier.\",\"status\":\"PERMISSION_DENIED\"}}");
                }
                return HEALTHY.handle(method, path, key, body);
            }
        });
        try {
            long before = System.currentTimeMillis();
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, true, cfg(mock.base), null);
            eq(7, items.size(), "hamma 7 tekshiruv bajarildi");
            KeyDiagnostics.Item tts = get(items, "tts");
            eq(KeyDiagnostics.LIMIT_DAY, tts.status, "ovoz: kunlik limit tugagan");
            long expected = ApiVerdict.nextPacificMidnight(before);
            check(Math.abs(tts.retryAtMs - expected) < 5000L, "tiklanish vaqti Tinch okeani yarim tuni");
            eq(KeyDiagnostics.NO_ACCESS, get(items, "image").status, "rasm yaratish: kalit yaroqli, lekin ruxsat yo'q (403)");
            check(get(items, "text").ok() && get(items, "vision").ok() && get(items, "audio").ok() && get(items, "files").ok(),
                    "matn, rasm tavsifi, audio, fayl: ishlayapti");
        } finally {
            mock.stop();
        }
    }

    static void testZeroQuota() throws Exception {
        System.out.println("[11] Limit nol: bepul rejimda berilmaydigan imkoniyat kunlik limitdan ajratiladi");
        final String zero = "{\"error\":{\"code\":429,\"message\":\"You exceeded your current quota. * Quota exceeded for metric: "
                + "generativelanguage.googleapis.com/generate_content_free_tier_requests, limit: 0, model: gemini-3.1-flash-image\","
                + "\"status\":\"RESOURCE_EXHAUSTED\",\"details\":[{\"@type\":\"type.googleapis.com/google.rpc.QuotaFailure\","
                + "\"violations\":[{\"quotaId\":\"GenerateRequestsPerDayPerProjectPerModel-FreeTier\",\"quotaValue\":\"0\"}]}]}}";
        Mock mock = new Mock(new Rule() {
            @Override
            public Resp handle(String method, String path, String key, String body) {
                if (path.contains("gemini-3.1-flash-image")) return new Resp(429, zero);
                if (path.contains("gemini-3.8-flash-tts")) return new Resp(429, DAY);
                return HEALTHY.handle(method, path, key, body);
            }
        });
        try {
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, true, cfg(mock.base), null);
            KeyDiagnostics.Item image = get(items, "image");
            eq(KeyDiagnostics.NO_QUOTA, image.status, "rasm yaratish: limit nol, bepul rejimda berilmaydi");
            eq(0L, image.retryAtMs, "kutish vaqti berilmaydi (kutish yordam bermaydi)");
            eq(KeyDiagnostics.LIMIT_DAY, get(items, "tts").status, "oddiy kunlik limit (nol emas) o'zgarishsiz qoldi");
            check(get(items, "tts").retryAtMs > 0L, "kunlik limitda tiklanish vaqti bor");
        } finally {
            mock.stop();
        }
    }

    static void testModelSelection() throws Exception {
        System.out.println("[6] Kalit ruxsat bergan modellar ichidan mosini tanlash");
        final String legacyList = "{\"models\":[{\"name\":\"models/gemini-3.6-flash\"},{\"name\":\"models/gemini-2.5-flash-preview-tts\"}]}";
        Mock mock = new Mock(new Rule() {
            @Override
            public Resp handle(String method, String path, String key, String body) {
                if (path.startsWith("/v1beta/models?")) return new Resp(200, legacyList);
                return HEALTHY.handle(method, path, key, body);
            }
        });
        try {
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, true, cfg(mock.base), null);
            KeyDiagnostics.Item tts = get(items, "tts");
            check(tts.ok() && tts.model.equals("gemini-2.5-flash-preview-tts"), "3.8 ovoz modeli yo'q: ro'yxatdagi mos ovoz modeli tanlandi");
            Req r = mock.find("POST", "gemini-2.5-flash-preview-tts");
            check(r != null && r.body.contains("\"prebuiltVoiceConfig\":{\"voiceName\":\"Charon\"}"), "eski ovoz modeli uchun eski tuzilma ishlatildi");
            KeyDiagnostics.Item image = get(items, "image");
            eq(KeyDiagnostics.MODEL, image.status, "rasm modeli ro'yxatda yo'q: 'model topilmadi' deyiladi (behuda so'rov yuborilmaydi)");
            check(mock.find("POST", "flash-image") == null, "mavjud bo'lmagan rasm modeliga so'rov yuborilmadi");
        } finally {
            mock.stop();
        }
    }

    static void testThinkingFallback() throws Exception {
        System.out.println("[7] Model 'fikrlash' sozlamasini qabul qilmasa, usiz qayta yuboriladi");
        Mock mock = new Mock(new Rule() {
            @Override
            public Resp handle(String method, String path, String key, String body) {
                if (path.contains(":generateContent") && body.contains("thinkingConfig")) {
                    return new Resp(400, "{\"error\":{\"code\":400,\"message\":\"Thinking level is not supported for this model.\",\"status\":\"INVALID_ARGUMENT\"}}");
                }
                return HEALTHY.handle(method, path, key, body);
            }
        });
        try {
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, false, cfg(mock.base), null);
            check(get(items, "text").ok() && get(items, "vision").ok(), "matn va rasm tavsifi usiz qayta yuborilib, ishladi");
        } finally {
            mock.stop();
        }
    }

    static void testNetwork() throws Exception {
        System.out.println("[8] Tarmoq yo'q");
        Mock mock = new Mock(HEALTHY);
        String base = mock.base;
        mock.stop();
        List<KeyDiagnostics.Item> items = KeyDiagnostics.run("gemini", KEY, true, cfg(base), null);
        eq(1, items.size(), "bitta natija");
        eq(KeyDiagnostics.NETWORK, items.get(0).status, "sabab: tarmoq");
    }

    static void testOtherProviders() throws Exception {
        System.out.println("[9] Claude, ChatGPT, Grok va boshqa xizmat kalitlarini sinash");
        Mock mock = new Mock(new Rule() {
            @Override
            public Resp handle(String method, String path, String key, String body) {
                if (path.equals("/v1/messages")) {
                    return new Resp(200, "{\"content\":[{\"type\":\"text\",\"text\":\"Xayrli tong\"}]}");
                }
                if (path.contains("chat/completions")) {
                    if (path.startsWith("/xai/")) {
                        return new Resp(401, "{\"error\":\"Incorrect API key provided\"}");
                    }
                    return new Resp(200, "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Xayrli tong\"}}]}");
                }
                return new Resp(404, "{}");
            }
        });
        try {
            KeyDiagnostics.Config c = cfg(mock.base);
            c.textModel = "claude-haiku-5-5";
            List<KeyDiagnostics.Item> items = KeyDiagnostics.run("anthropic", "sk-ant-TEST_aaaaaaaaaaaaaaaaaaaa", true, c, null);
            eq(2, items.size(), "Claude: matn va rasm");
            check(items.get(0).ok() && items.get(1).ok(), "Claude: ishlayapti");
            Req claude = mock.findBody("POST", "/v1/messages", "\"media_type\":\"image/png\"");
            check(claude != null && claude.key.startsWith("sk-ant-"), "Claude so'rovi to'g'ri tuzilmada (x-api-key sarlavhasi, base64 rasm)");

            c.textModel = "gpt-5.4-mini";
            items = KeyDiagnostics.run("openai", "sk-TEST_aaaaaaaaaaaaaaaaaaaaaaaa", true, c, null);
            check(items.size() == 2 && items.get(0).ok() && items.get(1).ok(), "ChatGPT: matn va rasm ishlayapti");
            Req gpt = mock.findBody("POST", "/v1/chat/completions", "data:image/png;base64,");
            check(gpt != null && !gpt.body.contains("max_tokens") && gpt.key.startsWith("sk-"), "ChatGPT so'rovi: rasm bor, max_tokens yo'q (yangi modellar uni rad etadi), Bearer kalit");

            c.textModel = "grok-4.7";
            items = KeyDiagnostics.run("xai", "xai-TEST_aaaaaaaaaaaaaaaaaaaaaaaa", true, c, null);
            eq(1, items.size(), "Grok kaliti noto'g'ri: bitta natija");
            eq(KeyDiagnostics.KEY_INVALID, items.get(0).status, "Grok: kalit noto'g'ri");

            c.textModel = "";
            items = KeyDiagnostics.run("custom", "k", true, c, null);
            eq(KeyDiagnostics.OTHER, items.get(0).status, "Boshqa xizmat: model kiritilmagan bo'lsa tushuntiriladi");
        } finally {
            mock.stop();
        }
    }

    static void testRedact() {
        System.out.println("[10] Jurnalga kalit tushib qolmasligi");
        String s = "x-goog-api-key: " + KEY + " va AIzaSyA1234567890abcdefghijk va sk-abcdefghijklmnopqrst, Bearer abc.def-123";
        String m = Redact.mask(s);
        check(!m.contains("TEST_KEY") && !m.contains("AIzaSy") && !m.contains("sk-abc") && !m.contains("abc.def"), "AQ., AIza, sk-, Bearer yashirildi: " + m);
        eq("", Redact.mask(null), "null bo'lsa bo'sh qator");
        eq("Oddiy matn", Redact.mask("Oddiy matn"), "oddiy matn o'zgarmadi");
        ZoneId.of("America/Los_Angeles");
        Instant.now();
    }
}
