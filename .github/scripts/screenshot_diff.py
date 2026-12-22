#!/usr/bin/env python3
"""Какие экраны изменились по сравнению с прошлой сборкой main (PLAN §10.1).

Аргументы: папка прежних скриншотов, папка новых, папка для картинок «было — стало — разница».
Таблица — в stdout (отчёт запуска). Сборку не роняет: изменения бывают намеренными, решает человек.
"""
import os
import sys

from PIL import Image, ImageChops

TOLERANCE = 12       # разница каналов: сглаживание текста и тени на разных машинах
MIN_SHARE = 0.0002   # доля изменившихся точек: меньше — шум, а не правка экрана
MAX_PICTURES = 60

old_dir, new_dir, out_dir = sys.argv[1:4]
names = lambda d: {f for f in os.listdir(d) if f.endswith(".png")} if os.path.isdir(d) else set()
old, new = names(old_dir), names(new_dir)
if not old:
    print("### Скриншоты\n\nПрежних скриншотов нет — сравнивать не с чем.")
    sys.exit(0)

changed = []
for name in sorted(old & new):
    a = Image.open(os.path.join(old_dir, name)).convert("RGB")
    b = Image.open(os.path.join(new_dir, name)).convert("RGB")
    if a.size != b.size:
        changed.append((1.0, name, a, b, None))
        continue
    diff = ImageChops.difference(a, b)
    if not diff.getbbox():
        continue
    r, g, bl = diff.split()
    mask = ImageChops.lighter(ImageChops.lighter(r, g), bl).point(lambda v: 255 if v > TOLERANCE else 0)
    share = mask.histogram()[255] / (a.width * a.height)
    if share >= MIN_SHARE:
        changed.append((share, name, a, b, mask))

changed.sort(key=lambda c: -c[0])
os.makedirs(out_dir, exist_ok=True)
for share, name, a, b, mask in changed[:MAX_PICTURES]:
    # слева — было, посередине — стало, справа — изменённые места красным
    marked = b.copy()
    if mask is not None:
        marked.paste((255, 0, 0), mask=mask)
    sheet = Image.new("RGB", (a.width + b.width * 2 + 40, max(a.height, b.height)), (90, 90, 90))
    x = 0
    for img in (a, b, marked):
        sheet.paste(img, (x, 0))
        x += img.width + 20
    sheet.save(os.path.join(out_dir, name))

added, removed = sorted(new - old), sorted(old - new)
print("### Скриншоты\n")
print(f"Проверено {len(new)}: изменилось {len(changed)}, новых {len(added)}, пропало {len(removed)}.\n")
if changed:
    print("Картинки «было — стало — разница» — в артефакте `screenshots-diff`.\n")
    print("| Экран | Изменилось точек |\n|---|---|")
    for share, name, *_ in changed[:MAX_PICTURES]:
        print(f"| {name} | {share * 100:.2f}% |")
    if len(changed) > MAX_PICTURES:
        print(f"| … и ещё {len(changed) - MAX_PICTURES} | |")
for title, items in (("Новые", added), ("Пропали", removed)):
    if items:
        print(f"\n**{title}:** " + ", ".join(items[:40]) + (" …" if len(items) > 40 else ""))
