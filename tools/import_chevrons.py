# -*- coding: utf-8 -*-
"""导入线形诱导标（7 个模型）：把模型位置拉回原点（杆脚底部中心 → (0, y=0)），
拷贝贴图（lupai1 / lupai2 及其 _s PBR）。"""
import io, os, shutil
import numpy as np
from PIL import Image

SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails\lupai'
DST_MODELS = r'src\main\resources\assets\lupai\models\decor'
DST_TEX = r'src\main\resources\assets\lupai\textures\decor'

# id, src obj base name, texture
MODELS = [
    ('chevron_bent_left',       'lupai1',  'lupai1'),
    ('chevron_bent_right',      'lupai2',  'lupai1'),
    ('chevron_straight_right',  'lupai3',  'lupai1'),
    ('chevron_straight_left',   'lupai4',  'lupai1'),
    ('chevron_bent_right_rev',  'lupai5',  'lupai1'),
    ('chevron_straight_left_s', 'lupai31', 'lupai2'),
    ('chevron_straight_right_s','lupai32', 'lupai2'),
]

for t in ['lupai1.png', 'lupai1_s.png', 'lupai2.png', 'lupai2_s.png']:
    shutil.copyfile(os.path.join(SRC, t), os.path.join(DST_TEX, t))
    print('copied tex', t)

for mid, base, tex in MODELS:
    lines = io.open(os.path.join(SRC, base + '.obj'), encoding='utf-8', errors='replace').read().splitlines()
    V = []
    vline_idx = []
    for i, line in enumerate(lines):
        if line.startswith('v '):
            a = line.split()
            V.append((float(a[1]), float(a[2]), float(a[3])))
            vline_idx.append(i)
    xs = [p[0] for p in V]; ys = [p[1] for p in V]; zs = [p[2] for p in V]
    ymin = min(ys)
    # 底部（最下面 0.05 格内）顶点的 X/Z 中心 = 杆脚中心
    bot = [p for p in V if p[1] <= ymin + 0.05]
    cx = (min(p[0] for p in bot) + max(p[0] for p in bot)) / 2
    cz = (min(p[2] for p in bot) + max(p[2] for p in bot)) / 2
    dx, dy, dz = -cx, -ymin, -cz
    for i, p in zip(vline_idx, V):
        lines[i] = 'v %.6f %.6f %.6f' % (p[0] + dx, p[1] + dy, p[2] + dz)
    io.open(os.path.join(DST_MODELS, mid + '.obj'), 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
    xs2 = [p[0] + dx for p in V]; ys2 = [p[1] + dy for p in V]; zs2 = [p[2] + dz for p in V]
    print('%-24s 平移(%+.3f,%+.3f,%+.3f) → X[%.3f,%.3f] Y[%.3f,%.3f] Z[%.3f,%.3f]' % (
        mid, dx, dy, dz, min(xs2), max(xs2), min(ys2), max(ys2), min(zs2), max(zs2)))
