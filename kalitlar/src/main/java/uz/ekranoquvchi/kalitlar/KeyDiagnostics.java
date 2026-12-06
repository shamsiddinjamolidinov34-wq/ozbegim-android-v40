package uz.ekranoquvchi.kalitlar;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Kalit bilan beriladigan imkoniyatlarni HAQIQATAN sinaydi: kalit yaroqliligi, matn (tarjima, savol-javob), rasm tavsifi,
 * ovoz yaratish, rasm yaratish, audiodan matn va fayl yuklash (video, katta PDF). Har bir tekshiruv alohida natija beradi:
 * ishlayaptimi, kunlik limit tugaganmi, kalit rad etilganmi va hokazo.
 *
 * Android'ga bog'liq emas (oddiy JVM'da soxta server bilan sinaladi: tools/keytest). Istisno chiqarmaydi.
 * So'rovlar juda kichik (bir necha so'z, 96x96 rasm, yarim soniyalik ovoz), lekin "to'liq" rejim ovoz va rasm yaratadi:
 * bu limitdan (pullik kalitda esa ozgina haqdan) sarflaydi.
 */
public final class KeyDiagnostics {
    private KeyDiagnostics() {
    }

    public static final int OK = 0;
    public static final int LIMIT_DAY = 1;
    public static final int LIMIT_MINUTE = 2;
    public static final int KEY_INVALID = 3;
    /** Google «AQ.» kalitni Gemini API'da qabul qilmadi (ACCESS_TOKEN_TYPE_UNSUPPORTED). */
    public static final int KEY_AQ = 4;
    public static final int CREDIT = 5;
    public static final int MODEL = 6;
    /** Kalit yaroqli, lekin shu imkoniyatga (modelga) ruxsat yo'q (HTTP 403). */
    public static final int NO_ACCESS = 7;
    public static final int NETWORK = 8;
    public static final int SERVER = 9;
    public static final int REGION = 10;
    public static final int OTHER = 11;
    public static final int SKIPPED = 12;
    /** Limit nol: bu imkoniyat (model) bepul rejimda berilmaydi. Kutish yordam bermaydi: hisobni to'lov rejimiga ulash kerak. */
    public static final int NO_QUOTA = 13;

    public static final String LIST = "list";
    public static final String TEXT = "text";
    public static final String VISION = "vision";
    public static final String TTS = "tts";
    public static final String IMAGE = "image";
    public static final String AUDIO = "audio";
    public static final String FILES = "files";

    /** Bitta tekshiruv natijasi. */
    public static final class Item {
        public final String id;
        public final int status;
        public final int code;
        public final String model;
        /** Limit tugagan bo'lsa: qayta ishlaydigan taxminiy vaqt (epoch ms), aks holda 0. */
        public final long retryAtMs;
        /** Xizmat xabaridan qisqa parcha (kalit yashirilgan); yo'q bo'lsa bo'sh. */
        public final String detail;

        public Item(String id, int status, int code, String model, long retryAtMs, String detail) {
            this.id = id;
            this.status = status;
            this.code = code;
            this.model = model == null ? "" : model;
            this.retryAtMs = retryAtMs;
            this.detail = detail == null ? "" : detail;
        }

        public boolean ok() {
            return status == OK;
        }

        @Override
        public String toString() {
            return id + "=" + status + " (HTTP " + code + (model.isEmpty() ? "" : ", " + model) + ")";
        }
    }

    public interface Listener {
        void onItem(Item item);
    }

    /** Manzillar va modellar. Standart qiymatlar haqiqiy xizmatlarniki; sinovda soxta server manzili beriladi. */
    public static final class Config {
        public String geminiBase = "https://generativelanguage.googleapis.com/v1beta";
        public String claudeUrl = "https://api.anthropic.com/v1/messages";
        public String openaiUrl = "https://api.openai.com/v1/chat/completions";
        public String xaiUrl = "https://api.x.ai/v1/chat/completions";
        /** "Boshqa xizmat": to'liq chat/completions manzili. */
        public String customUrl = "";
        /** Matn va rasm tavsifi uchun model (xizmatning tanlangan modeli). */
        public String textModel = "";
        public String ttsModel = "gemini-3.8-flash-tts";
        public String ttsVoice = "Charon";
        public String imageModel = "gemini-3.1-flash-image";
        public int connectMs = 15000;
        public int readMs = 90000;
    }

