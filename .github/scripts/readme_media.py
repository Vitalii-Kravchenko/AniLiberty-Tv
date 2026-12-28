#!/usr/bin/env python3
"""Картинки и анимации для README из прохода по эмулятору (ветка media, workflow «Скриншоты для README»).

    readme_media.py <папка со снимками ReadmeShots> <кадры заставки> <docs/media> [имя файла …]

Без имён собирает всё. Кадры заставки снимает SplashMediaTest (app/build/outputs/media). Углы скруглены
прозрачностью: на странице картинки одинаково смотрятся в светлой и тёмной теме. Анимации — WebP: в GIF
всего 256 цветов, на кадрах аниме это полосы.
"""
import glob
import os
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor

import numpy as np
from PIL import Image, ImageDraw

src, splash, out = sys.argv[1:4]
only = set(sys.argv[4:])

# файл в docs/media → снимок
SHOTS = {
    "home": "continue-2", "release": "release", "episode-menu": "download-menu", "downloads": "downloads-top",
    "offline": "offline", "player": "player-0", "player-skip": "player-skip-1", "player-next": "player-next-1",
    "player-episodes": "player-episodes", "schedule": "schedule", "my": "my", "franchises": "franchises",
    "settings": "settings-player", "storage": "settings-storage",
    "season-winter": "season-winter-home", "season-spring": "season-spring-home", "season-summer": "season-summer-home",
    "season-autumn": "season-autumn-home", "season-settings": "season-sheet",
}
# анимация → запись, начало и конец в секундах (None — до конца)
FILMS = {
    "tour": ("film-home", 1.15, None), "download": ("film-download", 0, None), "seek": ("film-player", 1.3, None),
    "search": ("film-search", 0, None), "catalog": ("film-catalog", 0, None),
    "season-newyear": ("film-season-newyear", 0.8, 5.8),
}
SIZE = (1600, 900)
FRAME_MS = 33
STILL_MS = 1100      # дольше неподвижный экран не держим
LAST_MS = 1800


def corners(size):
    """Скруглённый прямоугольник: рисуется вчетверо крупнее, край выходит гладким."""
    w, h = size
    m = Image.new("L", (w * 4, h * 4), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w * 4 - 1, h * 4 - 1), radius=w * 4 // 60, fill=255)
    return m.resize(size, Image.LANCZOS)


def rounded(im, mask):
    im = im.convert("RGB"); im.putalpha(mask)
    return im


def frames(path, start, end):
    cut = (["-ss", str(start)] if start else []) + (["-to", str(end)] if end else [])
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", *cut, "-i", path, "-vf", f"scale={SIZE[0]}:{SIZE[1]}:flags=lanczos", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"],
        capture_output=True, check=True,
    ).stdout
    return np.frombuffer(raw, np.uint8).reshape(-1, SIZE[1], SIZE[0], 3)


def moving(a, b, noise=10):
    """Экран изменился: шум сжатия записи — не движение."""
    return int((np.abs(a[::2, ::2, 1].astype(np.int16) - b[::2, ::2, 1]) > noise).sum()) > 60


def squeeze(all_frames, noise=10):
    """Одинаковые кадры — один, на время их показа; из них берём последний: он чище."""
    keep, times = [all_frames[0]], [FRAME_MS]
    for f in all_frames[1:]:
        if moving(keep[-1], f, noise):
            keep.append(f); times.append(FRAME_MS)
        else:
            keep[-1] = f; times[-1] += FRAME_MS
    times = [min(t, STILL_MS) for t in times]
    times[-1] = LAST_MS
    return keep, times


def save(name, images, times, quality=88, whole=False):
    """[whole] — каждый кадр целиком: у разностных на плавном свечении остаётся след прошлых."""
    path = os.path.join(out, name + ".webp")
    # больше 10 МБ GitHub отдаёт не картинкой, и на странице её не видно: тогда качество чуть ниже
    for q in range(quality, 71, -4):
        images[0].save(path, save_all=True, append_images=images[1:], duration=times, loop=0, quality=q, alpha_quality=100, method=4, kmin=0 if whole else 9, kmax=1 if whole else 30)
        if os.path.getsize(path) < 9_700_000:
            break
    assert os.path.getsize(path) < 9_700_000, f"{name}.webp тяжелее 9,7 МБ"
    print(f"{name}.webp: качество {q}, кадров {len(images)}, {sum(times) / 1000:.1f} с, {os.path.getsize(path) // 1024} КБ", flush=True)


def shot(name):
    im = Image.open(os.path.join(src, SHOTS[name] + ".jpg")).resize(SIZE, Image.LANCZOS)
    path = os.path.join(out, name + ".webp")
    rounded(im, corners(SIZE)).save(path, quality=90, method=6, alpha_quality=100)
    print(f"{name}.webp: {os.path.getsize(path) // 1024} КБ", flush=True)


def film(name):
    record, start, end = FILMS[name]
    keep, times = squeeze(frames(os.path.join(src, record + ".mp4"), start, end))
    mask = corners(SIZE)
    save(name, [rounded(Image.fromarray(f), mask) for f in keep], times, 84 if name == "tour" else 88)


def logo(name):
    """Заставка, потом — уже настоящая главная: в тесте заставки за ней пусто."""
    load = lambda p: Image.open(p).convert("RGB").resize(SIZE, Image.LANCZOS)
    pics = [load(p) for p in sorted(glob.glob(os.path.join(splash, "splash-*.png")))]
    home = load(os.path.join(src, "hero-4.jpg"))
    gone = next(i for i in range(len(pics) - 1, 0, -1) if moving(np.asarray(pics[i]), np.asarray(pics[i - 1])))
    begin = max(0, gone - 14)
    pics = pics[:begin] + [Image.blend(pics[i], home, (i - begin + 1) / (gone - begin + 1)) for i in range(begin, gone + 1)]
    keep, times = squeeze([np.asarray(p) for p in pics], noise=1)
    times[-1] = 3500
    mask = corners(SIZE)
    save(name, [rounded(Image.fromarray(f), mask) for f in keep], times, 92, whole=True)


if __name__ == "__main__":
    os.makedirs(out, exist_ok=True)
    jobs = [(film, n) for n in FILMS] + [(logo, "splash")] + [(shot, n) for n in SHOTS]
    # запись целиком в памяти — до 2 ГБ на анимацию: больше двух сразу не берём
    with ProcessPoolExecutor(2) as pool:
        for done in [pool.submit(do, n) for do, n in jobs if not only or n in only]:
            done.result()
