#!/bin/bash
# Pul tanuvchi mantig'ini sinaydi: banknota aniqlash (so'm, manat, dollar, yevro), dollar yozuvlari, sun'iy intellekt javobini
# tahlil qilish, kalit almashtirish natijasini xato turlariga o'tkazish, ekran va resurs tekshiruvlari.
# Internet, telefon va Gradle kerak emas; faqat JDK 17+. Ishga tushirish (O'zbegim loyihasi papkasidan):  bash tools/pultanuvchi/run.sh
set -e
cd "$(dirname "$0")/../.."
OUT="$(mktemp -d)"
JAVAC=javac; command -v javac >/dev/null 2>&1 || JAVAC="java -m jdk.compiler/com.sun.tools.javac.Main"
P=pultanuvchi/src/main/java/uz/pultanuvchi
$JAVAC -encoding UTF-8 -Xlint:all -d "$OUT" kalitlar/src/main/java/uz/ekranoquvchi/kalitlar/*.java \
  $P/CurrencyInfo.java $P/Banknote.java $P/Banknotes.java $P/FrameEvidence.java $P/Decision.java $P/Alphabet.java \
  $P/BanknoteMatcher.java $P/DenominationTracker.java $P/AiAnswer.java $P/AiResult.java $P/AiGate.java $P/Nv21.java \
  tools/pultanuvchi/LogicCheck.java
java -cp "$OUT" LogicCheck
