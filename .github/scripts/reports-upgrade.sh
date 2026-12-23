#!/usr/bin/env bash
# Проверка по отчётам: обновление поверх прошлой версии (48.2) и обрыв питания во время загрузки (47.8).
# Аргумент — папка для снимков. Приложения собраны шагом «Прошлая версия»: apk/old.apk, new.apk, test.apk.
set -u
out=$1; code=0
RUNNER=com.anilibertytv.box.baselineprofile/androidx.test.runner.AndroidJUnitRunner
settle() { adb shell settings put global hidden_api_policy 1; adb logcat -G 16M; }
part() {
  echo "=== $1 ==="
  adb shell am instrument -w -e class "com.anilibertytv.box.baselineprofile.ReportsUpgrade#$1" -e reports 1 \
    -e androidx.benchmark.suppressErrors EMULATOR,LOW-BATTERY,DEBUGGABLE \
    -e alias romelia-senki -e ep3 a3059470-3701-4fda-8775-10874faf7fdd $RUNNER < /dev/null > part.txt 2>&1
  grep -E "^OK \(|FAILURES|Не прошли|Exception" part.txt | head -5
  grep -q "^OK (" part.txt || code=1
}
settle
adb install -r apk/old.apk; adb install -r -t apk/test.apk
part beforeUpdate
adb install -r apk/new.apk || code=1
part afterUpdate
part beforePowerLoss
mkdir -p "$out"
adb logcat -d -v raw -s REPORTS:I | tee "$out/result.txt"
adb logcat -d -v time -s Prefetch:I > "$out/prefetch-before.txt"; tail -2 "$out/prefetch-before.txt"
adb logcat -d -b crash | grep -A25 "com.anilibertytv.box" | grep -v baselineprofile | head -60 | tee "$out/crash.txt"
echo "=== обрыв питания: ядро перезапускается сразу, несохранённое на диск пропадает ==="
boot=$(adb shell cat /proc/sys/kernel/random/boot_id | tr -d '\r')
adb root > /dev/null 2>&1; adb wait-for-device
timeout 10 adb shell "echo 1 > /proc/sys/kernel/sysrq; echo b > /proc/sysrq-trigger" || true
sleep 5
for _ in $(seq 1 60); do
  now=$(timeout 10 adb shell cat /proc/sys/kernel/random/boot_id 2> /dev/null | tr -d '\r')
  [ -n "$now" ] && [ "$now" != "$boot" ] && [ "$(timeout 10 adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break
  sleep 3
done
echo "загрузка $boot → ${now:-нет ответа}"
if [ -z "$now" ] || [ "$now" = "$boot" ]; then echo "НЕТ | 47.8 | эмулятор не перезагрузился"; code=1; else
  sleep 20; settle; adb shell input keyevent 82
  part afterPowerLoss
  adb logcat -d -v raw -s REPORTS:I | tee -a "$out/result.txt"
  adb logcat -d -v time -s Prefetch:I > "$out/prefetch.txt"; head -5 "$out/prefetch.txt"
  adb logcat -d -v time -s AppLog:I > "$out/applog.txt"; grep -vE " (I|W) (ads|startup)" "$out/applog.txt" | tail -40 | cut -c1-260
  adb logcat -d -b crash | grep -A25 "com.anilibertytv.box" | grep -v baselineprofile | head -60 | tee -a "$out/crash.txt"
fi
adb pull /sdcard/Download/reports/. "$out"/ > /dev/null || true
exit $code
