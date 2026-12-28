#!/bin/bash
# Сценарий проверки перед релизом на уже запущенном эмуляторе (release-check.yml). Раз в минуту — кто занимает
# процессор и память: если сценарий встанет, по журналу видно, что его держит, — приложение или сами замеры.
watch() {
  while sleep 60; do
    echo "::group::Эмулятор, $(date -u +%T)"
    timeout 20 adb shell 'grep -E "MemAvailable|SwapFree" /proc/meminfo; dumpsys activity activities | grep -m1 -i resumed; top -b -n 1 -m 8 | tail -9' 2>&1
    # отвечает ли приложение системе: на Android 9 с летящим снегом запрос о кадрах не дожидался ответа
    pid=$(timeout 10 adb shell pidof com.anilibertytv.box | tr -d '\r')
    if [ -n "$pid" ]; then
      from=$(date +%s%N)
      timeout 20 adb shell 'dumpsys -t 6 gfxinfo com.anilibertytv.box' > gfx.txt 2>&1
      took=$(( ($(date +%s%N) - from) / 1000000 ))
      echo "ответ о кадрах за $took мс: $(grep -E 'Total frames|Janky|50th|99th|TIMEOUT|EXPIRED' gfx.txt | tr -s ' \r\n' ' ' | cut -c1-200)"
      if [ $took -gt 5000 ] && [ -z "$traced" ]; then
        traced=1; timeout 30 adb shell "su 0 debuggerd -b $pid" | grep -aE -A16 '^"(RenderThread|.*anilibertytv|Binder)' | head -90 | cut -c1-170
      fi
    fi
    timeout 10 adb logcat -d -v time -s ReleaseCheck Benchmark 2>/dev/null | tail -5
    echo "::endgroup::"
  done
}
watch &
WATCH=$!
trap 'kill $WATCH 2>/dev/null' EXIT
./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest -Paniliberty.x86=true \
  -Pandroid.testInstrumentationRunnerArguments.class=com.anilibertytv.box.baselineprofile.ReleaseCheck \
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY,DEBUGGABLE
code=$?
# эмулятор с 1 ГБ: кадры посчитала система (ReleaseCheck.unmeasured)
timeout 30 adb logcat -d -v raw -s ReleaseCheck | grep '^| '
exit $code
