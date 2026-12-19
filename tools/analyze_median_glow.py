# -*- coding: utf-8 -*-
import os, sys
from collections import Counter
from PIL import Image

R = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'
im = Image.open(os.path.join(R, 'langanb', 'langan.png')).convert('RGBA')
px = list(im.getdata())
c = Counter(p for p in px if p[3] > 20)
print('langan.png colors:')
for k, v in c.most_common(20):
    print('   ', k, v)

obj = os.path.join(R, 'langanb', 'langan4.obj')
V = []; VT = []
mats = {}   # usemtl -> [face uvs, face centers]
cur = None
for line in open(obj, encoding='utf-8', errors='replace'):
    ls = line.strip()
    if ls.startswith('v '):
        a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    elif ls.startswith('vt '):
        a = ls.split(); VT.append((float(a[1]), float(a[2])))
    elif ls.startswith('usemtl'):
        cur = ls.split()[1]; mats.setdefault(cur, [])
    elif ls.startswith('f '):
        ids = [t.split('/') for t in ls.split()[1:]]
        uv = [VT[int(p[1]) - 1] for p in ids if len(p) > 1 and p[1]]
        p3 = [V[int(p[0]) - 1] for p in ids]
        mats[cur].append((uv, p3))
for m, fs in mats.items():
    allu = [u for uv, _ in fs for u, v in uv]
    allv = [v for uv, _ in fs for u, v in uv]
    print('mat %-40s faces=%d U[%.3f,%.3f] V[%.3f,%.3f]' % (m, len(fs), min(allu), max(allu), min(allv), max(allv)))
    # 找绿色面：采样贴图看 u,v 的平均色
    def col(uv):
        w, h = im.size
        u = sum(p[0] for p in uv) / len(uv); v = sum(p[1] for p in uv) / len(uv)
        x = min(w - 1, max(0, int(u * w))); y = min(h - 1, max(0, int((1 - v) * h)))
        return im.getpixel((x, y))
    cc = Counter(col(uv) for uv, _ in fs)
    print('      face colors:', cc.most_common(8))
