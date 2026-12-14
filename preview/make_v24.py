# 生成 v2.4 材质预览：用真实尺寸底图，按 Java 里同一套算法分别渲染「旧 v2.3」和「新 v2.4」的底栏
from PIL import Image, ImageFilter, ImageDraw, ImageFont
import os

WALL = r"C:\Users\ZIWU\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38459272820608514\agents\m_0cwGypclLgS\planb_wall.png"
JPG = r"C:\Users\ZIWU\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38459272820608514\agents\m_0cwGypclLgS\planb_wall2.png"
OUT = r"F:\Desktop\测试文件夹\DOCK-TEST\preview"
W, H, BAR = 1920, 968, 112
FONT = r"C:\Windows\Fonts\msyh.ttc"


def box_pass(im, r):
    return im.filter(ImageFilter.BoxBlur(r))


def blur_v24(strip):
    d = strip.resize((W // 8, BAR // 8), Image.LANCZOS)
    for _ in range(3):
        d = d.filter(ImageFilter.BoxBlur(3))
    d = d.resize((W, BAR), Image.BILINEAR)
    return Image.eval(d, lambda v: v) if d.mode != "RGB" else d


def saturate(im, k=1.12):
    from PIL import ImageEnhance
    return ImageEnhance.Color(im).enhance(k)


def blur_v23(strip):
    d = strip.resize((W // 4, BAR // 4), Image.LANCZOS)
    for _ in range(3):
        d = d.filter(ImageFilter.BoxBlur(4))
    return d.resize((W, BAR), Image.BILINEAR)


def tint_old(base):
    im = base.convert("RGBA")
    lay = Image.new("RGBA", im.size, (0x20, 0x24, 0x29, 51))
    im = Image.alpha_composite(im, lay)
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, W, 1.5], fill=(255, 255, 255, 62))
    return im


def tint_new(base):
    im = saturate(base, 1.12).convert("RGBA")
    im = Image.alpha_composite(im, Image.new("RGBA", im.size, (0x20, 0x24, 0x29, 51)))
    im = Image.alpha_composite(im, Image.new("RGBA", im.size, (255, 255, 255, 10)))

    # 顶部内高光
    top = Image.new("RGBA", (W, 10), (0, 0, 0, 0))
    td = ImageDraw.Draw(top)
    for y in range(10):
        a = int(48 * (1 - y / 9.0))
        td.line([(0, y), (W, y)], fill=(255, 255, 255, a))
    im.alpha_composite(top, (0, 0))
    ImageDraw.Draw(im).rectangle([0, 0, W, 1.5], fill=(255, 255, 255, 90))

    # 底部内阴影
    bot = Image.new("RGBA", (W, 13), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bot)
    for y in range(13):
        a = int(28 * (y / 12.0))
        bd.line([(0, y), (W, y)], fill=(0, 0, 0, a))
    im.alpha_composite(bot, (0, BAR - 13))

    # 1px 描边
    ImageDraw.Draw(im).rectangle([0, 0, W - 1, BAR - 1], outline=(0, 0, 0, 34), width=1)
    return im


def label(im, text, xy=(40, 26), size=30):
    f = ImageFont.truetype(FONT, size)
    d = ImageDraw.Draw(im)
    d.text(xy, text, font=f, fill=(255, 255, 255, 235))
    return im


wall = Image.open(WALL).convert("RGB").resize((W, H), Image.LANCZOS)
strip = wall.crop((0, H - BAR, W, H))

old_bar = tint_old(blur_v23(strip))
new_bar = tint_new(blur_v24(strip))

# 单张：新观感全屏
full = wall.copy()
full.paste(new_bar.convert("RGB"), (0, H - BAR))
label(full, "v2.4 自抓底图 + 玻璃材质", (48, H - BAR - 92), 30)

# 对比：上 = 旧，下 = 新，各自贴在自己的整屏上
canvas = Image.new("RGB", (W, H * 2 + 24), (10, 12, 14))
a = wall.copy(); a.paste(old_bar.convert("RGB"), (0, H - BAR))
label(a, "v2.3：模糊偏弱 / 只有一条白线", (48, H - BAR - 92), 30)
b = wall.copy(); b.paste(new_bar.convert("RGB"), (0, H - BAR))
label(b, "v2.4：更大半径 + 顶部高光 + 底部内阴影 + 兜底噪点", (48, H - BAR - 92), 30)
canvas.paste(a, (0, 0))
canvas.paste(b, (0, H + 24))

p1 = os.path.join(OUT, "v24_新材质.png")
p2 = os.path.join(OUT, "v24_新旧对比.png")
full.save(p1, optimize=True)
canvas.save(p2, optimize=True)
print(p1, os.path.getsize(p1) // 1024, "KB")
print(p2, os.path.getsize(p2) // 1024, "KB")