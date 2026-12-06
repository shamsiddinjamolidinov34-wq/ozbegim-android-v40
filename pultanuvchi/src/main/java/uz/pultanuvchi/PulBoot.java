package uz.pultanuvchi;

import android.content.ContentProvider;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import uz.ekranoquvchi.kalitlar.Redact;

/**
 * «Pul tanuvchi» ":pul" jarayoni boshlanganda bir marta chaqiriladigan kirish nuqtasi (YoutubeBoot va BarchasiBoot kabi).
 *
 * <p><b>Nega kerak.</b> ML Kit matn aniqlash kutubxonasi o'zini "MlKitInitProvider" (ContentProvider) orqali ishga tushiradi.
 * Android bunday provayderni faqat ilovaning ASOSIY jarayonida yaratadi. Pul tanuvchi esa alohida ":pul" jarayonida ishlaydi
 * (kamera yoki matn aniqlash qulasa ham ekran o'quvchi xizmati o'chib qolmasligi uchun), shuning uchun u yerda ML Kit hech
 * qachon ishga tushmasdi: {@code TextRecognition.getClient()} "MlKitContext has not been initialized" xatosini berar va ekran
 * ochilgan zahoti yopilib, foydalanuvchi ilovadan chiqib ketardi. Bu sinf ML Kit'ni ":pul" jarayonida o'zi ishga tushiradi.
 *
 * <p>Qo'shimcha: ":pul" jarayoni kutilmaganda qulasa, qisqa yozuv (sinf nomi va qulagan joy, ekran matnisiz) o'z faylga
 * yoziladi. O'zbegimning «Xatolar jurnali» uni ulashish faylida chiqaradi: foydalanuvchi logcat'siz ham xatoni yubora oladi.
 */
public final class PulBoot {
    private static final String TAG = "PulTanuvchi";
    /** ML Kit'ni qo'lda ishga tushirishning rasmiy ochiq usuli: MlKit.initialize(Context) (Google hujjatlarida bor). */
    private static final String ML_PUBLIC = "com.google.mlkit.common.MlKit";
    private static final String ML_CONTEXT = "com.google.mlkit.common.sdkinternal.MlKitContext";
    private static final String ML_PROVIDER = "com.google.mlkit.common.internal.MlKitInitProvider";

    /** Qulash yozuvlari fayli (ilovaning files papkasida). O'zbegim jurnali shu nomni o'qiydi. */
    public static final String CRASH_FILE = "pul_crash.txt";
    private static final long CRASH_FILE_MAX = 20_000L;

    private static final AtomicBoolean crashLogInstalled = new AtomicBoolean(false);
    private static volatile boolean mlKitReady = false;

    private PulBoot() {
    }

    /** Application.onCreate (":pul" jarayoni) va Pul tanuvchi ekrani ochilganda chaqiriladi; qayta chaqirish zarar qilmaydi. */
    public static void init(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        installCrashLog(app);
        initMlKit(app);
    }

