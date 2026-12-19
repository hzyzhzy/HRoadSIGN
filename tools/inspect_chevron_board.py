# -*- coding: utf-8 -*-
import os
from collections import Counter
from PIL import Image
D = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'
for name, tn in [('chevron_straight_right', 'lupai1'), ('chevron_straight_left_s', 'lupai2')]:
    tex = Image.open(os.path.join(T, tn + '.png')).convert('RGBA')
    W, H = tex.size
    def sample(u, v):
        x = min(W - 1, max(0, int(u * W))); y = min(H - 1, max(0, int(v * H)))
        return tex.getpixel((x, y))
    V = []; VT = []
    for line in open(os.path.join(D, name + '.obj'), encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('v '):
            a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
        elif ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
    print('==', name, 'tex', tn)
    li = 0
    for line in open(os.path.join(D, name + '.obj'), encoding='utf-8', errors='replace'):
        if not line.startswith('f '): continue
        li += 1
        ids = [t.split('/') for t in line.split()[1:]]
        pts = [V[int(p[0]) - 1] for p in ids]
        uvs = [VT[int(p[1]) - 1] for p in ids]
        if li < 37: continue
        c = sample(uvs[0][0], uvs[0][1])
        xs = [p[0] for p in pts]; ys = [p[1] for p in pts]; zs = [p[2] for p in pts]
        if li < 70:
            print('  f%03d X[%.2f,%.2f] Y[%.2f,%.2f] Z[%.2f,%.2f] uv0(%.3f,%.3f) col=%s' % (li, min(xs), max(xs), min(ys), max(ys), min(zs), max(zs), uvs[0][0], uvs[0][1], c))
    # 统计
    cc = Counter()
    li = 0
    for line in open(os.path.join(D, name + '.obj'), encoding='utf-8', errors='replace'):
        if not line.startswith('f '): continue
        li += 1
        ids = [t.split('/') for t in line.split()[1:]]
        uvs = [VT[int(p[1]) - 1] for p in ids]
        c = sample(uvs[0][0], uvs[0][1]); cc[c] += 1
    print('  color counts:', cc.most_common(8))
