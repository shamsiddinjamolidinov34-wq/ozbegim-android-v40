#!/bin/bash
# Kalit almashtirish va kalitni sinash mantig'ini sinaydi (internet va haqiqiy kalit kerak emas).
# Faqat JDK 17+ kerak. Ishga tushirish:  bash tools/keytest/run.sh
set -e
cd "$(dirname "$0")/../.."
OUT="$(mktemp -d)"
JAVAC=javac; command -v javac >/dev/null 2>&1 || JAVAC="java -m jdk.compiler/com.sun.tools.javac.Main"
$JAVAC -Xlint:all -d "$OUT" kalitlar/src/main/java/uz/ekranoquvchi/kalitlar/*.java tools/keytest/*.java
echo "=== Kalit almashtirish sinovi ===";  java -cp "$OUT" KeyTest
echo;  echo "=== Kalitni sinash moduli sinovi ===";  java -cp "$OUT" DiagTest
