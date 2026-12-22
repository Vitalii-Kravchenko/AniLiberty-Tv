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
# просьбы проверки к компьютеру: скорость интернета (Мбит/с, 0 — полная) и адрес, который не отвечает
net=$(ip route show default | awk '{print $5; exit}')
host() {
  case "$1" in
    "speed 0") sudo tc filter del dev "$net" ingress pref 7 2> /dev/null; sudo ip link del ifb0 2> /dev/null; return 0 ;;
    "speed "*)
      # на машинах GitHub точка входа (clsact) у сетевой карты бывает уже занята — тогда берём её
      sudo tc qdisc show dev "$net" | grep -qE "clsact|ingress" || sudo tc qdisc add dev "$net" clsact || return 1
      sudo tc filter del dev "$net" ingress pref 7 2> /dev/null
      if sudo modprobe ifb numifbs=0 2> /dev/null && sudo ip link add ifb0 type ifb && sudo ip link set ifb0 up; then
        sudo tc qdisc add dev ifb0 root tbf rate "${1#speed }mbit" burst 64kb latency 200ms &&
          sudo tc filter add dev "$net" ingress pref 7 protocol ip u32 match u32 0 0 action mirred egress redirect dev ifb0
      else
        sudo tc filter add dev "$net" ingress pref 7 protocol ip u32 match u32 0 0 action police rate "${1#speed }mbit" burst 200k drop
      fi ;;
    "block "*) echo "127.0.0.1 ${1#block } # reports" | sudo tee -a /etc/hosts && sudo resolvectl flush-caches ;;
    unblock) sudo sed -i '/# reports$/d' /etc/hosts && sudo resolvectl flush-caches ;;
    *) return 1 ;;
  esac
}
adb logcat -c || true
# видно ли зеркала с этой машины: бывает, что одно из них не отвечает машинам GitHub
mirrors() { for h in aniliberty.top anilibria.top; do echo "$h: $(curl -s -m 15 -o /dev/null -w '%{http_code} за %{time_total} с' "https://$h/api/v1/app/status")"; done; }
echo "=== зеркала с этой машины ==="; mirrors
{ adb logcat -v raw -s REPORTS_HOST:I | while IFS= read -r cmd; do
  case "$cmd" in -*|"") continue ;; esac
  echo "просьба: $cmd"
  if host "$cmd"; then answer=$cmd; else answer="fail $cmd"; fi
  adb shell "setprop debug.reports.host '$answer'" < /dev/null
done; } > host.txt 2>&1 &
helper=$!
# аниме, у которого серия вышла последней: у неё есть дата «сегодня в …»
fresh=$(curl -s "https://anilibria.top/api/v1/anime/releases/latest?limit=1" | jq -r '.[0].alias')
# анонс: ещё ни одной серии и не в озвучке
announce=$(curl -s "https://anilibria.top/api/v1/anime/catalog/releases?limit=20&f%5Bsorting%5D=YEAR_DESC&include=alias,is_in_production,fresh_at" \
  | jq -r '[.data[] | select((.is_in_production | not) and .fresh_at == null)][0].alias')
A=-Pandroid.testInstrumentationRunnerArguments
./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest -Paniliberty.x86=true \
  $A.class=com.anilibertytv.box.baselineprofile.$class $A.reports=1 $A.fontScale=$scale \
  $A.androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY,DEBUGGABLE \
  $A.fresh=$fresh $A.announce=$announce $A.alias=romelia-senki $A.ep3=a3059470-3701-4fda-8775-10874faf7fdd $A.dur3=1421 $A.op3=118 \
  $A.season=kanojo-okarishimasu $A.last=95d43834-789e-11ec-ae92-0242ac120002 $A.durLast=1437
code=$?
kill $helper 2> /dev/null; pkill -f 'REPORTS_HOST:I'
host "speed 0" > /dev/null 2>&1
mkdir -p "$out"
adb pull /sdcard/Download/reports/. "$out"/ > /dev/null || true
adb logcat -d -v raw -s REPORTS:I | tee "$out/result.txt"
cp host.txt "$out"/ 2> /dev/null; cat host.txt
echo "=== зеркала с этой машины в конце ==="; mirrors
echo "=== загрузчик серий ==="
adb logcat -d -v time -s Prefetch:I > "$out/prefetch.txt"; awk 'NR % 15 == 1' "$out/prefetch.txt" | tail -40
echo "=== журнал приложения ==="
adb logcat -d -v time -s AppLog:I > "$out/applog.txt"; grep -vE " (I|W) (ads|startup)" "$out/applog.txt" | tail -60 | cut -c1-260
echo "=== падения и зависания приложения ==="
adb logcat -d -b crash | grep -A25 "com.anilibertytv.box" | grep -v baselineprofile | head -60 | tee "$out/crash.txt"
adb logcat -d -s ActivityManager:E | grep "ANR in com.anilibertytv.box" | head | tee -a "$out/crash.txt"
exit $code
