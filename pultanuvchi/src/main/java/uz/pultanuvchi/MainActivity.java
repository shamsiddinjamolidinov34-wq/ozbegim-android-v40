package uz.pultanuvchi;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.Image;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Log;
import android.util.Size;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.TorchState;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Pul tanuvchi: kamera orqali banknotaning qiymatini va valyutasini aniqlaydi (O'zbekiston so'mi,
 * Turkmaniston manati, AQSh dollari, yevro) va natijani ekran o'quvchi o'qiy oladigan matn
 * (jonli hudud) sifatida chiqaradi. Ekranning eng yuqorisida doim ogohlantirish turadi: ilova faqat
 * miqdorni aniqlaydi, pulning haqiqiy yoki soxta ekanini tekshirish mas'uliyati foydalanuvchida qoladi.
 *
 * O'zbegim ichidagi qo'shimcha: alohida jarayonda (":pul") ishlaydi, bosh ekrandagi tugma orqali ochiladi.
 *
 * Pul ko'rinib turguncha qiymati takrorlab aytiladi (menyudan o'chiriladi), "so'm" so'zini aytish
 * ham menyudan boshqariladi. Ilova pulni o'zi aniqlay olmasa va O'zbegimning «API kalitlari» ekranida Gemini kaliti
 * bo'lsa, kadr internet orqali Google Gemini'ga yuboriladi. Bu ixtiyoriy: avtomatik yuborish menyudan yoqilmaguncha
 * o'chiq turadi, "Sun'iy intellekt bilan aniqlash" tugmasi esa har bir so'rovni foydalanuvchining o'zi yuboradi.
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "PulTanuvchi";
    /** O'zbegimning «API kalitlari» ekrani (modul :app). Bu modul :app ga bog'liq emas, shuning uchun nomi bilan ochiladi. */
    private static final String KEYS_ACTIVITY = "uz.ekranoquvchi.mvp.ui.KeysActivity";
    /** Pul ko'rinmay qolgach, shuncha vaqtdan keyin keyingi pulni yangidan aytamiz. */
    private static final long RELEASE_MS = 2500L;
    /** Kadrning o'rtacha yorqinligi (0..255) shundan past bo'lsa, qorong'i deb hisoblaymiz. */
    private static final int DARK_LUMA = 30;

    /** Ilova o'z ovozi bilan takrorlaganda: ikki e'lon boshlanishi orasidagi eng kam vaqt. */
    private static final long REPEAT_MS = 1200L;
    /** Gap tugagach, keyingi takrorlashdan oldingi qisqa tanaffus. */
    private static final long REPEAT_PAUSE_MS = 400L;
    /** Ekran o'quvchi o'qiyotganda takrorlash oralig'i (u qancha gapirayotganini bilib bo'lmaydi). */
    private static final long REPEAT_READER_MS = 3500L;

    /**
     * Sun'iy intellekt topgan natija ham "Ehtimol, ..." deb aytilsin (xato qilishi mumkin).
     * Ishonchli aytilishini istasangiz, true qiling.
     */
    private static final boolean AI_RESULT_HIGH = false;
    /** Sun'iy intellekt natijasi shuncha vaqt takrorlanadi, so'ng ilova yana o'zi tekshiradi. */
    private static final long AI_HOLD_MS = 8000L;
    /** Sun'iy intellekt natijasi birinchi e'londan keyin yana necha marta takrorlanadi (jami 3). */
    private static final int AI_EXTRA_REPEATS = 2;
    private static final int AI_JPEG_QUALITY = 80;
    /** Bir xil AI xatosi haqidagi xabar shundan tez-tez aytilmaydi. */
    private static final long AI_ERROR_REPEAT_MS = 20000L;

    /**
     * Matnni aniqlash uchun kadr o'lchami. Banknotadagi mayda yozuvlar (masalan, dollardagi "FEDERAL RESERVE NOTE")
     * katta kadrda yaxshiroq o'qiladi; kadr kattalashgani sari tahlil sekinlashadi, shuning uchun o'rtacha qiymat.
     */
    private static final int ANALYSIS_WIDTH = 1600;
    private static final int ANALYSIS_HEIGHT = 1200;

    private PreviewView previewView;
    private View panel;
    private TextView tvResult;
    private TextView tvDigits;
    private TextView tvDisclaimer;
    private Button btnRepeat;
    private Button btnTorch;
    private Button btnPause;
    private Button btnMenu;
    private Button btnAi;

    private SharedPreferences prefs;
    private ExecutorService cameraExecutor;
    private ExecutorService aiExecutor;
    private Speaker speaker;
    /** Matn aniqlash. ML Kit ishga tushmasa null: ekran yopilmaydi, faqat sun'iy intellekt tugmasi ishlaydi. */
    private volatile TextRecognizer recognizer;
    private final DenominationTracker tracker = new DenominationTracker();
    private final AiGate aiGate = new AiGate();
    private Camera camera;

    private ActivityResultLauncher<String> cameraPermission;
    private ActivityResultLauncher<String> pickImage;

    private volatile boolean scanning = false;
    private boolean cameraBound = false;
    private boolean cameraStarting = false;
    private boolean paused = false;
    private boolean torchOn = false;
    private boolean torchTouchedByUser = false;
    private boolean speakerOn = false;
    private boolean newAlphabet = false;
    private boolean permanentlyDenied = false;
    /** Ogohlantirish ovozda dastur ishga tushgach bir marta aytiladi. */
    private boolean disclaimerSpoken = false;

    private boolean repeatOn = true;
    private boolean unitOn = true;
    /** Avtomatik sun'iy intellekt yordami: ilova o'zi aniqlay olmasa kadrni Gemini'ga yuboradi. Odatda o'chiq. */
    private boolean aiOn = false;
    /** Umumiy omborda nechta Gemini kaliti bor (ombor oqimdan tashqarida o'qiladi). */
    private volatile int aiKeyCount = 0;
    private volatile boolean aiFrameWanted = false;
    /** Joriy so'rovni foydalanuvchi tugma bilan yubordi (avtomatik emas). */
    private volatile boolean aiManual = false;
    private volatile int aiToken = 0;

    private String lastMessage = "";
    private int lockedIndex = -1;
    private boolean lockedHigh = false;
    private boolean lockedByAi = false;
    /** Sun'iy intellekt natijasini foydalanuvchi o'zi so'ragan: u davomida ilovaning o'z natijasi uni almashtirmaydi. */
    private boolean aiOverride = false;
    private long aiLockUntil = 0L;
    private int repeatsLeft = 0;
    private long nextRepeatAt = 0L;
    private long lastSpeakingAt = 0L;
    private long lastEvidenceAt = 0L;
    private long lastHintAt = 0L;
    private long scanStartAt = 0L;
    private String lastHintKey = "";
    private int hintStreak = 0;
    private int darkFrames = 0;
    private int lastAiErrorKind = -1;
    private long lastAiErrorAt = 0L;

    // ------------------------------------------------------------ hayot sikli

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.pul_activity_main);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        previewView = findViewById(R.id.pul_previewView);
        panel = findViewById(R.id.pul_panel);
        tvResult = findViewById(R.id.pul_tvResult);
        tvDigits = findViewById(R.id.pul_tvDigits);
        tvDisclaimer = findViewById(R.id.pul_tvDisclaimer);
        btnRepeat = findViewById(R.id.pul_btnRepeat);
        btnTorch = findViewById(R.id.pul_btnTorch);
        btnPause = findViewById(R.id.pul_btnPause);
        btnMenu = findViewById(R.id.pul_btnMenu);
        btnAi = findViewById(R.id.pul_btnAi);

        // O'zbegimning boshqa sozlamalari bilan aralashmasligi uchun o'z fayli.
        prefs = getSharedPreferences("pul_settings", Context.MODE_PRIVATE);
        newAlphabet = prefs.getBoolean("newAlphabet", false);
        repeatOn = prefs.getBoolean("repeatOn", true);
        unitOn = prefs.getBoolean("unitOn", true);
        aiOn = prefs.getBoolean("aiOn", false);

        cameraExecutor = Executors.newSingleThreadExecutor();
        aiExecutor = Executors.newCachedThreadPool();
        // ":pul" jarayonida ML Kit o'zi ishga tushmaydi (provayder faqat asosiy jarayonda yaratiladi): avval o'zimiz ishga tushiramiz.
        // Matn aniqlash ishga tushmasa ham ekran yopilmaydi: foydalanuvchiga ovozda va yozuvda aytiladi.
        PulBoot.init(this);
        try {
            recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        } catch (Throwable e) {
            Log.e(TAG, "Matn aniqlash ishga tushmadi", e);
            recognizer = null;
        }
        speaker = new Speaker(this);
        speakerOn = !screenReaderActive();

        cameraPermission = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    if (granted) {
                        startCameraIfNeeded();
                    } else {
                        permanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(
                                this, Manifest.permission.CAMERA);
                        show(t(R.string.pul_camera_denied), "");
                    }
                });
        pickImage = registerForActivityResult(
                new ActivityResultContracts.GetContent(), uri -> {
                    if (uri != null) {
                        recognizeStill(uri);
                    }
                });

        final View root = findViewById(R.id.pul_root);
        final int baseLeft = panel.getPaddingLeft();
        final int baseTop = panel.getPaddingTop();
        final int baseRight = panel.getPaddingRight();
        final int baseBottom = panel.getPaddingBottom();
        final int noteLeft = tvDisclaimer.getPaddingLeft();
        final int noteTop = tvDisclaimer.getPaddingTop();
        final int noteRight = tvDisclaimer.getPaddingRight();
        final int noteBottom = tvDisclaimer.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            panel.setPadding(baseLeft + bars.left, baseTop, baseRight + bars.right, baseBottom + bars.bottom);
            // Ogohlantirish yozuvi holat paneli va kameraning kesigi ostida qolib ketmasin
            tvDisclaimer.setPadding(noteLeft + bars.left, noteTop + bars.top, noteRight + bars.right, noteBottom);
            return insets;
        });

        btnRepeat.setOnClickListener(v -> onRepeat());
        btnTorch.setOnClickListener(v -> toggleTorch(true));
        btnPause.setOnClickListener(v -> togglePause());
        btnMenu.setOnClickListener(v -> showMenu());
        btnAi.setOnClickListener(v -> onAiButton());

        refreshLabels();
        show(t(R.string.pul_starting), "");

        if (!hasCameraPermission()) {
            cameraPermission.launch(Manifest.permission.CAMERA);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        startCameraIfNeeded();
        // Foydalanuvchi «API kalitlari» ekranida kalit qo'shgan yoki o'chirgan bo'lishi mumkin.
        refreshAiKeys();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Ekrandan chiqilgach ilova gapirmaydi va kutilayotgan so'rov natijasi (eskirgan) e'tiborga olinmaydi.
        speaker.stop();
        aiFrameWanted = false;
        aiGate.cancel();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        scanning = false;
        aiFrameWanted = false;
        speaker.shutdown();
        closeRecognizer();
        cameraExecutor.shutdown();
        aiExecutor.shutdownNow();
    }

    private void closeRecognizer() {
        final TextRecognizer active = recognizer;
        recognizer = null;
        if (active == null) {
            return;
        }
        try {
            active.close();
        } catch (RuntimeException e) {
            Log.w(TAG, "Matn aniqlash yopilmadi", e);
        }
    }

    // ---------------------------------------------------------------- kamera

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void startCameraIfNeeded() {
        if (hasCameraPermission() && !cameraBound && !cameraStarting) {
            startCamera();
        }
    }

    private void startCamera() {
        cameraStarting = true;
        final ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider provider = future.get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ResolutionSelector selector = new ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(new ResolutionStrategy(new Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build();
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setResolutionSelector(selector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                analysis.setAnalyzer(cameraExecutor, this::analyzeFrame);

                provider.unbindAll();
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis);
                // Chiroqning haqiqiy holatini kuzatamiz: ilova fonga o'tganda kamera yopilib, chiroq o'chadi,
                // tugma yozuvi esa eskirib qolmasligi kerak.
                camera.getCameraInfo().getTorchState().observe(this, state -> {
                    boolean on = state != null && state == TorchState.ON;
                    if (on != torchOn) {
                        torchOn = on;
                        refreshLabels();
                    }
                });

                cameraBound = true;
                cameraStarting = false;
                scanning = !paused;
                scanStartAt = SystemClock.elapsedRealtime();
                lastHintAt = 0L;
                aiGate.forgetText();
                aiGate.restartEpisode(scanStartAt);
                show(t(recognizer == null ? R.string.pul_text_unavailable : R.string.pul_ready), "");
            } catch (Exception e) {
                Log.e(TAG, "Kamera ishga tushmadi", e);
                cameraStarting = false;
                show(t(R.string.pul_camera_error), "");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /** Kamera oqimidan kelgan har bir kadrni matn aniqlashga beradi. */
    @OptIn(markerClass = ExperimentalGetImage.class)
    private void analyzeFrame(@NonNull ImageProxy proxy) {
        Image media = proxy.getImage();
        if (media == null || !scanning) {
            proxy.close();
            return;
        }
        try {
            final int rotation = proxy.getImageInfo().getRotationDegrees();
            if (aiFrameWanted) {
                aiFrameWanted = false;
                captureForAi(media, rotation);
            }
            final TextRecognizer active = recognizer;
            if (active == null) {
                proxy.close();
                return;
            }
            final int luma = averageLuma(proxy);
            InputImage image = InputImage.fromMediaImage(media, rotation);
            active.process(image)
                    .addOnSuccessListener(result -> onRecognized(result, luma))
                    .addOnCompleteListener(task -> proxy.close());
        } catch (RuntimeException e) {
            Log.w(TAG, "Kadrni tahlil qilib bo'lmadi", e);
            proxy.close();
        }
    }

    /** Kadrning o'rtacha yorqinligi (Y tekisligidan, siyrak tanlab olinadi). */
    private static int averageLuma(ImageProxy proxy) {
        ImageProxy.PlaneProxy plane = proxy.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        int width = proxy.getWidth();
        int height = proxy.getHeight();
        long sum = 0;
        int count = 0;
        for (int y = 0; y < height; y += 16) {
            for (int x = 0; x < width; x += 16) {
                int index = y * rowStride + x * pixelStride;
                if (index < buffer.limit()) {
                    sum += buffer.get(index) & 0xFF;
                    count++;
                }
            }
        }
        return count == 0 ? 128 : (int) (sum / count);
    }

    private static List<String> linesOf(Text text) {
        List<String> lines = new ArrayList<>();
        for (Text.TextBlock block : text.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                lines.add(line.getText());
            }
        }
        return lines;
    }

    // ------------------------------------------------------- aniqlash va natija

    private void onRecognized(Text result, int luma) {
        if (!scanning) {
            return;
        }
        long now = SystemClock.elapsedRealtime();

        if (luma < DARK_LUMA) {
            darkFrames++;
        } else {
            darkFrames = 0;
        }
        if (darkFrames >= 3 && !torchOn && !torchTouchedByUser && hasFlash()) {
            setTorch(true);
            darkFrames = 0;
            lastHintAt = now;
            show(t(R.string.pul_torch_auto), "");
            return;
        }

        FrameEvidence evidence = BanknoteMatcher.analyze(linesOf(result));
        aiGate.onFrame(now, evidence.hasText);
        if (evidence.anyEvidence()) {
            lastEvidenceAt = now;
        }

        // Pul ko'rinmay qoldi: keyingi pulni yangidan aytishga tayyor bo'lamiz.
        if (lockedIndex >= 0 && lockExpired(now)) {
            releaseLock(now);
        }

        Decision decision = tracker.update(evidence);
        if (decision != null) {
            if (lockedIndex >= 0 && aiOverride) {
                // Foydalanuvchi sun'iy intellektdan so'ragan natija o'z muddati tugaguncha o'zgarmaydi
                maybeRepeat(now);
                return;
            }
            boolean changed = decision.index != lockedIndex;
            boolean upgraded = !changed && decision.high && !lockedHigh;
            if (changed || upgraded) {
                lockedIndex = decision.index;
                lockedHigh = decision.high;
                lockedByAi = false;
                repeatsLeft = 0;
                lastEvidenceAt = now;
                lastHintAt = now;
                announce(decision.index, decision.high);
            }
            maybeRepeat(now);
            return;
        }
        if (lockedIndex >= 0) {
            maybeRepeat(now);
            return;
        }
        maybeAskAi(now);
        maybeHint(now, evidence);
    }

    /** Pul ko'rinmay qolganmi (sun'iy intellekt natijasi uchun esa: vaqti tugadimi). */
    private boolean lockExpired(long now) {
        if (lockedByAi) {
            return now >= aiLockUntil || !aiGate.textSeenWithin(now, RELEASE_MS);
        }
        return now - lastEvidenceAt > RELEASE_MS;
    }

    private void releaseLock(long now) {
        lockedIndex = -1;
        lockedHigh = false;
        lockedByAi = false;
        aiOverride = false;
        repeatsLeft = 0;
        tracker.reset();
        lastHintAt = now;
        aiGate.restartEpisode(now);
    }

    /**
     * Ovozda aytiladigan va ekranda chiqadigan matn ("Ming so'm", "Yuz dollar" yoki "Ehtimol, ming").
     * So'mdan boshqa valyutada valyuta nomi doim aytiladi.
     */
    private String messageFor(int index, boolean high) {
        String spoken = alpha(Banknotes.spokenText(Banknotes.ALL.get(index), unitOn));
        return high ? cap(spoken) : t(R.string.pul_probably) + " " + spoken;
    }

    /** Ekrandagi raqamli ko'rinish ("10 000 so'm", "100 USD"). */
    private String digitsFor(int index, boolean high) {
        return (high ? "" : "≈ ") + alpha(Banknotes.digitsText(Banknotes.ALL.get(index), unitOn));
    }

    private void announce(int index, boolean high) {
        long now = SystemClock.elapsedRealtime();
        show(messageFor(index, high), digitsFor(index, high));
        vibrate(high ? 150L : 70L);
        nextRepeatAt = now + (speakerOn ? REPEAT_MS : REPEAT_READER_MS);
        lastSpeakingAt = now;
    }

    /** Pul ko'rinib turgan paytda natijani yana va yana aytadi (menyudan o'chirish mumkin). */
    private void maybeRepeat(long now) {
        if (!repeatOn || lockedIndex < 0 || now < nextRepeatAt) {
            return;
        }
        if (lockedByAi && repeatsLeft <= 0) {
            return;
        }
        if (speakerOn) {
            if (speaker.isSpeaking()) {
                lastSpeakingAt = now;
                return;
            }
            if (now - lastSpeakingAt < REPEAT_PAUSE_MS) {
                return;
            }
        }
        String message = messageFor(lockedIndex, lockedHigh);
        if (speakerOn) {
            speaker.speak(message);
            lastSpeakingAt = now;
        } else {
            tvResult.announceForAccessibility(message);
        }
        nextRepeatAt = now + (speakerOn ? REPEAT_MS : REPEAT_READER_MS);
        if (lockedByAi) {
            repeatsLeft--;
        }
    }

    private void maybeHint(long now, FrameEvidence evidence) {
        if (aiGate.isBusy(now)) {
            return;
        }
        long interval = hintStreak >= 3 ? 15000L : 6000L;
        long reference = lastHintAt > 0L ? lastHintAt : scanStartAt;
        if (now - reference < interval) {
            return;
        }
        String key;
        int textId;
        if (darkFrames >= 3) {
            key = "dark";
            textId = R.string.pul_hint_dark;
        } else if (tracker.isAmbiguous()) {
            key = "several";
            textId = R.string.pul_hint_several;
        } else if (tracker.needsIdentity()) {
            // Raqam ko'rinyapti, lekin qaysi valyuta ekani yozuvdan o'qilmadi (masalan, dollarning yozuvsiz tomoni)
            key = "identity";
            textId = R.string.pul_hint_identity;
        } else if (evidence.anyEvidence() || now - lastEvidenceAt < 3000L) {
            key = "found";
            textId = R.string.pul_hint_found;
        } else {
            key = "none";
            textId = R.string.pul_hint_none;
        }
        hintStreak = key.equals(lastHintKey) ? hintStreak + 1 : 1;
        lastHintKey = key;
        lastHintAt = now;
        show(t(textId), "");
    }

    // ------------------------------------------------- sun'iy intellekt yordami

    /** Umumiy ombordagi Gemini kalitlari sonini oqimdan tashqarida o'qiydi va tugma ko'rinishini yangilaydi. */
    private void refreshAiKeys() {
        final Context app = getApplicationContext();
        try {
            aiExecutor.execute(() -> {
                final int count = PulKeys.count(app);
                runOnUiThread(() -> applyAiKeys(count));
            });
        } catch (RejectedExecutionException e) {
            Log.w(TAG, "Kalitlar sonini o'qib bo'lmadi", e);
        }
    }

    private void applyAiKeys(int count) {
        if (isDestroyed()) {
            return;
        }
        aiKeyCount = count;
        btnAi.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
    }

    private boolean aiReady() {
        return aiOn && aiKeyCount > 0;
    }

    /** Ilova pulni o'zi aniqlay olmasa, keyingi kadrni Google Gemini'ga yuborishni boshlaydi (avtomatik yordam yoqilgan bo'lsa). */
    private void maybeAskAi(long now) {
        if (!aiReady() || !scanning || tracker.isAmbiguous() || !aiGate.shouldAsk(now)) {
            return;
        }
        startAiRequest(now, false);
    }

    private void startAiRequest(long now, boolean manual) {
        aiToken = aiGate.begin(now);
        aiManual = manual;
        aiFrameWanted = true;
        lastHintAt = now;
        show(t(R.string.pul_ai_checking), "");
    }

    /** «Sun'iy intellekt bilan aniqlash» tugmasi: avtomatik yordam o'chiq bo'lsa ham, bitta so'rovni foydalanuvchi o'zi yuboradi. */
    private void onAiButton() {
        long now = SystemClock.elapsedRealtime();
        if (aiKeyCount <= 0) {
            show(t(R.string.pul_ai_no_keys), "");
            return;
        }
        if (!scanning) {
            show(t(R.string.pul_ai_need_scan), "");
            return;
        }
        if (aiGate.isBusy(now)) {
            show(t(R.string.pul_ai_checking), "");
            return;
        }
        startAiRequest(now, true);
    }

    /** Kamera oqimida chaqiriladi: kadrni JPEG qilib, internet orqali yuboradi. */
    private void captureForAi(Image media, int rotation) {
        final int token = aiToken;
        final boolean manual = aiManual;
        final Context app = getApplicationContext();
        byte[] jpeg = null;
        try {
            jpeg = FrameJpeg.fromImage(media, rotation, AI_JPEG_QUALITY);
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "Kadrni rasmga aylantirib bo'lmadi", e);
        }
        if (jpeg == null) {
            postAiResult(token, manual, new AiResult(AiResult.OTHER, -1, 0));
            return;
        }
        final byte[] data = jpeg;
        try {
            aiExecutor.execute(() -> postAiResult(token, manual, GeminiClient.recognize(app, data)));
        } catch (RejectedExecutionException e) {
            Log.w(TAG, "Sun'iy intellekt so'rovi boshlanmadi", e);
        }
    }

    private void postAiResult(final int token, final boolean manual, final AiResult result) {
        runOnUiThread(() -> onAiResult(token, manual, result));
    }

    private void onAiResult(int token, boolean manual, AiResult r) {
        if (isDestroyed()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        boolean found = r.found();
        if (!aiGate.end(token, now, found)) {
            return; // eskirgan javob (bu orada to'xtatilgan yoki bekor qilingan)
        }
        if (!scanning || (!manual && !aiOn)) {
            return;
        }
        if (r.error != AiResult.OK) {
            reportAiError(r, now, manual);
            return;
        }
        if (lockedIndex >= 0 && !manual) {
            return; // bu orada ilovaning o'zi aniqladi: uning natijasi ustun
        }
        if (!found) {
            lastHintAt = now;
            show(t(R.string.pul_ai_none), "");
            return;
        }
        int index = r.note;
        if (index < 0 || index >= Banknotes.ALL.size()) {
            return;
        }
        lockedIndex = index;
        lockedHigh = AI_RESULT_HIGH;
        lockedByAi = true;
        aiOverride = manual;
        aiLockUntil = now + AI_HOLD_MS;
        repeatsLeft = AI_EXTRA_REPEATS;
        lastHintAt = now;
        announce(index, AI_RESULT_HIGH);
    }

    private void reportAiError(AiResult r, long now, boolean manual) {
        if (r.error == AiResult.KEY) {
            // Kalitlar qabul qilinmadi: bekorga qayta-qayta urinmaslik uchun avtomatik yordamni o'chiramiz.
            aiOn = false;
            prefs.edit().putBoolean("aiOn", false).apply();
        }
        if (!manual && r.error == lastAiErrorKind && now - lastAiErrorAt < AI_ERROR_REPEAT_MS) {
            return;
        }
        lastAiErrorKind = r.error;
        lastAiErrorAt = now;
        lastHintAt = now;
        show(aiErrorText(r), "");
    }

    private String aiErrorText(AiResult r) {
        switch (r.error) {
            case AiResult.NO_KEY:
                return t(R.string.pul_ai_no_keys);
            case AiResult.NETWORK:
                return t(R.string.pul_ai_err_net);
            case AiResult.KEY:
                return t(r.aqUnsupported ? R.string.pul_ai_err_key_aq : R.string.pul_ai_err_key);
            case AiResult.QUOTA:
                return t(r.dailyLimit ? R.string.pul_ai_err_limit_day : R.string.pul_ai_err_quota);
            case AiResult.CREDIT:
                return t(R.string.pul_ai_err_credit);
            case AiResult.SERVER:
                return t(R.string.pul_ai_err_server);
            case AiResult.REGION:
                return t(R.string.pul_ai_err_region);
            default:
                return r.httpCode > 0 ? tf(R.string.pul_ai_err_http, r.httpCode) : t(R.string.pul_ai_err_other);
        }
    }

    /** O'zbegimning «API kalitlari» ekranini ochadi: Gemini kaliti shu yerda qo'shiladi. */
    private void openKeys() {
        try {
            startActivity(new Intent().setClassName(getPackageName(), KEYS_ACTIVITY));
        } catch (RuntimeException e) {
            Log.w(TAG, "Kalitlar ekrani ochilmadi", e);
            show(t(R.string.pul_keys_missing), "");
        }
    }

    // ----------------------------------------------------------- galereyadan rasm

    private void recognizeStill(Uri uri) {
        paused = true;
        scanning = false;
        aiFrameWanted = false;
        aiGate.cancel();
        refreshLabels();
        final TextRecognizer active = recognizer;
        if (active == null) {
            show(t(R.string.pul_text_unavailable), "");
            return;
        }
        try {
            InputImage image = InputImage.fromFilePath(this, uri);
            show(t(R.string.pul_gallery_working), "");
            active.process(image)
                    .addOnSuccessListener(this::onStillRecognized)
                    .addOnFailureListener(e -> show(t(R.string.pul_gallery_error), ""));
        } catch (Exception e) {
            Log.w(TAG, "Rasmni ochib bo'lmadi", e);
            show(t(R.string.pul_gallery_error), "");
        }
    }

    private void onStillRecognized(Text result) {
        FrameEvidence evidence = BanknoteMatcher.analyze(linesOf(result));
        Decision decision = BanknoteMatcher.decideStill(evidence);
        if (decision == null) {
            show(t(R.string.pul_gallery_none), "");
        } else {
            announce(decision.index, decision.high);
        }
    }

    // ------------------------------------------------------------- tugmalar

    private void onRepeat() {
        if (!hasCameraPermission()) {
            if (permanentlyDenied) {
                openAppSettings();
            } else {
                cameraPermission.launch(Manifest.permission.CAMERA);
            }
            return;
        }
        if (lastMessage.isEmpty()) {
            show(t(R.string.pul_nothing_to_repeat), "");
            return;
        }
        if (speakerOn) {
            speaker.speak(lastMessage);
        } else {
            tvResult.announceForAccessibility(lastMessage);
        }
    }

    private boolean hasFlash() {
        return camera != null && camera.getCameraInfo().hasFlashUnit();
    }

    private void setTorch(boolean on) {
        if (!hasFlash()) {
            return;
        }
        torchOn = on;
        camera.getCameraControl().enableTorch(on);
        refreshLabels();
    }

    private void toggleTorch(boolean byUser) {
        if (!hasFlash()) {
            show(t(R.string.pul_no_flash), "");
            return;
        }
        if (byUser) {
            torchTouchedByUser = true;
        }
        setTorch(!torchOn);
    }

    private void togglePause() {
        paused = !paused;
        scanning = cameraBound && !paused;
        if (paused) {
            speaker.stop();
            aiFrameWanted = false;
            aiGate.cancel();
            show(t(R.string.pul_paused), "");
        } else {
            tracker.reset();
            lockedIndex = -1;
            lockedHigh = false;
            lockedByAi = false;
            aiOverride = false;
            repeatsLeft = 0;
            lastHintAt = 0L;
            scanStartAt = SystemClock.elapsedRealtime();
            aiGate.forgetText();
            aiGate.restartEpisode(scanStartAt);
            show(t(R.string.pul_resumed), "");
        }
        refreshLabels();
    }

    private void showMenu() {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        labels.add(t(R.string.pul_menu_gallery));
        actions.add(() -> pickImage.launch("image/*"));
        labels.add(t(speakerOn ? R.string.pul_menu_voice_off : R.string.pul_menu_voice_on));
        actions.add(this::toggleVoice);
        labels.add(t(repeatOn ? R.string.pul_menu_repeat_off : R.string.pul_menu_repeat_on));
        actions.add(this::toggleRepeat);
        labels.add(t(unitOn ? R.string.pul_menu_unit_off : R.string.pul_menu_unit_on));
        actions.add(this::toggleUnit);
        labels.add(t(R.string.pul_menu_ai_keys));
        actions.add(this::openKeys);
        labels.add(t(aiOn ? R.string.pul_menu_ai_off : R.string.pul_menu_ai_on));
        actions.add(this::toggleAi);
        labels.add(t(R.string.pul_menu_alphabet));
        actions.add(this::toggleAlphabet);
        labels.add(t(R.string.pul_menu_about));
        actions.add(this::showAbout);

        new AlertDialog.Builder(this)
                .setTitle(t(R.string.pul_menu_title))
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(t(R.string.pul_close), null)
                .show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle(t(R.string.pul_app_name))
                .setMessage(t(R.string.pul_about_text))
                .setPositiveButton(t(R.string.pul_close), null)
                .show();
    }

    private void toggleVoice() {
        speakerOn = !speakerOn;
        if (!speakerOn) {
            speaker.stop();
        }
        show(t(speakerOn ? R.string.pul_voice_on_msg : R.string.pul_voice_off_msg), "");
    }

    private void toggleRepeat() {
        repeatOn = !repeatOn;
        prefs.edit().putBoolean("repeatOn", repeatOn).apply();
        show(t(repeatOn ? R.string.pul_repeat_on_msg : R.string.pul_repeat_off_msg), "");
    }

    private void toggleUnit() {
        unitOn = !unitOn;
        prefs.edit().putBoolean("unitOn", unitOn).apply();
        show(t(unitOn ? R.string.pul_unit_on_msg : R.string.pul_unit_off_msg), "");
    }

    private void toggleAi() {
        aiOn = !aiOn;
        prefs.edit().putBoolean("aiOn", aiOn).apply();
        if (aiOn) {
            aiGate.clearCooldown();
        } else if (!aiManual) {
            // Foydalanuvchi tugma bilan yuborgan so'rov bekor qilinmaydi: avtomatik yordamni o'chirish unga tegmaydi
            aiFrameWanted = false;
            aiGate.cancel();
        }
        int message = !aiOn ? R.string.pul_ai_off_msg
                : (aiKeyCount > 0 ? R.string.pul_ai_on_msg : R.string.pul_ai_on_nokeys_msg);
        show(t(message), "");
    }

    private void toggleAlphabet() {
        newAlphabet = !newAlphabet;
        prefs.edit().putBoolean("newAlphabet", newAlphabet).apply();
        refreshLabels();
        show(t(newAlphabet ? R.string.pul_alphabet_new_on : R.string.pul_alphabet_old_on), "");
    }

    private void openAppSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null));
        startActivity(intent);
    }

    // ------------------------------------------------------------ yordamchilar

    /** Natijani ekranga chiqaradi (jonli hudud bo'lgani uchun ekran o'quvchi o'zi o'qiydi). */
    private void show(String message, String digits) {
        lastMessage = message;
        tvResult.setText(message);
        tvDigits.setText(digits);
        tvDigits.setVisibility(digits.isEmpty() ? View.GONE : View.VISIBLE);
        if (speakerOn) {
            String spoken = message;
            if (!disclaimerSpoken && speaker.isReady()) {
                // Ogohlantirish ekranning tepasida doim turadi; ilovaning o'z ovozi bilan ishlaganda
                // uni dastur ishga tushgach birinchi gapdan oldin bir marta ham aytamiz.
                disclaimerSpoken = true;
                spoken = t(R.string.pul_disclaimer) + " " + message;
            }
            speaker.speak(spoken);
        }
    }

    private void refreshLabels() {
        tvDisclaimer.setText(t(R.string.pul_disclaimer));
        btnRepeat.setText(t(R.string.pul_btn_repeat));
        btnTorch.setText(t(torchOn ? R.string.pul_btn_torch_off : R.string.pul_btn_torch_on));
        btnPause.setText(t(paused ? R.string.pul_btn_resume : R.string.pul_btn_pause));
        btnMenu.setText(t(R.string.pul_btn_menu));
        btnAi.setText(t(R.string.pul_btn_ai));
    }

    private String t(int resId) {
        return alpha(getString(resId));
    }

    private String tf(int resId, Object... args) {
        return alpha(getString(resId, args));
    }

    private String alpha(String s) {
        return newAlphabet ? Alphabet.toNew(s) : s;
    }

    private static String cap(String s) {
        if (s.isEmpty()) {
            return s;
        }
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    private boolean screenReaderActive() {
        AccessibilityManager am = (AccessibilityManager) getSystemService(Context.ACCESSIBILITY_SERVICE);
        return am != null && am.isEnabled() && am.isTouchExplorationEnabled();
    }

    @SuppressWarnings("deprecation")
    private void vibrate(long ms) {
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(ms);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Titrash ishlamadi", e);
        }
    }
}
