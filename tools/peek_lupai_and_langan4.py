# -*- coding: utf-8 -*-
import os
import numpy as np
from PIL import Image
T = r'src\main\resources\assets\lupai\textures\decor'
for n in ['lupai1.png', 'lupai1_s.png', 'lupai1_n.png', 'lupai2.png', 'lupai2_s.png']:
    im = Image.open(os.path.join(T, n)).convert('RGBA'); a = np.asarray(im).astype(int)
    al = a[..., 3]
    print('%-14s %s alpha>0 %d/%d (min %d max %d) meanRGB %s' % (n, im.size, int((al > 0).sum()), al.size, al.min(), al.max(), a[..., :3].reshape(-1, 3).mean(axis=0).round(1)))

# langan4.obj 的 UV 是否采到黄色像素？
R = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'
obj = os.path.join(R, 'langanb', 'langan4.obj')
V = []; VT = []
for line in open(obj, encoding='utf-8', errors='replace'):
    ls = line.strip()
    if ls.startswith('v '):
        a1 = ls.split(); V.append((float(a1[1]), float(a1[2]), float(a1[3])))
    elif ls.startswith('vt '):
        a1 = ls.split(); VT.append((float(a1[1]), float(a1[2])))
tex = Image.open(os.path.join(T, 'langan.png')).convert('RGBA')
W, H = tex.size
yellow = 0; total = 0; yellow_faces = []
for line in open(obj, encoding='utf-8', errors='replace'):
    if line.startswith('f '):
        total += 1
        ids = [t.split('/') for t in line.split()[1:]]
        for p in ids:
            if len(p) > 1 and p[1]:
                u, v = VT[int(p[1]) - 1]
                x = min(W - 1, max(0, int(u * W))); y = min(H - 1, max(0, int((1 - v) * H)))
                c = tex.getpixel((x, y))
                if c[0] > 80 and c[1] > 60 and c[2] < 80 and c[3] > 20:
                    yellow += 1
                    yellow_faces.append((line[:80], c))
                    break
print('langan4.obj faces total', total, 'yellow-sampling faces', len(yellow_faces), yellow_faces[:5])
