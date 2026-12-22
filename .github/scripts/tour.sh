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

# карточка в ряду «Новые эпизоды» → страница релиза
key DPAD_CENTER 1 1
wait_text "Эпизод" 30
sleep 5
shot 05-release
# фокус на «Смотреть»; вниз — ряд эпизодов, и обратно
key DPAD_DOWN 3 1.2
sleep 2
shot 06-release-episodes
key BACK 1 2
wait_text "Новые эпизоды" 20
shot 11-home-again

stop_rec
adb shell screenrecord --size 1920x1080 --bit-rate 12000000 --time-limit 170 /sdcard/tour2.mp4 &
REC=$!
sleep 1

# боковое меню: ← открывает его на текущем разделе (главная)
key DPAD_LEFT 4 0.8
sleep 1
shot 12-rail
key DPAD_DOWN 1 0.8   # «Каталог»
key DPAD_CENTER 1 1
sleep 6
shot 13-catalog

key DPAD_LEFT 5 0.8
key DPAD_DOWN 1 0.8   # «Расписание»
key DPAD_CENTER 1 1
sleep 6
shot 14-schedule

key DPAD_LEFT 5 0.8
key DPAD_UP 3 0.8     # «Поиск»
key DPAD_CENTER 1 1
sleep 3
shot 15-search-empty
# «маг» своей клавиатурой: фокус начинается на «й»
key DPAD_DOWN 2 0.6; key DPAD_RIGHT 3 0.6; key DPAD_CENTER 1 0.8   # м
key DPAD_UP 1 0.6; key DPAD_CENTER 1 0.8                           # а
key DPAD_UP 1 0.6; key DPAD_RIGHT 3 0.6; key DPAD_CENTER 1 0.8     # г
sleep 6
shot 16-search

key DPAD_LEFT 8 0.5
key DPAD_DOWN 5 0.8   # «Жанры»
key DPAD_CENTER 1 1
sleep 5
shot 17-genres

key DPAD_LEFT 5 0.8
key DPAD_DOWN 1 0.8   # «Настройки»
key DPAD_CENTER 1 1
sleep 3
shot 18-settings
key DPAD_DOWN 6 0.6   # «Интерфейс»
key DPAD_CENTER 1 2
shot 19-settings-interface

stop_rec

# эпизод — последним: пока идёт видео, экран не прочитать (uiautomator ждёт покоя), и «Назад» вслепую
# раньше уводил весь остальной проход не туда. Рекламы в сборке для эмулятора нет (BuildConfig.EMULATOR)
adb shell am force-stop "$PKG"
adb shell am start -n "$PKG/.MainActivity"
wait_text "Новые эпизоды" 60
# главная уже собрана, но заставка ещё на экране и кнопки не пропускает; на эмуляторе она идёт долго
sleep 15
key DPAD_DOWN 1 1.5
key DPAD_RIGHT 2 1
key DPAD_CENTER 1 1
wait_text "В коллекцию" 30
sleep 3
# третья серия: есть и предыдущая, и следующая — на панели все кнопки
key DPAD_DOWN 3 1.2
key DPAD_RIGHT 2 1
key DPAD_CENTER 1 1
# видео на эмуляторе начинается не сразу: чёрный экран с колечком сжимается в PNG до десятков КБ,
# кадр видео — в сотни. Дальше четыре паузы с панелью управления в разных местах серии — выбрать лучшую
for _ in $(seq 30); do
  adb exec-out screencap -p > "$OUT/07-player-start.png"
  [ "$(stat -c %s "$OUT/07-player-start.png")" -gt 400000 ] && break
  sleep 1.5
done
for i in 1 2 3 4; do
  sleep 5
  key DPAD_CENTER 1 1.2   # пауза и панель управления
  adb exec-out screencap -p > "$OUT/09-player-controls-$i.png"
  key DPAD_CENTER 1 1     # дальше
  sleep 6                 # панель спряталась — → перематывает
  key DPAD_RIGHT 8 0.3
done

adb pull /sdcard/tour1.mp4 "$OUT/" || true
adb pull /sdcard/tour2.mp4 "$OUT/" || true
adb logcat -d -t 2000 > "$OUT/logcat.txt" || true
ls -la "$OUT"
