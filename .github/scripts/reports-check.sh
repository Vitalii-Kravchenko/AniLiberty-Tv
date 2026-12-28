#!/usr/bin/env bash
# Проверка по отчётам на одном эмуляторе (workflow «Проверка по отчётам»).
# Аргументы: класс проверки, масштаб текста, профиль экрана. Итог по пунктам — в журнале задания, снимки — в reports/<проверка>-<экран>-<текст>/.
set -u
class=$1; scale=${2:-1.0}
# обновление поверх прошлой версии и обрыв питания: между частями проверки приложение ставят заново, а эмулятор гасят
[ "$class" = ReportsUpgrade ] && exec bash .github/scripts/reports-upgrade.sh "reports/$class-${3:-tv}-$scale"
[ "$class" = ReleaseCheck ] && exec bash .github/scripts/release-check.sh
# снимки каждого эмулятора — в своей папке: артефакты потом складываются вместе
out=reports/$class-${3:-tv}-$scale
# проверке нужен скрытый метод — выключить проводную сеть эмулятора
adb shell settings put global hidden_api_policy 1
adb logcat -G 16M || true
# просьбы проверки к компьютеру: скорость интернета (Мбит/с, 0 — полная) и адрес, который не отвечает
net=$(ip route show default | awk '{print $5; exit}')
# сколько Мбит/с на самом деле получает эта машина: 4 с качаем большой файл
measured() { curl -s -m 4 -o /dev/null -w '%{speed_download}' http://archive.ubuntu.com/ubuntu/ls-lR.gz | awk '{printf "%.1f", $1 * 8 / 1000000}'; }
free_speed() {
  sudo iptables -S INPUT | grep -- '--hashlimit-name reports' | sed 's/^-A/-D/' | while read -r rule; do echo "$rule" | xargs sudo iptables; done
  return 0
}
host() {
  case "$1" in
    "speed 0") free_speed; echo "полная скорость: $(measured) Мбит/с" ;;
    "speed "*)
      # лишние пакеты отбрасываем на входе: очередь tc у сетевой карты бывает занята самим GitHub,
      # и ограничение молча не работало (5 Мбит/с на словах, 14 на деле)
      free_speed
      sudo ethtool -K "$net" gro off lro off 2> /dev/null
      kb=$(( ${1#speed } * 125 ))
      sudo iptables -I INPUT -i "$net" -p tcp -m hashlimit --hashlimit-name reports --hashlimit-above ${kb}kb/s --hashlimit-burst $(( kb + 64 ))kb -j DROP || return 1
      echo "просили ${1#speed } Мбит/с, на деле $(measured)" ;;
    "block "*) echo "127.0.0.1 ${1#block } # reports" | sudo tee -a /etc/hosts && sudo resolvectl flush-caches ;;
    # вопрос серверу аккаунта: «account <номер> <команда> <параметры>», ответ — в debug.reports.answer
    "account "*)
      set -- $1; shift 2
      answer=$(curl -s -m 20 "http://127.0.0.1:8099/_test/$(IFS=/; echo "$*")")
      echo "ответ: $answer"
      adb shell "setprop debug.reports.answer '${answer:-none}'" < /dev/null ;;
    unblock) sudo sed -i '/# reports$/d' /etc/hosts && sudo resolvectl flush-caches ;;
    *) return 1 ;;
  esac
}
adb logcat -c || true
# аккаунт проверяем с подставным сервером: всё, кроме аккаунта, он берёт с сайта
case "$class" in ReportsAccount*|ReadmeShots)
  python3 .github/scripts/fake_account.py > account.txt 2>&1 &
  account=$!
  for _ in $(seq 1 90); do grep -q готов account.txt && break; sleep 1; done
  cat account.txt
  adb shell settings put global aniliberty_api http://10.0.2.2:8099 ;;
