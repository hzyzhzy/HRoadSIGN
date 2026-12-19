# -*- coding: utf-8 -*-
import os
from PIL import Image
D = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'
tex = Image.open(os.path.join(T, 'langan.png')).convert('RGBA')
W, H = tex.size
obj = os.path.join(D, 'highway_median.obj')
V = []; VT = []
for line in open(obj, encoding='utf-8', errors='replace'):
    ls = line.strip()
    if ls.startswith('v '):
        a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    elif ls.startswith('vt '):
        a = ls.split(); VT.append((float(a[1]), float(a[2])))
def sample(u, v):
    x = min(W - 1, max(0, int(u * W))); y = min(H - 1, max(0, int((1 - v) * H)))
    return tex.getpixel((x, y))
n = 0
for line in open(obj, encoding='utf-8', errors='replace'):
    if not line.startswith('f '): continue
    ids = [t.split('/') for t in line.split()[1:]]
    pts = [V[int(p[0]) - 1] for p in ids]
    uvs = [VT[int(p[1]) - 1] for p in ids]
    cz = sum(p[2] for p in pts) / len(pts)
    cx = sum(p[0] for p in pts) / len(pts)
    cy = sum(p[1] for p in pts) / len(pts)
    if abs(cz) < 0.35 and cy < 1.6 and cy > 0.2:
        c = sample(*uvs[0])
        if c[3] > 20:
            n += 1
            if n < 30:
                print('face c=(%.2f,%.2f,%.2f) uv[%s] col=%s' % (cx, cy, cz, ','.join('%.2f/%.2f' % u for u in uvs), c))
print('mid faces shown', n)
