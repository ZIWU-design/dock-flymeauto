# 三种玻璃材质对照：同一张壁纸、同一段底图，只换"染色层"
from PIL import Image, ImageFilter, ImageDraw, ImageFont, ImageEnhance
import os

BASE = r"C:\Users\ZIWU\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38459272820608514\agents\m_0cwGypclLgS\planb_wall.png"
OUT = r"F:\Desktop\测试文件夹\DOCK-TEST\preview\v24_三种材质.png"
W, BAR = 1920, 112
FONT = r"C:\Windows\Fonts\msyh.ttc"

wall = Image.open(BASE).convert("RGB").resize((W, 968), Image.LANCZOS)
strip = wall.crop((0, 968 - BAR, W, 968))

small = strip.resize((W // 8, BAR // 8), Image.LANCZOS)
for _ in range(3):
    small = small.filter(ImageFilter.BoxBlur(3))
backdrop = ImageEnhance.Color(small.resize((W, BAR), Image.BILINEAR)).enhance(1.12)


def build(tint_rgba, white_a=0, top_a=90, bottom_a=28, label=""):
    im = backdrop.convert("RGBA")
    im = Image.alpha_composite(im, Image.new("RGBA", im.size, tint_rgba))
    if white_a:
        im = Image.alpha_composite(im, Image.new("RGBA", im.size, (255, 255, 255, white_a)))
    top = Image.new("RGBA", (W, 10), (0, 0, 0, 0))
    td = ImageDraw.Draw(top)
    for y in range(10):
        td.line([(0, y), (W, y)], fill=(255, 255, 255, int(48 * (1 - y / 9.0))))
    im.alpha_composite(top, (0, 0))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, W, 1.5], fill=(255, 255, 255, top_a))
    bot = Image.new("RGBA", (W, 13), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bot)
    for y in range(13):
        bd.line([(0, y), (W, y)], fill=(0, 0, 0, int(bottom_a * y / 12.0)))
    im.alpha_composite(bot, (0, BAR - 13))
    d.rectangle([0, 0, W - 1, BAR - 1], outline=(0, 0, 0, 34), width=1)
    if label:
        f = ImageFont.truetype(FONT, 26)
        d = ImageDraw.Draw(im)
        d.text((44, BAR // 2 - 16), label, font=f, fill=(255, 255, 255, 240))
    return im.convert("RGB")


a = build((0x20, 0x24, 0x29, 51), 10, 90, 28, "A  暗玻璃 · 现行（#202429 @20%）")
b = build((0xFF, 0xFF, 0xFF, 26), 26, 110, 20, "B  亮玻璃 · 白 10% 打底（官网那种奶白）")
c = build((0x20, 0x24, 0x29, 0), 0, 80, 24, "C  纯毛玻璃 · 不染色，只留高光和内阴影")

gap = 16
ctx = 180  # 顶部留一段壁纸做参照
canvas = Image.new("RGB", (W, ctx + (BAR + gap) * 3 + gap), (8, 10, 12))
canvas.paste(wall.crop((0, 968 - ctx, W, 968)), (0, 0))
y = ctx + gap
for im in (a, b, c):
    canvas.paste(im, (0, y))
    y += BAR + gap
canvas.save(OUT, optimize=True)
print(OUT, os.path.getsize(OUT) // 1024, "KB")