esac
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
# случайный пульт: настоящих отчётов из проверки быть не должно — адрес, куда они уходят, закрываем
case "$class" in *Walk) host "block aniliberty-tv-reports.vitalii-kravchenko-work.workers.dev" ;; esac
# у каждого эмулятора и запуска — свои нажатия; номер пишется в журнал, с ним их можно повторить (SEED)
seed=$(echo "${SEED:-}" | tr -cd 0-9)
[ -n "$seed" ] || seed=$(echo "${GITHUB_RUN_ID:-1}-${3:-tv}-$scale" | cksum | cut -d' ' -f1)
# средняя серия «Сейлор Мун: Кристалл» — на ней частота кадров не измерялась
[ "$class" = ReportsRates ] && sailor=$(curl -s https://anilibria.top/api/v1/anime/releases/bishoujo-senshi-sailor-moon | jq -r '.episodes | .[length / 2 | floor].id')
if [ "$class" = ReportsFps ]; then
  python3 .github/scripts/fps_titles.py "${PART:-0}" 4 > fps.txt; wc -l fps.txt
  adb push fps.txt /data/local/tmp/fps.txt && adb shell chmod 644 /data/local/tmp/fps.txt
fi
if [ "$class" = ReportsSpeed ]; then
  # проверка сама звёздочки в пути не раскрывает
  echo 'cat /proc/$1/task/*/stat' > threads.sh && adb push threads.sh /data/local/tmp/threads.sh && adb shell chmod 644 /data/local/tmp/threads.sh
fi
A=-Pandroid.testInstrumentationRunnerArguments
# эмулятор упал — от него остаётся снимок памяти: по нему видно, где именно (отладчик на живом эмуляторе его вешает)
qemu=$(pgrep -f qemu-system | head -1)
sudo sysctl -q -w kernel.core_pattern=/tmp/core.%p fs.suid_dumpable=1
sudo prlimit --pid "$qemu" --core=unlimited && echo 0x1 | sudo tee "/proc/$qemu/coredump_filter" > /dev/null
exe=$(readlink "/proc/$qemu/exe")
# каждый пункт — в журнал сразу: если эмулятор пропадёт, видно, что успело пройти и на чём он упал
adb logcat -v time -s REPORTS:I &
# сценарий встал — останавливаем его раньше, чем кончится время задания: снимки и журнал ещё успеют сохраниться
timeout 4200 ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest -Paniliberty.x86=true \
  $A.class=com.anilibertytv.box.baselineprofile.$class $A.reports=1 $A.fontScale=$scale \
  $A.androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY,DEBUGGABLE \
  $A.fresh=$fresh $A.announce=$announce $A.alias=romelia-senki $A.ep3=a3059470-3701-4fda-8775-10874faf7fdd $A.dur3=1421 $A.op3=118 \
  $A.season=kanojo-okarishimasu $A.last=95d43834-789e-11ec-ae92-0242ac120002 $A.durLast=1437 $A.seed=$seed $A.sailor=${sailor:-none} $A.look=${LOOK:-none}
code=$?
kill $helper ${account:-} 2> /dev/null; pkill -f 'REPORTS_HOST:I'
# эмулятор иногда падает сам (видеокарта у него программная), а adb ждал бы его до конца отведённого времени
lost() {
  free -m | head -2; sudo dmesg | grep -iE "segfault|trap|oom|killed" | tail -5
  pgrep -f qemu-system > /dev/null && echo "процесс эмулятора ещё жив" || echo "процесс эмулятора завершился"
  sleep 20; sudo ls -l /tmp/ | grep core; sudo find /tmp "$HOME/.android" -name "*.dmp" -size +0 2> /dev/null
  core=$(sudo find /tmp -maxdepth 1 -name 'core.*' | head -1)
  [ -n "$core" ] || return
  { sudo apt-get update -q; sudo apt-get install -y gdb; } > apt.txt 2>&1 || tail -3 apt.txt
  sudo gdb -q -batch "$exe" "$core" -ex 'set pagination off' -ex bt -ex 'x/6i $pc-12' -ex 'info symbol $pc' -ex 'info registers' 2>&1 | grep -vE "^\[New|warning|^Reading" | cut -c1-260 | head -90
}
timeout 60 adb wait-for-device || { lost;  echo "::error::эмулятор пропал посреди проверки — это не приложение, перезапустите"; exit 1; }
host "speed 0" > /dev/null 2>&1
mkdir -p "$out"
adb pull /sdcard/Download/reports/. "$out"/ > /dev/null || true
adb logcat -d -v raw -s REPORTS:I | tee "$out/result.txt"
cp host.txt "$out"/ 2> /dev/null; cat host.txt
[ -f account.txt ] && { cp account.txt "$out"/; echo "=== сервер аккаунта ==="; tail -60 account.txt | cut -c1-300; }
echo "=== зеркала с этой машины в конце ==="; mirrors
echo "=== загрузчик серий ==="
adb logcat -d -v time -s Prefetch:I > "$out/prefetch.txt"; awk 'NR % 15 == 1' "$out/prefetch.txt" | tail -40
echo "=== журнал приложения ==="
adb logcat -d -v time -s AppLog:I > "$out/applog.txt"; grep -vE " (I|W) (ads|startup)" "$out/applog.txt" | tail -60 | cut -c1-260
echo "=== падения и зависания приложения ==="
adb logcat -d -b crash | grep -A25 "com.anilibertytv.box" | grep -v baselineprofile | head -60 | tee "$out/crash.txt"
adb logcat -d -s ActivityManager:E | grep -A4 "ANR in com.anilibertytv.box" | head -40 | tee -a "$out/crash.txt"
# чем был занят главный поток, когда система сочла приложение зависшим
adb shell dumpsys dropbox --print data_app_anr 2> /dev/null < /dev/null > "$out/anr.txt"
grep -a -m 3 -A45 '^"main"' "$out/anr.txt" | cut -c1-200
exit $code
