"""按 Flyme Auto 官网底栏参数复刻：轻模糊 + 白纱 + 极淡压暗。

- sharp   : 现状（均匀叠色 20%，壁纸锐利透出）
- flyme_s : 模糊 radius 12 + 白纱 8% + 暗 4% + 细亮边（官网观感）
- flyme_m : 模糊 radius 22 + 白纱 10% + 暗 6% + 细亮边

用法：python make_flyme.py <壁纸路径> <前缀>
"""
import os, sys
from PIL import Image, ImageDraw, ImageFilter

W, H = 1920, 968
BAR_H = 110
BAR_Y = H - BAR_H
ICON_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\source\res\drawable-nodpi'
OUT_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\preview'
ICONS = ['dock_ic_car', 'dock_ic_temp', 'dock_ic_seat', 'dock_ic_360',
         'dock_ic_bolt', 'dock_ic_phone', 'dock_ic_grid']
ICON_LIGHT = (0xF4, 0xF6, 0xFA)

wall_path, prefix = sys.argv[1], sys.argv[2]
os.makedirs(OUT_DIR, exist_ok=True)

wall = Image.open(wall_path).convert('RGB')
scale = max(W / wall.width, H / wall.height)
wall = wall.resize((int(wall.width * scale) + 1, int(wall.height * scale) + 1), Image.LANCZOS)
left = (wall.width - W) // 2
base = wall.crop((left, wall.height - H, left + W, wall.height))
strip = base.crop((0, BAR_Y, W, H))


def icons_layer():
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
        solid = Image.new('RGBA', ic.size, ICON_LIGHT + (255,))
        solid.putalpha(ic.getchannel('A'))
        cx = pad + slot * (i + 0.5)
        layer.paste(solid, (int(cx - iw / 2), int(BAR_H / 2 - icon_h / 2)), solid)
    return layer


def compose(kind):
    out = base.convert('RGBA')
    if kind == 'sharp':
        bar = Image.alpha_composite(Image.new('RGBA', (W, BAR_H), (0x20, 0x24, 0x29, 0x33)),
                                    icons_layer())
    else:
        r, ww, da = (12, 0x14, 0x0A) if kind == 'flyme_s' else (22, 0x1A, 0x10)
        fr = strip.filter(ImageFilter.GaussianBlur(radius=r)).convert('RGBA')
        bar = Image.alpha_composite(fr, Image.new('RGBA', (W, BAR_H), (0xFF, 0xFF, 0xFF, ww)))
        bar = Image.alpha_composite(bar, Image.new('RGBA', (W, BAR_H), (0x08, 0x0A, 0x0E, da)))
        d = ImageDraw.Draw(bar)
        d.line([(0, 0), (W, 0)], fill=(0xFF, 0xFF, 0xFF, 0x30), width=1)
        bar = Image.alpha_composite(bar, icons_layer())
    out.paste(bar, (0, BAR_Y), bar)
    return out.convert('RGB')


for k in ('sharp', 'flyme_s', 'flyme_m'):
    compose(k).save(os.path.join(OUT_DIR, f'{prefix}_{k}.png'), quality=92)
print('done', prefix)
