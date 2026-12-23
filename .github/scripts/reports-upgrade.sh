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
    -e alias romelia-senki -e ep3 a3059470-3701-4fda-8775-10874faf7fdd \
    -e season kanojo-okarishimasu -e last 95d43834-789e-11ec-ae92-0242ac120002 $RUNNER < /dev/null > part.txt 2>&1
  grep -E "^OK \(|FAILURES|Не прошли|Exception" part.txt | head -5
  grep -q "^OK (" part.txt || code=1
}
settle
# вход в аккаунт — на подставном сервере, как в ReportsAccount: просьбы проверки «account <номер> <команда>»
python3 .github/scripts/fake_account.py > account.txt 2>&1 &
account=$!
for _ in $(seq 1 90); do grep -q готов account.txt && break; sleep 1; done
adb shell settings put global aniliberty_api http://10.0.2.2:8099
{ adb logcat -v raw -s REPORTS_HOST:I | while IFS= read -r cmd; do
  case "$cmd" in "account "*) ;; *) continue ;; esac
  set -- $cmd; shift 2
  answer=$(curl -s -m 20 "http://127.0.0.1:8099/_test/$(IFS=/; echo "$*")")
  echo "$cmd → $answer"
  adb shell "setprop debug.reports.answer '${answer:-none}'" < /dev/null
  adb shell "setprop debug.reports.host '$cmd'" < /dev/null
done; } > host.txt 2>&1 &
adb install -r apk/old.apk; adb install -r -t apk/test.apk
part beforeUpdate
adb install -r apk/new.apk || code=1
part afterUpdate
part beforePowerLoss
mkdir -p "$out"
adb logcat -d -v raw -s REPORTS:I | tee "$out/result.txt"
adb logcat -d -v time -s Prefetch:I > "$out/prefetch-before.txt"; tail -2 "$out/prefetch-before.txt"
adb logcat -d -b crash | grep -A25 "com.anilibertytv.box" | grep -v baselineprofile | head -60 | tee "$out/crash.txt"
echo "=== обрыв питания: эмулятор убит на ходу (kill -9) и включён снова с тем же диском ==="
boot=$(adb shell cat /proc/sys/kernel/random/boot_id | tr -d '\r')
pid=$(pgrep -f 'qemu-system.* -avd ' | head -1)
mapfile -d '' -t cmd < "/proc/$pid/cmdline"
echo "процесс $pid: ${cmd[*]:1}"
kill -9 "$pid"; sleep 3
find "${ANDROID_AVD_HOME:-$HOME/.android/avd}" -name '*.lock' -exec rm -rf {} + 2> /dev/null
nohup "$ANDROID_HOME/emulator/emulator" "${cmd[@]:1}" > emulator.log 2>&1 < /dev/null &
sleep 10
for _ in $(seq 1 80); do
  now=$(timeout 10 adb shell cat /proc/sys/kernel/random/boot_id 2> /dev/null | tr -d '\r')
  [ -n "$now" ] && [ "$now" != "$boot" ] && [ "$(timeout 10 adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break
  sleep 3
done
echo "загрузка $boot → ${now:-нет ответа}"
if [ -z "$now" ] || [ "$now" = "$boot" ]; then echo "НЕТ | 47.8 | эмулятор не перезагрузился"; tail -20 emulator.log; code=1; else
  sleep 30; settle; adb shell input keyevent 82
  part afterPowerLoss
  adb logcat -d -v raw -s REPORTS:I | tee -a "$out/result.txt"
  adb logcat -d -v time -s Prefetch:I > "$out/prefetch.txt"; head -5 "$out/prefetch.txt"
  adb logcat -d -v time -s AppLog:I > "$out/applog.txt"; grep -vE " (I|W) (ads|startup)" "$out/applog.txt" | tail -40 | cut -c1-260
  adb logcat -d -b crash | grep -A25 "com.anilibertytv.box" | grep -v baselineprofile | head -60 | tee -a "$out/crash.txt"
fi
adb pull /sdcard/Download/reports/. "$out"/ > /dev/null || true
kill $account 2> /dev/null; pkill -f 'REPORTS_HOST:I'
cp host.txt account.txt "$out"/; echo "=== сервер аккаунта ==="; tail -30 account.txt | cut -c1-300
exit $code
