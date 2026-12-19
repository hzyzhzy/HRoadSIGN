# -*- coding: utf-8 -*-
import os, sys
R = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails\lupai'
for rel in ['lupai1', 'lupai2', 'lupai3', 'lupai4', 'lupai5', 'lupai31', 'lupai32']:
    obj = os.path.join(R, rel + '.obj')
    xs = []; ys = []; zs = []; vt = 0; vn = 0; f = 0; mats = set()
    for line in open(obj, encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('v '):
            a = ls.split(); xs.append(float(a[1])); ys.append(float(a[2])); zs.append(float(a[3]))
        elif ls.startswith('vt '): vt += 1
        elif ls.startswith('vn '): vn += 1
        elif ls.startswith('f '): f += 1
        elif ls.startswith('usemtl'): mats.add(ls.split()[1])
    mtl = os.path.join(R, rel + '.mtl')
    tex = ''
    if os.path.exists(mtl):
        for l in open(mtl, encoding='utf-8', errors='replace'):
            if l.strip().startswith('map_Kd'): tex = l.split()[1]
    print('%-8s v=%-4d f=%-4d X[%.3f,%.3f] Y[%.3f,%.3f] Z[%.3f,%.3f] 中心(%.3f,%.3f) tex=%s mats=%d' % (
        rel, len(xs), f, min(xs), max(xs), min(ys), max(ys), min(zs), max(zs),
        (min(xs) + max(xs)) / 2, (min(zs) + max(zs)) / 2, tex, len(mats)))
    # 底部（Y 最低 5%）的顶点中心（应为杆脚）
    ymin = min(ys); yb = [i for i, y in enumerate(ys) if y <= ymin + 0.05]
    print('    底部顶点 y<=%.3f: X[%.3f,%.3f] Z[%.3f,%.3f]' % (ymin + 0.05, min(xs[i] for i in yb), max(xs[i] for i in yb), min(zs[i] for i in yb), max(zs[i] for i in yb)))
    for extra in (rel + '_s.png', 'lupai26.png', 'texture1.png'):
        pass
import glob
for p in sorted(glob.glob(os.path.join(R, '*.png'))):
    from PIL import Image
    im = Image.open(p).convert('RGBA')
    print(os.path.basename(p), im.size, os.path.getsize(p))
