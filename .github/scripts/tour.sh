#!/usr/bin/env bash
# Скриншоты и видео для страницы репозитория (README): настоящее приложение на эмуляторе
# Android TV с живыми данными AniLiberty. Только пульт: D-pad, OK и Назад, как у человека.
# Результат — в каталоге media/: PNG по экранам, tour.mp4 и разметка экранов (для отладки).
set -u
OUT=media
mkdir -p "$OUT/ui"
PKG=com.anilibertytv.box

key() { # key КОД [раз] [пауза]
  local n=${2:-1} p=${3:-0.6}
  for _ in $(seq "$n"); do adb shell input keyevent "KEYCODE_$1"; sleep "$p"; done
}

dump() { # разметка экрана — по ней ждём нужный текст
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb exec-out cat /sdcard/ui.xml 2>/dev/null
}

wait_text() { # wait_text ТЕКСТ [секунд]
  local t=${2:-30}
  for _ in $(seq "$t"); do
    if dump | grep -q "$1"; then echo "есть «$1»"; return 0; fi
    sleep 1
  done
  echo "нет «$1» за $t с"
  return 1
}

shot() { # shot ИМЯ
  adb exec-out screencap -p > "$OUT/$1.png"
  dump > "$OUT/ui/$1.xml"
  echo "снимок $1"
}

stop_rec() { # screenrecord дописывает файл только после SIGINT
  adb shell pkill -INT screenrecord || true
  sleep 3
  wait "$REC" 2>/dev/null || true
}

adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb install -r "$1"

# видео всего прохода (screenrecord пишет не дольше 180 с — режем на два файла)
adb shell screenrecord --size 1920x1080 --bit-rate 12000000 --time-limit 180 /sdcard/tour1.mp4 &
REC=$!
sleep 1

adb shell am start -n "$PKG/.MainActivity"
sleep 3
shot 00-splash
wait_text "Все уголки видны" 25 && { shot 01-overscan; key DPAD_CENTER; }
wait_text "Смотреть" 60
sleep 5
shot 02-home

key DPAD_DOWN 1 1.5
key DPAD_RIGHT 2 1
sleep 2
shot 03-home-rows
key DPAD_DOWN 2 1.5
sleep 2
shot 04-home-rows-2

key DPAD_CENTER 1 1
wait_text "Эпизод" 30
sleep 5
shot 05-release
key DPAD_DOWN 1 1.5
sleep 2
shot 06-release-episodes

# эпизод: у гостя сначала реклама, как на сайте; потом серия
key DPAD_CENTER 1 1
sleep 8
shot 07-player-start
sleep 30
shot 08-player
key DPAD_CENTER 1 2
shot 09-player-controls
key DPAD_DOWN 1 2
shot 10-player-episodes

stop_rec
adb shell screenrecord --size 1920x1080 --bit-rate 12000000 --time-limit 150 /sdcard/tour2.mp4 &
REC=$!
sleep 1

key BACK 1 1
key BACK 1 1
key BACK 1 2
sleep 2
shot 11-after-player
# назад на главную, если ещё не там
dump | grep -q "Подробнее" || key BACK 1 2

# боковое меню: ← открывает его на текущем разделе (главная)
key DPAD_LEFT 3 0.8
sleep 1
shot 12-rail
key DPAD_DOWN 1 0.8   # «Каталог»
key DPAD_CENTER 1 1
sleep 6
shot 13-catalog

key DPAD_LEFT 4 0.8
key DPAD_DOWN 1 0.8   # «Расписание»
key DPAD_CENTER 1 1
sleep 6
shot 14-schedule

key DPAD_LEFT 4 0.8
key DPAD_UP 3 0.8     # «Поиск»
key DPAD_CENTER 1 1
sleep 3
# набираем запрос своей клавиатурой: несколько букв подряд
key DPAD_CENTER 1 0.8
key DPAD_RIGHT 1 0.5
key DPAD_CENTER 1 0.8
sleep 4
shot 15-search

key BACK 1 1
key DPAD_LEFT 4 0.8
key DPAD_DOWN 4 0.8   # «Моё»
key DPAD_CENTER 1 1
sleep 4
shot 16-my

key DPAD_LEFT 4 0.8
key DPAD_DOWN 2 0.8   # «Настройки»
key DPAD_CENTER 1 1
sleep 3
shot 17-settings

stop_rec
adb pull /sdcard/tour1.mp4 "$OUT/" || true
adb pull /sdcard/tour2.mp4 "$OUT/" || true
adb logcat -d -t 2000 > "$OUT/logcat.txt" || true
ls -la "$OUT"
