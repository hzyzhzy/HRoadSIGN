# -*- coding: utf-8 -*-
import os
from collections import Counter
from PIL import Image
D = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'
tex = Image.open(os.path.join(T, 'langan.png')).convert('RGBA')
W, H = tex.size
def sample(u, v):
    x = min(W - 1, max(0, int(u * W))); y = min(H - 1, max(0, int((1 - v) * H)))
    return tex.getpixel((x, y))
for name in ['guardrail_double_wave', 'guardrail_triple_wave', 'highway_median']:
    obj = os.path.join(D, name + '.obj')
    V = []; VT = []
    for line in open(obj, encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('v '):
            a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
        elif ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
    gold = []; colors = Counter()
    for line in open(obj, encoding='utf-8', errors='replace'):
        if not line.startswith('f '): continue
        ids = [t.split('/') for t in line.split()[1:]]
        uvs = [VT[int(p[1]) - 1] for p in ids]
        # 多边形内多点点采样（重心坐标：顶点附近 + 边中点 + 中心）
        pts = []
        n = len(uvs)
        for i in range(n):
            pts.append(uvs[i])
            a, b = uvs[i], uvs[(i + 1) % n]
            pts.append(((a[0] + b[0]) / 2, (a[1] + b[1]) / 2))
        pts.append((sum(u for u, v in uvs) / n, sum(v for u, v in uvs) / n))
        hit = False
        for u, v in pts:
            c = sample(u, v)
            colors[c] += 1
            if c[0] > 110 and c[1] > 90 and c[2] < 90 and c[3] > 20:
                hit = True
        if hit:
            p3 = [V[int(p[0]) - 1] for p in ids]
            gold.append((tuple(round(sum(q[i] for q in p3) / len(p3), 2) for i in range(3)), uvs[:4]))
    print('==', name, 'gold faces', len(gold))
    for g in gold[:6]:
        print('   at', g[0], 'uv', [(round(u, 3), round(v, 3)) for u, v in g[1]])
    print('   top colors', colors.most_common(8))
