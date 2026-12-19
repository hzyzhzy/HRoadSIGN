# -*- coding: utf-8 -*-
import os
from PIL import Image
T = r'src\main\resources\assets\lupai\textures\decor'
D = r'src\main\resources\assets\lupai\models\decor'
tex = Image.open(os.path.join(T, 'langan.png')).convert('RGBA')
W, H = tex.size
for name in ['guardrail_double_wave', 'guardrail_triple_wave', 'highway_median']:
    obj = os.path.join(D, name + '.obj')
    V = []; VT = []
    for line in open(obj, encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
    yellow = 0; faces = 0
    for line in open(obj, encoding='utf-8', errors='replace'):
        if line.startswith('f '):
            faces += 1
            ids = [t.split('/') for t in line.split()[1:]]
            hit = False
            for p in ids:
                if len(p) > 1 and p[1]:
                    u, v = VT[int(p[1]) - 1]
                    x = min(W - 1, max(0, int(u * W))); y = min(H - 1, max(0, int((1 - v) * H)))
                    c = tex.getpixel((x, y))
                    if c[0] > 80 and c[1] > 60 and c[2] < 80 and c[3] > 20:
                        hit = True
            if hit: yellow += 1
    print('%-24s faces %d, 采到黄色的面 %d' % (name, faces, yellow))

# 打印 langan.png 布局（每 2px 一个字符）
print('langan.png 布局（G=绿 Y=黄 灰=.）')
for y in range(0, H, 2):
    row = ''
    for x in range(0, W, 1):
        r, g, b, a = tex.getpixel((x, y))
        if a < 20: row += ' '
        elif g > r + 20: row += 'G'
        elif r > 80 and g > 60 and b < 80: row += 'Y'
        else: row += '.'
    print('%2d %s' % (y, row))

# lupai1.png 放大看
im = Image.open(os.path.join(T, 'lupai1.png')).convert('RGBA')
print('lupai1.png:')
for y in range(16):
    row = ''
    for x in range(16):
        r, g, b, a = im.getpixel((x, y))
        if a < 20: row += ' '
        elif g > r + 25: row += 'G'
        elif r > g + 25: row += 'R'
        elif r > 180 and g > 180: row += 'W'
        else: row += '.'
    print(row)
