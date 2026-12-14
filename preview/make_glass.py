"""v2.0 悬浮玻璃条预览：底栏不再满铺到屏幕两侧，而是一条内缩圆角的玻璃条。

- plain : 现状（纯色 20% 满铺）
- glass : 强模糊 + 乳白薄纱 + 圆角 + 上沿高光 + 内阴影（液态玻璃观感）
- soft  : 中模糊 + 更低白纱（更透，保留壁纸轮廓）

用法：python make_glass.py <壁纸路径> <前缀>
"""
import os, sys
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance

W, H = 1920, 968
BAR_H = 110
BAR_Y = H - BAR_H
INSET = 14          # 左右内缩
RADIUS = 26         # 圆角
ICON_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\source\res\drawable-nodpi'
OUT_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\preview'
ICONS = ['dock_ic_car', 'dock_ic_temp', 'dock_ic_seat', 'dock_ic_360',
         'dock_ic_bolt', 'dock_ic_phone', 'dock_ic_grid']
DARK = (0x1A, 0x1E, 0x24)
ICON_LIGHT = (0xF4, 0xF6, 0xFA)

wall_path, prefix = sys.argv[1], sys.argv[2]
os.makedirs(OUT_DIR, exist_ok=True)

wall = Image.open(wall_path).convert('RGB')
scale = max(W / wall.width, H / wall.height)
wall = wall.resize((int(wall.width * scale) + 1, int(wall.height * scale) + 1), Image.LANCZOS)
left = (wall.width - W) // 2
base = wall.crop((left, wall.height - H, left + W, wall.height))
strip = base.crop((0, BAR_Y, W, H))


def blur_strip(ds, radius):
    small = strip.resize((W // ds, BAR_H // ds), Image.LANCZOS)
    small = small.filter(ImageFilter.GaussianBlur(radius=radius))
    return small.resize((W, BAR_H), Image.BILINEAR)


def icons_layer(color=ICON_LIGHT):
    layer = Image.new('RGBA', (W, BAR_H), (0, 0, 0, 0))
    pad = int(W * 0.06)
    slot = (W - pad * 2) / len(ICONS)
    icon_h = int(BAR_H * 0.58)
    for i, name in enumerate(ICONS):
        p = os.path.join(ICON_DIR, name + '.png')
        if not os.path.exists(p):
            continue
        ic = Image.open(p).convert('RGBA')
        iw = int(icon_h * ic.width / ic.height)
        ic = ic.resize((iw, icon_h), Image.LANCZOS)
        solid = Image.new('RGBA', ic.size, color + (255,))
        solid.putalpha(ic.getchannel('A'))
        cx = pad + slot * (i + 0.5)
        layer.paste(solid, (int(cx - iw / 2), int(BAR_H / 2 - icon_h / 2)), solid)
    return layer


def rounded_mask():
    m = Image.new('L', (W, BAR_H), 0)
    d = ImageDraw.Draw(m)
    d.rounded_rectangle([INSET, 2, W - INSET, BAR_H - 1], radius=RADIUS, fill=255)
    return m


def glass_bar(fr, tint_a, white_a, sat, bright):
    fr = ImageEnhance.Color(fr).enhance(sat)
    fr = ImageEnhance.Brightness(fr).enhance(bright)
    bar = fr.convert('RGBA')
    bar = Image.alpha_composite(bar, Image.new('RGBA', (W, BAR_H), DARK + (tint_a,)))
    bar = Image.alpha_composite(bar, Image.new('RGBA', (W, BAR_H), (0xFF, 0xFF, 0xFF, white_a)))
    # 上沿高光 + 内阴影
    d = ImageDraw.Draw(bar)
    for i in range(28):
        a = int(34 * (1 - i / 28) ** 2)
        d.line([(INSET + RADIUS, 2 + i), (W - INSET - RADIUS, 2 + i)], fill=(255, 255, 255, a))
    d.rounded_rectangle([INSET, 2, W - INSET - 1, BAR_H - 2], radius=RADIUS,
                        outline=(255, 255, 255, 110), width=1)
    for i in range(20):
        a = int(50 * ((i + 1) / 20) ** 2)
        d.line([(INSET + RADIUS, BAR_H - 2 - i), (W - INSET - RADIUS, BAR_H - 2 - i)],
               fill=(0, 0, 0, a))
    return bar


def compose(style):
    out = base.convert('RGBA')
    if style == 'plain':
        bar = Image.alpha_composite(Image.new('RGBA', (W, BAR_H), DARK + (0x33,)), icons_layer())
        out.paste(bar, (0, BAR_Y), bar)
    else:
        if style == 'glass':
            fr = blur_strip(16, 6.0)
            bar = glass_bar(fr, 0x26, 0x30, 1.30, 1.16)
        else:
            fr = blur_strip(8, 3.0)
            bar = glass_bar(fr, 0x33, 0x12, 1.12, 1.04)
        bar = Image.alpha_composite(bar, icons_layer())
        bar.putalpha(rounded_mask())
        out.paste(bar, (0, BAR_Y), bar)
    return out.convert('RGB')


for s in ('plain', 'glass', 'soft'):
    compose(s).save(os.path.join(OUT_DIR, f'{prefix}_{s}.png'), quality=92)
print('done', prefix)
