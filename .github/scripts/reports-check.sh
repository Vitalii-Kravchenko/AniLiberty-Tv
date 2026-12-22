#!/usr/bin/env bash
# Проверка по отчётам на одном эмуляторе (workflow «Проверка по отчётам»).
# Аргументы: класс проверки, масштаб текста, профиль экрана. Итог по пунктам — в журнале задания, снимки — в reports/<проверка>-<экран>-<текст>/.
set -u
class=$1; scale=${2:-1.0}
# снимки каждого эмулятора — в своей папке: артефакты потом складываются вместе
out=reports/$class-${3:-tv}-$scale
# проверке нужен скрытый метод — выключить проводную сеть эмулятора
adb shell settings put global hidden_api_policy 1
adb logcat -G 16M || true
A=-Pandroid.testInstrumentationRunnerArguments
./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest -Paniliberty.x86=true \
  $A.class=com.anilibertytv.box.baselineprofile.$class $A.reports=1 $A.fontScale=$scale \
  $A.androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY,DEBUGGABLE \
  $A.alias=romelia-senki $A.ep3=a3059470-3701-4fda-8775-10874faf7fdd $A.dur3=1421 \
  $A.season=kanojo-okarishimasu $A.last=95d43834-789e-11ec-ae92-0242ac120002 $A.durLast=1437
code=$?
mkdir -p "$out"
adb pull /sdcard/Download/reports/. "$out"/ > /dev/null || true
adb logcat -d -v raw -s REPORTS:I | tee "$out/result.txt"
echo "=== падения и зависания приложения ==="
adb logcat -d -b crash | grep -A25 "com.anilibertytv.box" | grep -v baselineprofile | head -60 | tee "$out/crash.txt"
adb logcat -d -s ActivityManager:E | grep "ANR in com.anilibertytv.box" | head | tee -a "$out/crash.txt"
exit $code
