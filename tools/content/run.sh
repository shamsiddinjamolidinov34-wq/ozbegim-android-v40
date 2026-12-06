#!/bin/bash
# Matn qoidalari (content paketi, Android'siz) tekshiruvi. Kotlin kompilyatori kerak: kotlinc PATH'da bo'lsa shuni, bo'lmasa
# KOTLINC o'zgaruvchisida ko'rsatilgan yo'lni ishlatadi (masalan, Android Studio plaginidagi kotlinc yoki https://kotlinlang.org dan).
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$HERE/../.."

# Himoya 1: regekslarda \d bo'lmasligi kerak. JVM'da \d faqat 0-9 ni taniydi, Android'da (ICU) esa har qanday yozuvning raqamini
# (masalan, matematik qalin "𝟏𝟐𝟑"); keyin Long.parseLong istisno tashlab, matn qoidalari butunlay to'xtardi. Bu tekshiruv JVM'da
# \d dan foydalanishni tutib bo'lmaydi, shuning uchun manba matni tekshiriladi (izoh qatorlari hisobga olinmaydi). [0-9] ishlating.
BAD=0
for f in "$ROOT"/app/src/main/java/uz/ekranoquvchi/mvp/content/SpeechNormalizer.kt "$ROOT"/app/src/main/java/uz/ekranoquvchi/mvp/content/PhoneFormat.kt; do
  if grep -nE '\\d' "$f" | grep -vE '^[0-9]+:[[:space:]]*(\*|//|/\*)'; then
    echo "XATO: $f da regeksda \\d bor: [0-9] ishlating." >&2
    BAD=1
  fi
done
[ "$BAD" = 0 ] || exit 1
KC="${KOTLINC:-kotlinc}"
if ! command -v "$KC" >/dev/null 2>&1; then
  echo "kotlinc topilmadi. Kotlin kompilyatorini o'rnating yoki KOTLINC=/yo'l/kotlinc bilan ishga tushiring." >&2
  exit 2
fi
OUT="$(mktemp -d)"
"$KC" -d "$OUT" "$ROOT"/app/src/main/java/uz/ekranoquvchi/mvp/content/*.kt "$HERE/DigitsCheck.kt" 2>&1 | grep -v '^warning' || true
STDLIB="$(dirname "$(command -v "$KC")")/../lib/kotlin-stdlib.jar"
java -cp "$OUT:$STDLIB" DigitsCheckKt
