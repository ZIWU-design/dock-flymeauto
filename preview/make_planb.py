"""Plan B 效果预览：1920x968 车机桌面 + 底栏（现状纯色 vs 壁纸模糊毛玻璃）。

- 底栏几何：整宽、高 110px、贴底（模拟系统底栏窗口）
- Plan B：取底栏覆盖的那条壁纸 → 1/8 缩放 → 高斯模糊 → 放大回来 → 叠 #202429 @20% → 顶部 1px 高光
- 现状：同几何，直接铺 #202429 @20%（对应 v1.14 轻透档）

用法：python make_planb.py <壁纸路径> <输出前缀> <light|dark>
"""
import os, sys
from PIL import Image, ImageDraw, ImageFilter

W, H = 1920, 968
BAR_H = 110
BAR_Y = H - BAR_H
TINT = (0x20, 0x24, 0x29)
ALPHA = 0x33          # 20% 档
ICON_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\source\res\drawable-nodpi'
OUT_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\preview'
ICONS = ['dock_ic_car', 'dock_ic_temp', 'dock_ic_seat', 'dock_ic_360',
         'dock_ic_bolt', 'dock_ic_phone', 'dock_ic_grid']

wall_path = sys.argv[1]
prefix = sys.argv[2]
icon_mode = sys.argv[3] if len(sys.argv) > 3 else 'light'
ICON_COLOR = (0xF4, 0xF6, 0xFA) if icon_mode == 'light' else (0x1B, 0x20, 0x28)

os.makedirs(OUT_DIR, exist_ok=True)

wall = Image.open(wall_path).convert('RGB')
sw, sh = wall.size
scale = max(W / sw, H / sh)
wall = wall.resize((int(sw * scale) + 1, int(sh * scale) + 1), Image.LANCZOS)
left = (wall.width - W) // 2
top = wall.height - H
base = wall.crop((left, top, left + W, top + H))

strip = base.crop((0, BAR_Y, W, H))
small = strip.resize((W // 8, BAR_H // 8), Image.LANCZOS)
small = small.filter(ImageFilter.GaussianBlur(radius=4.0))
frost = small.resize((W, BAR_H), Image.BILINEAR)
# 毛玻璃常用的一点“提亮 + 提饱和”，让玻璃有存在感而不是单纯糊掉
from PIL import ImageEnhance
frost = ImageEnhance.Color(frost).enhance(1.18)
frost = ImageEnhance.Brightness(frost).enhance(1.06)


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


def highlight(layer):
    d = ImageDraw.Draw(layer)
    for i in range(24):
        a = int(26 * (1 - i / 24) ** 2)
        d.line([(0, i), (W, i)], fill=(255, 255, 255, a))
    d.line([(0, 0), (W, 0)], fill=(255, 255, 255, 120))


# 1) 现状：纯色
cur = base.convert('RGBA')
bar = Image.alpha_composite(Image.new('RGBA', (W, BAR_H), TINT + (ALPHA,)), icons_layer(ICON_COLOR))
cur.paste(bar, (0, BAR_Y), bar)
cur.convert('RGB').save(os.path.join(OUT_DIR, prefix + '_现状纯色.png'), quality=95)

# 2) Plan B：壁纸模糊
pb = base.convert('RGBA')
layer = Image.alpha_composite(frost.convert('RGBA'), Image.new('RGBA', (W, BAR_H), TINT + (ALPHA,)))
layer = Image.alpha_composite(layer, icons_layer(ICON_COLOR))
highlight(layer)
pb.paste(layer, (0, BAR_Y), layer)
pb.convert('RGB').save(os.path.join(OUT_DIR, prefix + '_毛玻璃.png'), quality=95)

# 3) 左右分割对比（左=现状纯色，右=Plan B 毛玻璃）
split = base.convert('RGBA')
flat_bar = Image.alpha_composite(Image.new('RGBA', (W, BAR_H), TINT + (ALPHA,)), icons_layer(ICON_COLOR))
half = 1080          # 落在两个图标之间，避免把中间图标劈成两半
split.paste(flat_bar.crop((0, 0, half, BAR_H)), (0, BAR_Y))
split.paste(layer.crop((half, 0, W, BAR_H)), (half, BAR_Y))
d = ImageDraw.Draw(split)
d.line([(half, BAR_Y), (half, H - 1)], fill=(255, 255, 255, 200), width=2)
split.convert('RGB').save(os.path.join(OUT_DIR, prefix + '_左右对比.png'), quality=95)

print('done', prefix, icon_mode)
