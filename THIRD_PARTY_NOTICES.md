# Uchinchi tomon kutubxonalari va litsenziyalar

O'zbegim quyidagi ochiq kutubxonalardan foydalanadi. Litsenziya matnlari `LICENSES/` papkasida (APK ichida ham:
`assets/licenses/`). Jadvaldagi litsenziyalar Gradle bog'liqliklari bo'yicha tuzilgan; nashr qilishdan oldin har birini
kutubxonaning rasmiy sahifasidan bir marta tasdiqlang (versiyalar o'zgaradi).

| Kutubxona | Qayerda | Litsenziya |
|---|---|---|
| AndroidX (appcompat, core, activity, preference, camera, media3, compose) | hamma modul | Apache-2.0 |
| OkHttp 4.12 | tarmoq | Apache-2.0 |
| kotlinx-coroutines 1.9 | hamma modul | Apache-2.0 |
| PdfBox-Android 2.0.27 | barchasibittada | Apache-2.0 |
| **NewPipeExtractor** | youtube | **GPL-3.0-or-later** |
| jump3r 1.0.5 (LAME porti) | barchasibittada (MP3 kodlash) | LGPL-2.1 |
| Google ML Kit text-recognition 16.0.1 | pultanuvchi | ML Kit shartlari (ochiq kod emas) |
| desugar_jdk_libs_nio 2.1.5 | app | GPL-2.0 + Classpath istisnosi |

## MUHIM: GPL-3.0 (NewPipeExtractor) oqibati

`youtube` moduli NewPipeExtractor'ni (GPL-3.0-or-later) bog'laydi. GPL ilovani bir butun deb hisoblaydi: shu modul bilan
yig'ilgan APK'ni boshqalarga tarqatsangiz (Google Play, sayt, Telegram, fayl almashish), butun ilovaning manba kodini GPL-3.0
ostida, APK oluvchilarga taklif qilishingiz shart. Ikki yo'l bor:

1. ilova kodini GPL-3.0 ostida ochiq e'lon qilish (manba kodiga havola: ilovada va do'kon sahifasida), yoki
2. `youtube` modulini (va `settings.gradle.kts`, `app/build.gradle.kts` dagi unga havolalarni) olib tashlash.

Bu huquqiy masala: qaror sizniki, kerak bo'lsa huquqshunosga murojaat qiling. Ilovani faqat o'zingiz yoki yopiq guruhda
sinayotgan bo'lsangiz, tarqatish yo'q, majburiyat ham paydo bo'lmaydi.

## APK ichidagi litsenziya fayllari

`app/build.gradle.kts` dagi `packaging.resources.excludes` kutubxonalarning `META-INF/LICENSE*` va `NOTICE*` fayllarini APK'ga
qo'shmaydi (aks holda bir xil nomli fayllar to'qnashib, qurish to'xtaydi). Shu sabab litsenziya matnlari va ushbu ro'yxat
alohida `assets/licenses/` papkasida joylashtirilgan.
