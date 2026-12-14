"""方案三预览：轻量美化（上沿亮线 + 底栏轻渐变 + 底部暗角），不做模糊。

- plain : 现状 v1.14（纯色 20%）
- soft  : 轻量美化·轻微（渐变对比弱、亮线细、暗角浅）
- bold  : 轻量美化·明显（渐变对比强、亮线 2px、暗角深）

用法：python make_light.py <壁纸路径> <前缀>
"""
import os, sys
from PIL import Image, ImageDraw

W, H = 1920, 968
BAR_H = 110
BAR_Y = H - BAR_H
ICON_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\source\res\drawable-nodpi'
OUT_DIR = r'F:\Desktop\测试文件夹\DOCK-TEST\preview'
ICONS = ['dock_ic_car', 'dock_ic_temp', 'dock_ic_seat', 'dock_ic_360',
         'dock_ic_bolt', 'dock_ic_phone', 'dock_ic_grid']
ICON_LIGHT = (0xF4, 0xF6, 0xFA)

# 渐变端点：(颜色, alpha)，从底栏上沿到下沿
STOPS = {
    'soft': ((0x36, 0x3D, 0x47, 0x3C), (0x24, 0x29, 0x30, 0x30), (0x15, 0x18, 0x1D, 0x3A)),
    'bold': ((0x4A, 0x53, 0x60, 0x52), (0x22, 0x27, 0x2E, 0x33), (0x0C, 0x0E, 0x12, 0x4A)),
    # 官方式：整条基本透明，只在屏幕最下沿压暗
    'official': ((0x00, 0x00, 0x00, 0x00), (0x0A, 0x0C, 0x10, 0x0A), (0x06, 0x07, 0x09, 0x38)),
}

wall_path, prefix = sys.argv[1], sys.argv[2]
os.makedirs(OUT_DIR, exist_ok=True)

wall = Image.open(wall_path).convert('RGB')
scale = max(W / wall.width, H / wall.height)
wall = wall.resize((int(wall.width * scale) + 1, int(wall.height * scale) + 1), Image.LANCZOS)
left = (wall.width - W) // 2
base = wall.crop((left, wall.height - H, left + W, wall.height))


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


def vgrad(stops, n=BAR_H):
    """三段线性渐变，返回 1×n 的 RGBA 列"""
    a, b, c = stops
    col = Image.new('RGBA', (1, n))
    px = col.load()
    m1, m2 = int(n * 0.55), int(n * 0.82)
    for y in range(n):
        if y < m1:
            t, s, e = y / m1, a, b
        elif y < m2:
            t, s, e = (y - m1) / (m2 - m1), b, c
        else:
            t, s, e = 1.0, c, c
        px[0, y] = tuple(int(s[i] + (e[i] - s[i]) * t) for i in range(4))
    return col.resize((W, n), Image.NEAREST)


def compose(style):
    out = base.convert('RGBA')
    if style == 'plain':
        bar = Image.alpha_composite(Image.new('RGBA', (W, BAR_H), (0x20, 0x24, 0x29, 0x33)),
                                    icons_layer())
        out.paste(bar, (0, BAR_Y), bar)
    else:
        grad = vgrad(STOPS[style])
        line_w, line_a = (1, 0x8C) if style == 'soft' else (2, 0xC8)
        vig = 0x22 if style == 'soft' else 0x3A
        bar = grad.copy()
        d = ImageDraw.Draw(bar)
        # 上沿亮线（官方式没有这条线，靠纯渐隐）
        if style != 'official':
            d.line([(0, 0), (W, 0)], fill=(0xD8, 0xE6, 0xFF, line_a), width=line_w)
            for i in range(8):
                d.line([(0, line_w + i), (W, line_w + i)],
                       fill=(0xFF, 0xFF, 0xFF, int(26 * (1 - i / 8) ** 2)))
        # 底部暗角（官方式整条就靠这个压住图标）
        if style == 'official':
            for i in range(int(BAR_H * 0.75)):
                t = (i + 1) / (BAR_H * 0.75)
                d.line([(0, BAR_H - 1 - i), (W, BAR_H - 1 - i)],
                       fill=(0x06, 0x07, 0x09, int(0x46 * t ** 2)))
        else:
            for i in range(26):
                d.line([(0, BAR_H - 1 - i), (W, BAR_H - 1 - i)],
                       fill=(0, 0, 0, int(vig * ((i + 1) / 26) ** 2)))
        bar = Image.alpha_composite(bar, icons_layer())
        out.paste(bar, (0, BAR_Y), bar)
    return out.convert('RGB')


for s in ('plain', 'soft', 'bold', 'official'):
    compose(s).save(os.path.join(OUT_DIR, f'{prefix}_{s}.png'), quality=92)
print('done', prefix)