    private static final class Res {
        final int code;
        final String body;

        Res(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static final int MAX_BODY = 8 * 1024 * 1024;

    // KeyProviders (Kotlin) dagi bilan bir xil identifikatorlar: bu sinf Kotlin'siz ham kompilyatsiya bo'lib sinalishi uchun
    private static final String P_GEMINI = "gemini";
    private static final String P_ANTHROPIC = "anthropic";
    private static final String P_OPENAI = "openai";
    private static final String P_XAI = "xai";

    // ------------------------------------------------------------------ kirish nuqtasi

    /**
     * [provider] ("gemini", "anthropic", "openai", "xai", "custom") ning [key] kalitini sinaydi.
     * [full] = true bo'lsa, ovoz, rasm yaratish, audio va fayl yuklash ham tekshiriladi (Gemini uchun).
     * Har bir natija tayyor bo'lishi bilan [listener] ga beriladi (null bo'lishi mumkin) va ro'yxatda qaytariladi.
     */
    public static List<Item> run(String provider, String key, boolean full, Config cfg, Listener listener) {
        List<Item> out = new ArrayList<Item>();
        Config c = cfg == null ? new Config() : cfg;
        try {
            if (P_GEMINI.equals(provider)) {
                gemini(key, full, c, listener, out);
            } else {
                chat(provider, key, c, listener, out);
            }
        } catch (Throwable t) {
            add(out, listener, new Item(TEXT, OTHER, 0, "", 0L, Redact.mask(String.valueOf(t.getMessage()))));
        }
        return out;
    }

    private static void add(List<Item> out, Listener l, Item item) {
        out.add(item);
        if (l != null) {
            try {
                l.onItem(item);
            } catch (Throwable t) {
                // tinglovchi xatosi sinovni to'xtatmaydi
            }
        }
    }

    // ------------------------------------------------------------------ Gemini

    private static void gemini(String key, boolean full, Config c, Listener l, List<Item> out) {
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("x-goog-api-key", key);
        h.put("content-type", "application/json");

        // 1) Kalit yaroqlimi: modellar ro'yxati (limit sarflamaydi)
        List<String> models = new ArrayList<String>();
        Item list = request(P_GEMINI, LIST, "", "GET", c.geminiBase + "/models?pageSize=1000", h, null, c, false, false, models);
        add(out, l, list);
        if (!list.ok()) {
            // Kalit yaroqsiz yoki tarmoq yo'q: qolgan tekshiruvlar ma'nosiz. Limit bo'lsa ham davom etamiz.
            if (list.status != LIMIT_DAY && list.status != LIMIT_MINUTE && list.status != SERVER) return;
        }
        boolean verified = list.ok();
        String textModel = c.textModel.isEmpty() ? "gemini-3.6-flash" : c.textModel;

        // 2) Matn: tarjima va savol-javob
        add(out, l, geminiGenerate(TEXT, textModel, textBody(textModel), h, c, verified, false));

        // 3) Rasm tavsifi: ekran tavsifi, rasm tahlili, skanerlangan PDF
        add(out, l, geminiGenerate(VISION, textModel, visionBody(textModel), h, c, verified, false));

        if (!full) return;

        // 4) Bulutli ovoz
        String tts = pick(models, c.ttsModel, "tts");
        if (tts.isEmpty()) {
            add(out, l, new Item(TTS, MODEL, 404, c.ttsModel, 0L, ""));
        } else {
            add(out, l, geminiGenerate(TTS, tts, ttsBody(tts, c.ttsVoice), h, c, verified, true));
        }

        // 5) Rasm yaratish
        String image = pick(models, c.imageModel, "image");
        if (image.isEmpty()) {
            add(out, l, new Item(IMAGE, MODEL, 404, c.imageModel, 0L, ""));
        } else {
            add(out, l, geminiGenerate(IMAGE, image, imageBody(), h, c, verified, true));
        }

        // 6) Audiodan matn
        add(out, l, geminiGenerate(AUDIO, textModel, audioBody(textModel), h, c, verified, false));

        // 7) Fayl yuklash (video va katta PDF): Files API ga kirish
        add(out, l, request(P_GEMINI, FILES, "", "GET", c.geminiBase + "/files?pageSize=1", h, null, c, verified, false, null));
    }

    /** Taklif qilingan model ro'yxatda bo'lsa o'sha, bo'lmasa ro'yxatdagi mos birinchi model, ro'yxat bo'sh bo'lsa taklif qilingani. */
    private static String pick(List<String> available, String preferred, String needle) {
        if (available.isEmpty()) return preferred;
        for (String m : available) if (m.equals(preferred)) return preferred;
        for (String m : available) {
            String lower = m.toLowerCase(Locale.ROOT);
            if (lower.startsWith("gemini") && lower.contains(needle) && !lower.contains("live") && !lower.contains("imagen")) return m;
        }
        return "";
    }

    private static Item geminiGenerate(String id, String model, String body, Map<String, String> h, Config c, boolean verified,
                                       boolean needMedia) {
        String url = c.geminiBase + "/models/" + model + ":generateContent";
        Item first = request(P_GEMINI, id, model, "POST", url, h, body, c, verified, needMedia, null);
        if (first.status == OTHER && first.code == 400 && first.detail.toLowerCase(Locale.ROOT).contains("think")) {
            // Ba'zi modellar thinkingConfig ni qabul qilmaydi: usiz qayta yuboramiz (O'zbegim ham shunday qiladi)
            return request(P_GEMINI, id, model, "POST", url, h, stripThinking(body), c, verified, needMedia, null);
        }
        return first;
    }

    private static String thinking(String model) {
        String m = model.toLowerCase(Locale.ROOT);
        Matcher g = Pattern.compile("^gemini-(\\d+)").matcher(m);
        int major = g.find() ? Integer.parseInt(g.group(1)) : 0;
        if (m.endsWith("-latest") || major >= 3) return ",\"thinkingConfig\":{\"thinkingLevel\":\"low\"}";
        if (major == 2 && m.contains("flash")) return ",\"thinkingConfig\":{\"thinkingBudget\":0}";
        return "";
    }

    private static String stripThinking(String body) {
        return body.replaceAll(",\"thinkingConfig\":\\{[^}]*\\}", "");
    }

    private static String textBody(String model) {
        return "{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":" + q("Translate into Uzbek (Latin script). Reply with the translation only: Good morning, how are you?") + "}]}],"
                + "\"generationConfig\":{\"maxOutputTokens\":400" + thinking(model) + "}}";
    }

    private static String visionBody(String model) {
        return "{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":" + q("Describe this image in one short sentence.") + "},"
                + "{\"inline_data\":{\"mime_type\":\"image/png\",\"data\":\"" + b64(TestMedia.png()) + "\"}}]}],"
                + "\"generationConfig\":{\"maxOutputTokens\":400" + thinking(model) + "}}";
    }

    private static String audioBody(String model) {
        return "{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":" + q("Transcribe the speech in this audio. If there is no speech, reply: NO SPEECH") + "},"
                + "{\"inline_data\":{\"mime_type\":\"audio/wav\",\"data\":\"" + b64(TestMedia.wav()) + "\"}}]}],"
                + "\"generationConfig\":{\"maxOutputTokens\":400" + thinking(model) + "}}";
    }

    private static String imageBody() {
        return "{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":" + q("A simple red circle on a white background.") + "}]}],"
                + "\"generationConfig\":{\"responseModalities\":[\"TEXT\",\"IMAGE\"]}}";
    }

    /** O'zbegimning "Barchasi bittada" qismidagi ovoz so'rovi bilan bir xil tuzilma (Gemini 3.8 va eski modellar). */
    private static String ttsBody(String model, String voice) {
        String m = model.toLowerCase(Locale.ROOT);
        boolean legacy = m.contains("2.5") || m.contains("3.1") || m.contains("2.0");
        String voiceCfg = legacy
                ? "{\"prebuiltVoiceConfig\":{\"voiceName\":" + q(voice) + "}}"
                : "{\"voice\":" + q(voice) + "}";
        return "{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":" + q("Salom, bu sinov.") + "}]}],"
                + "\"generationConfig\":{\"responseModalities\":[\"AUDIO\"],\"speechConfig\":{\"voiceConfig\":" + voiceCfg + "}}}";
    }

    // ------------------------------------------------------------------ Claude, ChatGPT, Grok, boshqa xizmat

    private static void chat(String provider, String key, Config c, Listener l, List<Item> out) {
        Map<String, String> h = new LinkedHashMap<String, String>();
        String url;
        boolean claude = P_ANTHROPIC.equals(provider);
        if (claude) {
            h.put("x-api-key", key);
            h.put("anthropic-version", "2023-06-01");
            url = c.claudeUrl;
        } else {
            h.put("Authorization", "Bearer " + key);
            url = P_OPENAI.equals(provider) ? c.openaiUrl : P_XAI.equals(provider) ? c.xaiUrl : c.customUrl;
        }
        h.put("content-type", "application/json");
        if (url == null || url.isEmpty() || c.textModel.isEmpty()) {
            add(out, l, new Item(TEXT, OTHER, 0, c.textModel, 0L, "manzil yoki model kiritilmagan"));
            return;
        }
        String prompt = "Translate into Uzbek (Latin script). Reply with the translation only: Good morning, how are you?";
        String describe = "Describe this image in one short sentence.";
        String png = b64(TestMedia.png());

        String textBody;
        String visionBody;
        if (claude) {
            textBody = "{\"model\":" + q(c.textModel) + ",\"max_tokens\":200,\"messages\":[{\"role\":\"user\",\"content\":" + q(prompt) + "}]}";
            visionBody = "{\"model\":" + q(c.textModel) + ",\"max_tokens\":200,\"messages\":[{\"role\":\"user\",\"content\":["
                    + "{\"type\":\"image\",\"source\":{\"type\":\"base64\",\"media_type\":\"image/png\",\"data\":\"" + png + "\"}},"
                    + "{\"type\":\"text\",\"text\":" + q(describe) + "}]}]}";
        } else {
            textBody = "{\"model\":" + q(c.textModel) + ",\"messages\":[{\"role\":\"user\",\"content\":" + q(prompt) + "}]}";
            visionBody = "{\"model\":" + q(c.textModel) + ",\"messages\":[{\"role\":\"user\",\"content\":["
                    + "{\"type\":\"text\",\"text\":" + q(describe) + "},"
                    + "{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/png;base64," + png + "\"}}]}]}";
        }
        Item t = request(provider, TEXT, c.textModel, "POST", url, h, textBody, c, false, false, null);
        add(out, l, t);
        if (t.status == KEY_INVALID || t.status == KEY_AQ || t.status == NETWORK || t.status == CREDIT) return;
        add(out, l, request(provider, VISION, c.textModel, "POST", url, h, visionBody, c, true, false, null));
    }

    // ------------------------------------------------------------------ so'rov va natijani tahlil qilish

    /**
     * Bitta so'rov. [models] null bo'lmasa, javobdan model nomlari (models/ ... ) olinadi.
     * [needMedia] — javobda audio yoki rasm (inlineData) bo'lishi kerak; aks holda matn bo'lishi kerak (GET so'rovlarida talab yo'q).
     */
    private static Item request(String provider, String id, String model, String method, String url, Map<String, String> headers,
                                String body, Config c, boolean verified, boolean needMedia, List<String> models) {
        long now = System.currentTimeMillis();
        Res r;
        try {
            r = send(method, url, headers, body, c.connectMs, c.readMs);
        } catch (IOException e) {
            return new Item(id, NETWORK, 0, model, 0L, Redact.mask(String.valueOf(e.getMessage())));
        } catch (Throwable t) {
            return new Item(id, OTHER, 0, model, 0L, Redact.mask(String.valueOf(t.getMessage())));
        }
        if (r.code >= 200 && r.code < 300) {
            if (models != null) {
                Matcher m = Pattern.compile("\"name\"\\s*:\\s*\"models/([^\"]+)\"").matcher(r.body);
                while (m.find()) models.add(m.group(1));
            }
            if ("POST".equals(method)) {
                boolean good = needMedia ? hasMedia(r.body) : hasAnswer(r.body);
                if (!good) {
                    return new Item(id, OTHER, r.code, model, 0L, "javob bo'sh yoki bloklangan");
                }
            }
            return new Item(id, OK, r.code, model, 0L, "");
        }
        ApiVerdict v = ApiVerdict.of(provider, r.code, r.body);
        int status;
        long retry = 0L;
        switch (v.kind) {
            case ApiVerdict.KEY_INVALID:
                if (v.detail == ApiVerdict.DETAIL_AQ_UNSUPPORTED) {
                    status = KEY_AQ;
                } else if (verified && r.code == 403) {
                    status = NO_ACCESS;
                } else {
                    status = KEY_INVALID;
                }
                break;
            case ApiVerdict.CREDIT:
                status = CREDIT;
                break;
            case ApiVerdict.LIMIT_DAY:
                if (zeroQuota(r.body)) {
                    status = NO_QUOTA;
                } else {
                    status = LIMIT_DAY;
                    retry = now + v.blockMs(now);
                }
                break;
            case ApiVerdict.LIMIT_MINUTE:
                status = LIMIT_MINUTE;
                retry = now + v.blockMs(now);
                break;
            case ApiVerdict.MODEL:
                status = MODEL;
                break;
            case ApiVerdict.SERVER:
                status = SERVER;
                break;
            default:
                status = v.detail == ApiVerdict.DETAIL_REGION ? REGION : OTHER;
                break;
        }
        return new Item(id, status, r.code, model, retry, errorMessage(r.body));
    }

    private static final Pattern TEXT_FIELD = Pattern.compile("\"(?:text|content)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)+)\"");
    private static final Pattern MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private static final Pattern ZERO_QUOTA = Pattern.compile("limit:\\s*0(?![0-9.])|\"quotaValue\"\\s*:\\s*\"0\"", Pattern.CASE_INSENSITIVE);

    /** Javobda "limit: 0" bo'lsa, bu kunlik limit tugashi emas, balki imkoniyat bu kalitda umuman berilmagan. */
    private static boolean zeroQuota(String body) {
        return body != null && ZERO_QUOTA.matcher(body).find();
    }

    private static boolean hasAnswer(String body) {
        Matcher m = TEXT_FIELD.matcher(body);
        while (m.find()) {
            if (!m.group(1).trim().isEmpty()) return true;
        }
        return false;
    }

    private static boolean hasMedia(String body) {
        boolean inline = body.contains("\"inlineData\"") || body.contains("\"inline_data\"");
        return inline && body.contains("\"data\"") && (body.contains("audio/") || body.contains("image/"));
    }

    private static String errorMessage(String body) {
        Matcher m = MESSAGE.matcher(body);
        String s = m.find() ? m.group(1) : body;
        s = s.replace("\\n", " ").replace("\\\"", "\"").replace("\\\\", "\\").trim();
        s = Redact.mask(s);
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static Res send(String method, String url, Map<String, String> headers, String body, int connectMs, int readMs)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            if (body != null) {
                c.setDoOutput(true);
                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(data.length);
                OutputStream os = c.getOutputStream();
                try {
                    os.write(data);
                } finally {
                    os.close();
                }
            }
            int code = c.getResponseCode();
            InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            String text = "";
            if (is != null) {
                try {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) >= 0) {
                        if (bos.size() + n > MAX_BODY) throw new IOException("javob juda katta");
                        bos.write(buf, 0, n);
                    }
                    text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                } finally {
                    is.close();
                }
            }
            return new Res(code, text);
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------ yordamchilar

    private static String q(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (ch < 0x20) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static String b64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    /** Sinov uchun kichik rasm va ovoz: tashqi fayl kerak emas. */
    static final class TestMedia {
        private TestMedia() {
        }

        /** 96x96: oq fonda qizil doira va pastida ko'k chiziq (PNG). */
        static byte[] png() {
            int w = 96;
            int h = 96;
            byte[] raw = new byte[(w * 3 + 1) * h];
            int p = 0;
            for (int y = 0; y < h; y++) {
                raw[p++] = 0;
                for (int x = 0; x < w; x++) {
                    int r = 255;
                    int g = 255;
                    int b = 255;
                    double dx = x - w / 2.0;
                    double dy = y - h / 2.5;
                    if (dx * dx + dy * dy < (w * 0.28) * (w * 0.28)) {
                        r = 220;
                        g = 30;
                        b = 30;
                    } else if (y > h * 0.80 && x > w * 0.1 && x < w * 0.9) {
                        r = 20;
                        g = 60;
                        b = 200;
                    }
                    raw[p++] = (byte) r;
                    raw[p++] = (byte) g;
                    raw[p++] = (byte) b;
                }
            }
            Deflater d = new Deflater(9);
            d.setInput(raw);
            d.finish();
            ByteArrayOutputStream z = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!d.finished()) {
                int n = d.deflate(buf);
                z.write(buf, 0, n);
            }
            d.end();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 0, 8);
            byte[] ihdr = new byte[13];
            put32(ihdr, 0, w);
            put32(ihdr, 4, h);
            ihdr[8] = 8;
            ihdr[9] = 2;
            chunk(out, "IHDR", ihdr);
            chunk(out, "IDAT", z.toByteArray());
            chunk(out, "IEND", new byte[0]);
            return out.toByteArray();
        }

        private static void put32(byte[] a, int pos, int v) {
            a[pos] = (byte) (v >>> 24);
            a[pos + 1] = (byte) (v >>> 16);
            a[pos + 2] = (byte) (v >>> 8);
            a[pos + 3] = (byte) v;
        }

        private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
            byte[] len = new byte[4];
            put32(len, 0, data.length);
            out.write(len, 0, 4);
            byte[] t = type.getBytes(StandardCharsets.US_ASCII);
            out.write(t, 0, 4);
            out.write(data, 0, data.length);
            CRC32 crc = new CRC32();
            crc.update(t, 0, 4);
            crc.update(data, 0, data.length);
            byte[] c = new byte[4];
            put32(c, 0, (int) crc.getValue());
            out.write(c, 0, 4);
        }

        /** 16 kHz, 16 bit, mono, 0,6 soniyalik 440 Hz ton (WAV). */
        static byte[] wav() {
            int rate = 16000;
            int samples = rate * 6 / 10;
            int dataLen = samples * 2;
            byte[] w = new byte[44 + dataLen];
            put(w, 0, "RIFF");
            le32(w, 4, 36 + dataLen);
            put(w, 8, "WAVE");
            put(w, 12, "fmt ");
            le32(w, 16, 16);
            le16(w, 20, 1);
            le16(w, 22, 1);
            le32(w, 24, rate);
            le32(w, 28, rate * 2);
            le16(w, 32, 2);
            le16(w, 34, 16);
            put(w, 36, "data");
            le32(w, 40, dataLen);
            for (int i = 0; i < samples; i++) {
                int v = (int) (8000.0 * Math.sin(2.0 * Math.PI * 440.0 * i / rate));
                le16(w, 44 + i * 2, v);
            }
            return w;
        }

        private static void put(byte[] a, int pos, String s) {
            for (int i = 0; i < s.length(); i++) a[pos + i] = (byte) s.charAt(i);
        }

        private static void le16(byte[] a, int pos, int v) {
            a[pos] = (byte) v;
            a[pos + 1] = (byte) (v >> 8);
        }

        private static void le32(byte[] a, int pos, int v) {
            a[pos] = (byte) v;
            a[pos + 1] = (byte) (v >> 8);
            a[pos + 2] = (byte) (v >> 16);
            a[pos + 3] = (byte) (v >> 24);
        }
    }
}
