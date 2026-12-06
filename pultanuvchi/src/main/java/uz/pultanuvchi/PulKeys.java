package uz.pultanuvchi;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Collections;
import java.util.List;

import uz.ekranoquvchi.kalitlar.KeyLimits;
import uz.ekranoquvchi.kalitlar.KeyProviders;
import uz.ekranoquvchi.kalitlar.KeyVault;

/**
 * Pul tanuvchining Gemini kalitlariga kirishi. Kalitlar O'zbegimning umumiy shifrlangan omborida
 * ({@link KeyVault}) turadi va «API kalitlari» ekranida qo'shiladi: bu yerda ularni o'qish va limit belgilarini
 * saqlash (qaysi kalit limitga yetgan, qaysi biri rad etilgan) bor, xolos. Kalit hech qachon jurnalga yozilmaydi.
 *
 * Pul tanuvchi alohida jarayonda (":pul") ishlaydi, shuning uchun limit belgilari ham o'z faylida ("pul_key_limits"):
 * ikki jarayon bir SharedPreferences faylini baham ko'rsa, ma'lumot buzilishi mumkin.
 */
final class PulKeys {
    private static final String TAG = "PulTanuvchi";
    private static final String LIMITS_FILE = "pul_key_limits";
    private static final String LIMITS_ENTRY = "state";

    private static volatile KeyLimits limits;

    private PulKeys() {
    }

    /**
     * Gemini kalitlari. Ombor faylini boshqa jarayon (O'zbegimning «API kalitlari» ekrani) o'zgartirgan bo'lishi
     * mumkin, shuning uchun avval qaytadan o'qiladi. Keystore'ga murojaat qiladi: asosiy oqimdan chaqirmang.
     */
    static List<String> geminiKeys(Context context) {
        try {
            Context app = context.getApplicationContext();
            KeyVault.INSTANCE.refresh(app);
            return KeyVault.INSTANCE.all(app, KeyProviders.GEMINI);
        } catch (Throwable e) {
            Log.w(TAG, "Kalitlar ombori o'qilmadi (" + e.getClass().getSimpleName() + ")");
            return Collections.emptyList();
        }
    }

    /** Gemini kalitlari soni (0 - yo'q yoki ombor o'qilmadi). Asosiy oqimdan chaqirmang. */
    static int count(Context context) {
        try {
            Context app = context.getApplicationContext();
            KeyVault.INSTANCE.refresh(app);
            return KeyVault.INSTANCE.count(app, KeyProviders.GEMINI);
        } catch (Throwable e) {
            Log.w(TAG, "Kalitlar soni o'qilmadi (" + e.getClass().getSimpleName() + ")");
            return 0;
        }
    }

    /** Limit belgilari ro'yxati (kalitning o'zi emas, faqat qisqa izi saqlanadi). */
    static KeyLimits limits(Context context) {
        KeyLimits current = limits;
        if (current != null) {
            return current;
        }
        synchronized (PulKeys.class) {
            if (limits == null) {
                final SharedPreferences sp = context.getApplicationContext()
                        .getSharedPreferences(LIMITS_FILE, Context.MODE_PRIVATE);
                limits = new KeyLimits(new KeyLimits.Store() {
                    @Override
                    public String load() {
                        return sp.getString(LIMITS_ENTRY, "");
                    }

                    @Override
                    public void save(String data) {
                        sp.edit().putString(LIMITS_ENTRY, data).apply();
                    }
                });
            }
            return limits;
        }
    }
}
