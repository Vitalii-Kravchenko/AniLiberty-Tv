#!/usr/bin/env python3
"""Картинки для README из прохода по эмулятору (ветка media, workflow «Скриншоты для README»).

Аргументы: папка со снимками tour.sh (media/), папка docs/media, лучший из трёх снимков плеера (1–3).
Делает JPG 1280×720 и анимацию tour.webp — экраны сменяются плавно. Заставку (splash.webp) не трогает:
её снимает SplashMediaTest.
"""
import os
import sys

from PIL import Image

src, out, player = sys.argv[1:4]
PLAYER = f"09-player-controls-{player}"
SHOTS = {
    "home.jpg": "03-home-rows.png",
    "release.jpg": "05-release.png",
    "player.jpg": PLAYER + ".png",
    "search.jpg": "16-search.png",
    "catalog.jpg": "13-catalog.png",
    "genres.jpg": "17-genres.png",
    "settings.jpg": "19-settings-interface.png",
    "first-run.jpg": "01-overscan.png",
}
TOUR = ["03-home-rows", "05-release", PLAYER, "13-catalog", "14-schedule", "16-search", "17-genres", "19-settings-interface"]
FADE = 7        # кадров на переход
HOLD_MS, FADE_MS = 2200, 60

load = lambda n: Image.open(os.path.join(src, n)).convert("RGB")
for name, shot in SHOTS.items():
    load(shot).resize((1280, 720), Image.LANCZOS).save(os.path.join(out, name), quality=88, optimize=True, progressive=True)

screens = [load(n + ".png").resize((960, 540), Image.LANCZOS) for n in TOUR]
frames, times = [], []
for i, a in enumerate(screens):
    b = screens[(i + 1) % len(screens)]
    frames.append(a); times.append(HOLD_MS)
    for k in range(1, FADE + 1):
        frames.append(Image.blend(a, b, k / (FADE + 1))); times.append(FADE_MS)
# каждый экран — опорный кадр: иначе на нём остаётся след прошлого
frames[0].save(
    os.path.join(out, "tour.webp"), save_all=True, append_images=frames[1:], duration=times, loop=0,
    quality=62, method=4, kmin=FADE, kmax=FADE + 1,
)
for f in sorted(os.listdir(out)):
    print(f, os.path.getsize(os.path.join(out, f)) // 1024, "КБ")
