"""v2.1 修正效果预览：直接从实车照片里把屏幕“摆平”，再用真实壁纸渲染底栏毛玻璃。

- 输入：实车照片（vc20 失败态，底栏是紫渐变）
- 步骤：亮区检测出屏幕四角 → QUAD 透视校正到 1920x968 → 取底栏那条壁纸 → 模糊 → 叠 #202429 @档位 → 顶部 1px 亮边 → 叠图标
- 输出：<前缀>_对比.png（上=失败现状，下=v2.1 预期）、<前缀>_bar.png（底栏放大）
用法：python make_v21.py <照片> <输出前缀> [alpha_hex]
"""
import os, sys
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance, ImageOps

W, H = 1920, 968
BAR_H = 110
BAR_Y = H - BAR_H
TINT = (0x20, 0x24, 0x29)
ALPHA = int(sys.argv[3], 16) if len(sys.argv) > 3 else 0x33
ICON_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\source\res\drawable-nodpi'
OUT_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\preview'
ICONS = ['dock_ic_car', 'dock_ic_temp', 'dock_ic_seat', 'dock_ic_360',
         'dock_ic_bolt', 'dock_ic_phone', 'dock_ic_grid']


def screen_quad(im):
    g = ImageOps.grayscale(im)
    w, h = g.size
    px = g.load()
    thr = 55
    rows = []
    for y in range(int(h * 0.05), int(h * 0.98), 4):
        xs = [x for x in range(0, w, 3) if px[x, y] > thr]
        if len(xs) > w * 0.25:
            rows.append((y, min(xs), max(xs)))
    y0, xl0, xr0 = rows[0]
    y1, xl1, xr1 = rows[-1]
    # 再往里收几个像素，避开屏框反光
    pad = 3
    return [xl0 + pad, y0 + pad, xl1 + pad, y1 - pad, xr1 - pad, y1 - pad, xr0 - pad, y0 + pad]


def icons_layer(color):
    layer = Image.new('RGBA', (W, BAR_H), (0, 0, 0, 0))
    pad = int(W * 0.06)
    slot = (W - pad * 2) / len(ICONS)
    icon_h = int(BAR_H * 0.58)
    cy = BAR_H / 2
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
        layer.paste(solid, (int(cx - iw / 2), int(cy - icon_h / 2)), solid)
    return layer


def top_light(layer):
    d = ImageDraw.Draw(layer)
    for i in range(24):
        a = int(26 * (1 - i / 24) ** 2)
        d.line([(0, i), (W, i)], fill=(255, 255, 255, a))
    d.line([(0, 0), (W, 0)], fill=(255, 255, 255, 120))


src = Image.open(sys.argv[1]).convert('RGB')
quad = screen_quad(src)
flat = src.transform((W, H), Image.QUAD, quad, Image.BICUBIC)

# 现状：直接用量到的实拍底栏（就是那条紫色）
bar_now = flat.crop((0, BAR_Y, W, H)).resize((W, BAR_H), Image.LANCZOS)

# v2.1：底栏下方那条壁纸 → 缩小 → 模糊 → 放大
strip = flat.crop((0, BAR_Y, W, H))
small = strip.resize((W // 8, max(1, BAR_H // 8)), Image.LANCZOS).filter(ImageFilter.GaussianBlur(4.0))
frost = small.resize((W, BAR_H), Image.BILINEAR)
frost = ImageEnhance.Color(frost).enhance(1.18)
frost = ImageEnhance.Brightness(frost).enhance(1.06)

layer = Image.alpha_composite(frost.convert('RGBA'), Image.new('RGBA', (W, BAR_H), TINT + (ALPHA,)))
layer = Image.alpha_composite(layer, icons_layer((0xF4, 0xF6, 0xFA)))
top_light(layer)

now = flat.copy().convert('RGBA')
now.paste(bar_now.convert('RGBA'), (0, BAR_Y))
new = flat.copy().convert('RGBA')
new.paste(layer, (0, BAR_Y), layer)

# 对比图：上下两屏 + 中间标签
gap, label_h = 26, 46
canvas = Image.new('RGB', (W, H * 2 + gap + label_h * 2), (8, 10, 14))
canvas.paste(now.convert('RGB'), (0, label_h))
canvas.paste(new.convert('RGB'), (0, label_h + H + gap + label_h))
d = ImageDraw.Draw(canvas)
try:
    from PIL import ImageFont
    font = None
    for fp in [r'C:\Windows\Fonts\msyhbd.ttc', r'C:\Windows\Fonts\msyh.ttc']:
        if os.path.exists(fp):
            font = ImageFont.truetype(fp, 30)
            break
except Exception:
    font = None
d.text((24, 8), '现状 v2.0：底栏读到系统默认壁纸（紫），顶栏也被改色', fill=(255, 120, 120), font=font)
d.text((24, label_h + H + gap + 6), 'v2.1 预期：只动底栏，糊的是真实桌面壁纸（20% 档）', fill=(120, 220, 180), font=font)
canvas.save(os.path.join(OUT_DIR, sys.argv[2] + '_对比.png'), quality=95)

# 底栏放大：上=现状，下=v2.1
zoom = Image.new('RGB', (W, BAR_H * 2 + 12), (8, 10, 14))
zoom.paste(bar_now.convert('RGB'), (0, 0))
zoom.paste(layer.convert('RGB'), (0, BAR_H + 12))
zoom.save(os.path.join(OUT_DIR, sys.argv[2] + '_bar.png'))
print('quad', quad, '->', sys.argv[2])