    /**
     * ML Kit'ni shu jarayonda ishga tushiradi. Tartib: 1) rasmiy ochiq usul MlKit.initialize(Context); 2) ichki
     * MlKitContext.initializeIfNeeded; 3) provayderning o'zini qo'lda ishga tushirish (Android asosiy jarayonda aynan shuni
     * qiladi). Kutubxona sinflariga reflection orqali murojaat qilinadi: ularning nomi o'zgarsa ham qurish buzilmaydi,
     * faqat bu yerda false qaytadi va ekran matn aniqlashsiz (faqat sun'iy intellekt tugmasi bilan) ishlayveradi.
     *
     * @return ML Kit ishlashga tayyor bo'lsa true
     */
    public static synchronized boolean initMlKit(Context context) {
        if (mlKitReady) {
            return true;
        }
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            if (readiness() == READY) {
                mlKitReady = true;
                return true;
            }
            boolean called = callStatic(ML_PUBLIC, "initialize", app);
            int state = readiness();
            if (state == UNKNOWN) {
                // MlKitContext sinfi topilmadi (kutubxona o'zgargan): tekshirib bo'lmaydi, rasmiy chaqiruv xatosiz o'tgan bo'lsa yetarli
                mlKitReady = called;
                return mlKitReady;
            }
            if (state != READY) {
                callStatic(ML_CONTEXT, "initializeIfNeeded", app);
                state = readiness();
            }
            if (state != READY) {
                startProvider(app);
                state = readiness();
            }
            mlKitReady = state == READY;
        } catch (Throwable e) {
            Log.w(TAG, "ML Kit ishga tushirilmadi (" + e.getClass().getSimpleName() + ")");
        }
        return mlKitReady;
    }

    private static final int NOT_READY = 0;
    private static final int READY = 1;
    private static final int UNKNOWN = -1;

    /** MlKitContext.getInstance() xato bermasa ML Kit ishga tushgan (READY); xato bersa NOT_READY; sinf topilmasa UNKNOWN. */
    private static int readiness() {
        Class<?> mlContext;
        try {
            mlContext = Class.forName(ML_CONTEXT);
        } catch (Throwable e) {
            return UNKNOWN;
        }
        try {
            mlContext.getMethod("getInstance").invoke(null);
            return READY;
        } catch (Throwable e) {
            return NOT_READY;
        }
    }

    /**
     * Sinfning Context oladigan statik metodini chaqiradi; xato bo'lsa jurnalga yozadi, istisno chiqarmaydi.
     *
     * @return metod xatosiz bajarilgan bo'lsa true
     */
    private static boolean callStatic(String className, String methodName, Context app) {
        try {
            Method method = Class.forName(className).getMethod(methodName, Context.class);
            method.invoke(null, app);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, className.substring(className.lastIndexOf('.') + 1) + "." + methodName + " ishlamadi ("
                    + e.getClass().getSimpleName() + ")");
            return false;
        }
    }

    /** MlKitInitProvider'ni tizim kabi yaratadi va unga ilova kontekstini beradi (onCreate ichida ML Kit ishga tushadi). */
    private static void startProvider(Context app) {
        try {
            Object created = Class.forName(ML_PROVIDER).getDeclaredConstructor().newInstance();
            if (!(created instanceof ContentProvider)) {
                return;
            }
            ProviderInfo info = null;
            try {
                info = app.getPackageManager().resolveContentProvider(app.getPackageName() + ".mlkitinitprovider", 0);
            } catch (Throwable ignored) {
                // ma'lumotsiz ham ishlaydi
            }
            ((ContentProvider) created).attachInfo(app, info);
        } catch (Throwable e) {
            Log.w(TAG, "MlKitInitProvider qo'lda ishga tushmadi (" + e.getClass().getSimpleName() + ")");
        }
    }

    // ------------------------------------------------------------------ qulash yozuvi

    private static void installCrashLog(final Context app) {
        if (!crashLogInstalled.compareAndSet(false, true)) {
            return;
        }
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable e) {
                try {
                    writeCrash(app, thread, e);
                } catch (Throwable ignored) {
                    // jurnal yozilmasa ham tizim o'z ishini davom ettiradi
                }
                if (previous != null) {
                    previous.uncaughtException(thread, e);
                }
            }
        });
    }

    private static void writeCrash(Context app, Thread thread, Throwable error) throws Exception {
        File file = new File(app.getFilesDir(), CRASH_FILE);
        if (file.length() > CRASH_FILE_MAX && !file.delete()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
        sb.append(" | oqim=").append(thread == null ? "?" : thread.getName());
        Throwable t = error;
        int depth = 0;
        while (t != null && depth < 4) {
            sb.append(depth == 0 ? " | " : " <- ").append(t.getClass().getName());
            String message = t.getMessage();
            if (message != null && !message.isEmpty()) {
                String clean = Redact.mask(message).replace('\n', ' ');
                sb.append(": ").append(clean.length() > 120 ? clean.substring(0, 120) : clean);
            }
            StackTraceElement[] trace = t.getStackTrace();
            for (int i = 0; i < trace.length && i < 4; i++) {
                sb.append(" @ ").append(trace[i].getClassName()).append('.').append(trace[i].getMethodName())
                        .append(':').append(trace[i].getLineNumber());
            }
            t = t.getCause() == t ? null : t.getCause();
            depth++;
        }
        sb.append('\n');
        FileOutputStream out = new FileOutputStream(file, true);
        try {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
    }
}
