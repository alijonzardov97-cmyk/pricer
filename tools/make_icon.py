"""Генерирует иконки приложения: ценник со знаком $ на тёмном фоне."""
from PIL import Image, ImageDraw, ImageFont
import os
D = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf"
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
for name, px in SIZES.items():
    S = 8
    big = px * S
    im = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    k = big / 72
    d.rounded_rectangle([0, 0, big - 1, big - 1], 16 * k, fill="#14181D", outline="#262C33", width=max(1, int(k)))
    pts = [(20, 22), (42, 22), (54, 36), (40, 50), (20, 50), (20, 22)]
    d.line([(x * k, y * k) for x, y in pts], fill="#C6FF3D", width=int(3 * k), joint="curve")
    d.ellipse([24.5 * k, 26.5 * k, 29.5 * k, 31.5 * k], fill="#C6FF3D")
    f = ImageFont.truetype(D, int(19 * k))
    d.text((38 * k, 36 * k), "$", font=f, fill="#22E6D0", anchor="mm")
    im = im.resize((px, px), Image.LANCZOS)
    out = f"app/src/main/res/mipmap-{name}"
    os.makedirs(out, exist_ok=True)
    im.save(f"{out}/ic_launcher.png")
print("ok")
