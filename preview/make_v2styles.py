"""v2.0 视觉方案预览：同一张壁纸，三种底栏处理。

- plain : 现状 v1.14（纯色 20%，壁纸清晰透出）
- smoke : 毛玻璃·烟熏（强模糊 + 深色叠层）
- milk  : 毛玻璃·乳白（强模糊 + 提亮提饱和 + 白色薄纱，偏 iOS 液态玻璃）

用法：python make_v2styles.py <壁纸路径> <输出前缀>
"""
import os, sys
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance

W, H = 1920, 968
BAR_H = 110
BAR_Y = H - BAR_H
ICON_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\source\res\drawable-nodpi'
OUT_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\preview'
ICONS = ['dock_ic_car', 'dock_ic_temp', 'dock_ic_seat', 'dock_ic_360',
         'dock_ic_bolt', 'dock_ic_phone', 'dock_ic_grid']
DARK = (0x20, 0x24, 0x29)
ICON_LIGHT = (0xF4, 0xF6, 0xFA)

wall_path, prefix = sys.argv[1], sys.argv[2]
os.makedirs(OUT_DIR, exist_ok=True)

wall = Image.open(wall_path).convert('RGB')
scale = max(W / wall.width, H / wall.height)
wall = wall.resize((int(wall.width * scale) + 1, int(wall.height * scale) + 1), Image.LANCZOS)
left = (wall.width - W) // 2
base = wall.crop((left, wall.height - H, left + W, wall.height))

strip = base.crop((0, BAR_Y, W, H))


def blur_strip(ds=10, radius=5.0):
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


def overlay_layer(alpha, color=DARK):
    return Image.new('RGBA', (W, BAR_H), color + (alpha,))


def gloss(layer):
    """顶部 1px 高光 + 24px 渐隐 + 底部内阴影（玻璃的立体感）"""
    d = ImageDraw.Draw(layer)
    for i in range(26):
        a = int(30 * (1 - i / 26) ** 2)
        d.line([(0, i), (W, i)], fill=(255, 255, 255, a))
    d.line([(0, 0), (W, 0)], fill=(255, 255, 255, 150))
    for i in range(18):
        a = int(40 * (i / 18) ** 2)
        d.line([(0, BAR_H - 1 - i), (W, BAR_H - 1 - i)], fill=(0, 0, 0, a))
    return layer


def compose(style):
    out = base.convert('RGBA')
    if style == 'plain':
        bar = Image.alpha_composite(overlay_layer(0x33), icons_layer())
    elif style == 'smoke':
        fr = blur_strip(10, 5.0)
        bar = Image.alpha_composite(fr.convert('RGBA'), overlay_layer(0x33))
        bar = Image.alpha_composite(bar, icons_layer())
        bar = gloss(bar)
    elif style == 'milk':
        fr = blur_strip(10, 5.0)
        fr = ImageEnhance.Color(fr).enhance(1.25)
        fr = ImageEnhance.Brightness(fr).enhance(1.12)
        bar = Image.alpha_composite(fr.convert('RGBA'), overlay_layer(0x1A))
        bar = Image.alpha_composite(bar, overlay_layer(0x38, (0xFF, 0xFF, 0xFF)))
        bar = Image.alpha_composite(bar, icons_layer((0x1B, 0x20, 0x28) if False else ICON_LIGHT))
        bar = gloss(bar)
    out.paste(bar, (0, BAR_Y), bar)
    return out.convert('RGB')


for s in ('plain', 'smoke', 'milk'):
    compose(s).save(os.path.join(OUT_DIR, f'{prefix}_{s}.png'), quality=92)
print('done', prefix)
