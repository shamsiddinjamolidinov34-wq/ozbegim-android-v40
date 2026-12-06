package uz.tinglaymiz.app;

import android.app.Application;

/**
 * O'zbegim ilovasi ":youtube" jarayonini ishga tushirganda bir marta chaqiradigan kirish nuqtasi.
 * (Avval alohida ilovaning o'z Application sinfi bajargan ish: xato jurnalini o'rnatish.)
 */
public final class YoutubeBoot {
    private YoutubeBoot() {
    }

    public static void init(Application app) {
        ErrorLog.install(app);
    }
}
