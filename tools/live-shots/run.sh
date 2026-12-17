#!/bin/sh
# Снимки на настоящих данных перед релизом (PLAN §10, этап 7): свежие данные API и LiveShotsTest.
# Результат — app/build/outputs/roborazzi/live/*.png; их просматривают глазами.
set -e
cd "$(dirname "$0")/../.."
DATA="${1:-$PWD/app/build/live-shots}"
rm -rf "$DATA" app/build/outputs/roborazzi/live
python3 -I tools/live-shots/fetch.py "$DATA"
ANILIBERTY_SHOTS="$DATA" ./gradlew -q -Pksp.incremental=false -Proborazzi.test.record=true \
    :app:testDebugUnitTest --tests '*LiveShotsTest*' --rerun
ls app/build/outputs/roborazzi/live/
