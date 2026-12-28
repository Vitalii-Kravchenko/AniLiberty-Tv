"""Числа Macrobenchmark (benchmarkData.json) — таблицей в отчёт запуска workflow (этап 7).

Если сценарий упал — в отчёт и в аннотацию запуска идёт причина: какой экран не открылся.
"""
import glob
import json
import sys
import xml.etree.ElementTree as ET

name = sys.argv[1] if len(sys.argv) > 1 else "эмулятор"
root = sys.argv[2] if len(sys.argv) > 2 else "baselineprofile/build/outputs/connected_android_test_additional_output"
files = glob.glob(f"{root}/**/*benchmarkData.json", recursive=True)
print(f"### {name}\n")
results = glob.glob("baselineprofile/build/outputs/androidTest-results/connected/**/TEST-*.xml", recursive=True)
broken = not results
for xml in results:
    for case in ET.parse(xml).iter("testcase"):
        for bad in case.findall("failure") + case.findall("error"):
            broken = True
            reason = (bad.text or bad.get("message") or "").strip().split("\n")[0][:600]
            print(f"❌ **{case.get('name')}**: {reason}\n")
            # аннотация — в журнал шага (stderr), а не в отчёт
            print(f"::error title={name}: {case.get('name')}::{reason}", file=sys.stderr)
if not files:
    print("Замеров нет — " + ("сценарий не дошёл до конца, см. журнал шага." if broken else "на 1 ГБ сценарий идёт без записи, кадры — в журнале шага (gfxinfo).") + "\n")
    sys.exit(0)


def ms(v):
    return "—" if v is None else f"{v:.0f} мс" if v >= 100 else f"{v:.1f} мс"


print("| Сценарий | Холодный старт (медиана) | Кадр CPU P50 / P90 / P99 | Опоздание кадра P95 |")
print("|---|---|---|---|")
for f in files:
    for b in json.load(open(f)).get("benchmarks", []):
        start = b.get("metrics", {}).get("timeToInitialDisplayMs", {}).get("median")
        sampled = b.get("sampledMetrics", {})
        cpu = sampled.get("frameDurationCpuMs", {})
        over = sampled.get("frameOverrunMs", {})
        frames = " / ".join(ms(cpu.get(p)) for p in ("P50", "P90", "P99")) if cpu else "—"
        print(f"| {b.get('className', '').split('.')[-1]}.{b.get('name', '')} | {ms(start)} | {frames} | {ms(over.get('P95'))} |")
print()
