# -*- coding: utf-8 -*-
"""检查修复后的 7 个 chevron OBJ 索引合法、VT 数量、以及 _n/_s 数值。"""
import os, glob
import numpy as np
from PIL import Image

D = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'

for path in sorted(glob.glob(os.path.join(D, 'chevron_*.obj'))):
    lines = open(path, encoding='utf-8', errors='replace').read().splitlines()
    nv = sum(1 for l in lines if l.startswith('v '))
    nvt = sum(1 for l in lines if l.startswith('vt '))
    nvn = sum(1 for l in lines if l.startswith('vn '))
    nf = 0; bad = 0
    for line in lines:
        if not line.startswith('f '): continue
        nf += 1
        tk = line.split()[1:]
        for tok in tk:
            p = tok.split('/')
            vi = int(p[0]); ti = int(p[1]) if len(p) > 1 and p[1] else 0; ni = int(p[2]) if len(p) > 2 and p[2] else 0
            if not (1 <= vi <= nv and 1 <= ti <= nvt and 1 <= ni <= nvn): bad += 1
    print('%-26s v=%d vt=%d vn=%d f=%d badIdx=%d' % (os.path.basename(path), nv, nvt, nvn, nf, bad))

print('--- textures ---')
for n in ['arrow_left_green_n', 'arrow_left_gold_n', 'arrow_right_green_n', 'arrow_right_gold_n',
          'arrow_left_green_s', 'arrow_left_gold_s', 'arrow_right_green_s', 'arrow_right_gold_s']:
    a = np.asarray(Image.open(os.path.join(T, n + '.png')).convert('RGBA'))
    if n.endswith('_n'):
        nx = a[..., 0] / 255 * 2 - 1; ny = a[..., 1] / 255 * 2 - 1; nz = a[..., 2] / 255 * 2 - 1
        L = np.sqrt(nx * nx + ny * ny + nz * nz)
        print('%s %s nx[%.3f,%.3f] ny[%.3f,%.3f] |n|[%.4f,%.4f] A=%d' % (
            n, a.shape[:2], nx.min(), nx.max(), ny.min(), ny.max(), L.min(), L.max(), int(a[..., 3].min())))
    else:
        print(n, a.shape[:2], 'unique RGBA:', np.unique(a.reshape(-1, 4), axis=0).tolist())
for n in ['arrow_left_green', 'arrow_right_green', 'arrow_left_gold', 'arrow_right_gold']:
    a = np.asarray(Image.open(os.path.join(T, n + '.png')).convert('RGBA'))
    cols, cnt = np.unique(a.reshape(-1, 4), axis=0, return_counts=True)
    print(n + '.png', a.shape[:2], [(tuple(int(x) for x in c), int(k)) for c, k in zip(cols, cnt)])
