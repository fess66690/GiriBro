"""Иконка RuStore 512×512 в том же виде, что и ярлык приложения.

Ярлык — адаптивная иконка: фон #141719 и гиря из `ic_launcher_foreground`
в безопасной зоне 58% холста. Лаунчер показывает центральные 72 dp из 108,
поэтому в карточке RuStore гиря увеличена так же, как на ярлыке. Результат —
непрозрачный квадрат 512×512; скругление углов магазин делает сам.
"""

from collections import deque
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
SRC = Path(r"C:\Users\hp\Downloads\pngtree-kettlebell-icon-in-trendy-style-isolated.jpg")
STORE_ICON = ROOT / "docs" / "rustore" / "icon-512.png"

BG = (20, 23, 25)             # #141719 — фон адаптивной иконки
BG_LUMA_MIN = 220
SAFE_FRACTION = 0.58          # как в build_final_icons.py
# Лаунчер показывает не все 108 dp, а центральные 72 dp; остальное — запас
# для маски и эффектов. Поэтому для карточки магазина берём тот же масштаб,
# но без невидимых полей: 0.58 * 108 / 72 ≈ 0.87 ширины.
VIEWPORT_FRACTION = 72 / 108
SIZE = 512

LIME = (201, 242, 74)         # #C9F24A
LIME_DARK = (143, 184, 46)    # #8FB82E
LIME_LIGHT = (226, 250, 146)  # #E2FA92

STOPS = [
    (0, LIME),
    (90, LIME_DARK),
    (170, LIME),
    (235, LIME_LIGHT),
    (255, LIME_LIGHT),
]


def ramp(luma: int):
    for (l0, c0), (l1, c1) in zip(STOPS, STOPS[1:]):
        if luma <= l1:
            t = (luma - l0) / (l1 - l0) if l1 > l0 else 0.0
            t = max(0.0, min(1.0, t))
            return tuple(round(a + (b - a) * t) for a, b in zip(c0, c1))
    return STOPS[-1][1]


def background_mask(width: int, height: int, lumas) -> bytearray:
    total = width * height
    candidate = bytearray(lumas[i] >= BG_LUMA_MIN for i in range(total))
    outside = bytearray(total)
    queue = deque()

    def add(index: int):
        if candidate[index] and not outside[index]:
            outside[index] = 1
            queue.append(index)

    for x in range(width):
        add(x)
        add((height - 1) * width + x)
    for y in range(height):
        add(y * width)
        add(y * width + width - 1)

    while queue:
        index = queue.popleft()
        x = index % width
        y = index // width
        if x > 0:
            add(index - 1)
        if x < width - 1:
            add(index + 1)
        if y > 0:
            add(index - width)
        if y < height - 1:
            add(index + width)

    return outside


def lime_bbox_fraction(image: Image.Image) -> tuple[float, float]:
    px = image.convert("RGB").load()
    xs, ys = [], []
    for y in range(image.height):
        for x in range(image.width):
            r, g, b = px[x, y]
            if g > 150 and r > 120 and b < 120:
                xs.append(x)
                ys.append(y)
    return ((max(xs) - min(xs)) / image.width, (max(ys) - min(ys)) / image.height)


def main():
    im = Image.open(SRC).convert("RGB")
    width, height = im.size
    lumas = [round((r + g + b) / 3) for r, g, b in im.getdata()]
    outside = background_mask(width, height, lumas)

    # Тот же foreground, что уходит в адаптивную иконку.
    fg = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    fg_px = fg.load()
    for y in range(height):
        for x in range(width):
            index = y * width + x
            if outside[index]:
                continue
            luma = lumas[index]
            alpha = 255 if luma < 200 else max(0, round(255 * (BG_LUMA_MIN - luma) / 20))
            if alpha:
                fg_px[x, y] = ramp(luma) + (alpha,)

    left, top, right, bottom = fg.getbbox()
    pad = round(max(right - left, bottom - top) * 0.04)
    crop = fg.crop((left - pad, top - pad, right + pad, bottom + pad))

    target = round(SIZE * SAFE_FRACTION / VIEWPORT_FRACTION)
    scale = target / max(crop.size)
    resized = crop.resize(
        (max(1, round(crop.width * scale)), max(1, round(crop.height * scale))),
        Image.Resampling.LANCZOS,
    )

    store = Image.new("RGB", (SIZE, SIZE), BG)
    store.paste(resized, ((SIZE - resized.width) // 2, (SIZE - resized.height) // 2), resized)
    store.save(STORE_ICON, "PNG")

    # Контроль: сравниваем с тем, как выглядит ярлык (foreground поверх фона).
    layer = Image.open(ROOT / "app" / "src" / "main" / "res" / "drawable-xxxhdpi"
                       / "ic_launcher_foreground.png").convert("RGBA")
    launcher = Image.new("RGB", layer.size, BG)
    launcher.paste(layer, (0, 0), layer)
    # Так ярлык выглядит на лаунчере: центральные 72/108 без служебных полей.
    side = round(layer.width * VIEWPORT_FRACTION)
    offset = (layer.width - side) // 2
    launcher = launcher.crop((offset, offset, offset + side, offset + side))
    launcher = launcher.resize((SIZE, SIZE), Image.Resampling.LANCZOS)

    diff = 0
    sp, lp = store.load(), launcher.load()
    for y in range(SIZE):
        for x in range(SIZE):
            diff += sum(abs(a - b) for a, b in zip(sp[x, y], lp[x, y]))
    mean = diff / (SIZE * SIZE * 3)

    print("Готово:", STORE_ICON.relative_to(ROOT), store.size)
    print("Гиря занимает:", tuple(round(v, 3) for v in lime_bbox_fraction(store)))
    print("Среднее отличие от ярлыка (0-255):", round(mean, 2))


if __name__ == "__main__":
    main()
