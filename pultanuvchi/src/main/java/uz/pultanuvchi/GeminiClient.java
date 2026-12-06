package uz.pultanuvchi;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import uz.ekranoquvchi.kalitlar.AiRotation;
import uz.ekranoquvchi.kalitlar.KeyProviders;

/**
 * Google Gemini (REST API) bilan aloqa. Kalitlar O'zbegimning umumiy omboridan olinadi ({@link PulKeys}): bir kalit
 * limitga yetsa yoki rad etilsa, keyingisi avtomatik sinab ko'riladi ({@link AiRotation}). Kalit faqat Google
 * serveriga (HTTPS, sarlavhada) yuboriladi va hech qachon jurnalga yozilmaydi.
 *
 * Bu sinf tarmoq bilan ishlaydi: uni asosiy oqimdan chaqirmang.
 */
final class GeminiClient {
    private static final String TAG = "PulTanuvchi";
    private static final String DEFAULT_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/";

    /** Faqat sinov uchun almashtiriladi (mahalliy soxta server). Ilovada o'zgarmaydi. */
    static volatile String endpoint = DEFAULT_ENDPOINT;

    /**
     * Tezkor va arzon modellar, tartib bilan. Biri topilmasa (eskirib o'chirilsa) yoki hamma kalitning limiti
     * tugasa, keyingisi sinab ko'riladi. Oxirgisi - Google'ning "eng yangi" nomi.
     */
    static final List<String> MODELS = Collections.unmodifiableList(Arrays.asList(
            "gemini-3.5-flash-lite",
            "gemini-3.1-flash-lite",
            "gemini-3.6-flash",
            "gemini-3.8-flash",
            "gemini-flash-latest"));

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 25000;
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    /** Xato javobidan kalit almashtirish mantig'iga shuncha belgi beriladi (aniqlash uchun boshi yetarli). */
    private static final int ERROR_HEAD_CHARS = 8000;

    private GeminiClient() {
    }

    /** Rasmdagi banknotaning valyutasi va qiymatini aniqlaydi. */
    static AiResult recognize(Context context, byte[] jpeg) {
        List<String> keys = PulKeys.geminiKeys(context);
        if (keys.isEmpty()) {
            return new AiResult(AiResult.NO_KEY, -1, 0);
        }
        final byte[] payload = recognizeBody(Base64.encodeToString(jpeg, Base64.NO_WRAP))
                .getBytes(StandardCharsets.UTF_8);
        AiRotation.Outcome outcome = AiRotation.run(KeyProviders.GEMINI, keys, MODELS, PulKeys.limits(context),
                AiRotation.SYSTEM, new AiRotation.Attempt() {
                    @Override
                    public AiRotation.Reply call(String key, String model) throws IOException {
                        try {
                            return post(key, model, payload);
                        } catch (IOException | RuntimeException e) {
                            // Xabar matnini yozmaymiz (u manzil yoki sarlavhani o'z ichiga olishi mumkin).
                            Log.w(TAG, "Gemini: tarmoq xatosi (" + e.getClass().getSimpleName() + ")");
                            throw e;
                        }
                    }
                });
        if (!outcome.ok) {
            Log.w(TAG, "Gemini: muvaffaqiyatsiz (" + outcome + ")");
        }
        return AiResult.of(outcome);
    }

    /** Rasm bilan so'rov tanasi (JSON). Topshiriq matnida JSON uchun maxsus belgilar yo'q (LogicCheck tekshiradi). */
    static String recognizeBody(String base64Jpeg) {
        return "{\"contents\":[{\"parts\":[{\"text\":\"" + AiAnswer.PROMPT + "\"},"
                + "{\"inline_data\":{\"mime_type\":\"image/jpeg\",\"data\":\"" + base64Jpeg + "\"}}]}]}";
    }

    /**
     * Bitta kalit va modelga bitta so'rov. Muvaffaqiyatda qiymat sifatida banknota indeksi (topilmasa -1) qaytadi;
     * tarmoq xatosida IOException chiqadi (kalit almashtirish mantig'i uni tarmoq xatosi deb biladi).
     */
    private static AiRotation.Reply post(String apiKey, String model, byte[] payload) throws IOException {
        HttpURLConnection connection = (HttpURLConnection)
                URI.create(endpoint + model + ":generateContent").toURL().openConnection();
        try {
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setUseCaches(false);
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("x-goog-api-key", apiKey);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }
            int code = connection.getResponseCode();
            boolean success = code >= 200 && code < 300;
            InputStream in = success ? connection.getInputStream() : connection.getErrorStream();
            String text = in == null ? "" : readLimited(in);
            if (success) {
                String answer = extractText(text);
                if (answer.trim().isEmpty()) {
                    return AiRotation.Reply.empty();
                }
                return AiRotation.Reply.ok(Integer.valueOf(AiAnswer.parseNote(answer)));
            }
            Log.w(TAG, "Gemini: model=" + model + " kod=" + code);
            return AiRotation.Reply.http(code,
                    text.length() > ERROR_HEAD_CHARS ? text.substring(0, ERROR_HEAD_CHARS) : text);
        } finally {
            connection.disconnect();
        }
    }

    private static String readLimited(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = stream.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                if (out.size() >= MAX_RESPONSE_BYTES) {
                    break;
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** Javob JSON'idan birinchi nomzodning matnini oladi (fikrlash "thought" qismlari tashlanadi). */
    static String extractText(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONArray candidates = root.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                return "";
            }
            JSONObject first = candidates.optJSONObject(0);
            JSONObject content = first == null ? null : first.optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts == null) {
                return "";
            }
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.optJSONObject(i);
                if (part == null || part.optBoolean("thought", false)) {
                    continue;
                }
                text.append(part.optString("text", ""));
            }
            return text.toString();
        } catch (JSONException e) {
            return "";
        }
    }
}
