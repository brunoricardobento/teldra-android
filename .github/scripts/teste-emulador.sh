#!/usr/bin/env bash
# Corre o teste do leitor de música no emulador e recolhe capturas e registo.
set -u
APP=io.github.brunoricardobento.teldra
OUT=emulador
mkdir -p "$OUT"
APK=$(ls android/build/outputs/apk/debug/*-debug.apk | head -1)
TEST_APK=$(ls android/build/outputs/apk/androidTest/debug/*.apk | head -1)
echo "APK: $APK"; echo "Testes: $TEST_APK"
adb install -r -g "$APK"
adb install -r -g "$TEST_APK"
adb shell pm grant "$APP" android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am instrument -w -r \
  -e class com.drdisagree.teledrive.music.MusicPlayerEmulatorTest \
  "$APP.test/androidx.test.runner.AndroidJUnitRunner" | tee "$OUT/resultado.txt"
# Volta pelos ecrãs (capturas ui-*.png para rever a interface); não decide o resultado.
adb shell am instrument -w -r \
  -e class com.drdisagree.teledrive.ui.UiTourEmulatorTest \
  "$APP.test/androidx.test.runner.AndroidJUnitRunner" > "$OUT/resultado-ui.txt" || true
adb logcat -d > "$OUT/logcat.txt" || true
adb pull "/sdcard/Android/data/$APP/files/capturas" "$OUT/" || true
if grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" "$OUT/resultado.txt"; then
  echo "O teste falhou: ver $OUT/resultado.txt e $OUT/logcat.txt"
  exit 1
fi
grep -q "OK (" "$OUT/resultado.txt"
