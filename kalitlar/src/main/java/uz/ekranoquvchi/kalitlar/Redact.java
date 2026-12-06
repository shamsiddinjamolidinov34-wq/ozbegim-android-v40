package uz.ekranoquvchi.kalitlar;

import java.util.regex.Pattern;

/**
 * Jurnal, xato matni va ekranga chiqadigan har qanday matndan API kalitlarini yashiradi.
 * Android'ga bog'liq emas. Google'ning yangi "AQ." kalitlari ham, eski "AIza" kalitlari ham yashiriladi.
 */
public final class Redact {
    private Redact() {
    }

    private static final Pattern SECRET = Pattern.compile(
        "(AIza[0-9A-Za-z_\\-]{16,}|AQ\\.[0-9A-Za-z_\\-.]{16,}|sk-[A-Za-z0-9_\\-]{16,}|xai-[A-Za-z0-9_\\-]{16,}|Bearer\\s+[A-Za-z0-9._\\-]+)"
    );

    /** Matndagi kalitlarni "***" bilan almashtiradi. null bo'lsa bo'sh qator. */
    public static String mask(String s) {
        if (s == null || s.isEmpty()) return "";
        return SECRET.matcher(s).replaceAll("***");
    }
}
