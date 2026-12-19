# -*- coding: utf-8 -*-
"""在所有 decor 模型上用各自贴图做面内多点采样，找金色面（黄灯）属于哪个模型。"""
import os
from collections import Counter
from PIL import Image
D = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'
TEXMAP = {
    'guardrail_double_wave': 'langan', 'guardrail_triple_wave': 'langan', 'highway_median': 'langan',
    'divider_barrier_1': 'langan2', 'divider_barrier_2': 'langan5', 'divider_barrier_3': 'langan6',
    'guardrail_concrete_side': 'langan3', 'guardrail_concrete_center': 'langan3',
    'guardrail_bridge_1': 'langan10', 'guardrail_bridge_2': 'langan11', 'divider_barrier_miku': 'langan7',
    'delineator_post': 'texture3', 'fishbone_line_a': 'texture1', 'fishbone_line_b': 'texture1',
}
for name, tn in TEXMAP.items():
    tex = Image.open(os.path.join(T, tn + '.png')).convert('RGBA')
    W, H = tex.size
    V = []; VT = []
    for line in open(os.path.join(D, name + '.obj'), encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('v '):
            a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
        elif ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
    gold = 0
    for line in open(os.path.join(D, name + '.obj'), encoding='utf-8', errors='replace'):
        if not line.startswith('f '): continue
        ids = [t.split('/') for t in line.split()[1:]]
        if any(len(p) < 2 or not p[1] for p in ids): continue
        uvs = [VT[int(p[1]) - 1] for p in ids]
        pts = list(uvs) + [((uvs[i][0] + uvs[(i + 1) % len(uvs)][0]) / 2, (uvs[i][1] + uvs[(i + 1) % len(uvs)][1]) / 2) for i in range(len(uvs))]
        pts.append((sum(u for u, v in uvs) / len(uvs), sum(v for u, v in uvs) / len(uvs)))
        for u, v in pts:
            x = min(W - 1, max(0, int(u * W))); y = min(H - 1, max(0, int((1 - v) * H)))
            c = tex.getpixel((x, y))
            if c[0] > 110 and c[1] > 90 and c[2] < 90 and c[3] > 20:
                gold += 1
                break
    print('%-26s %-10s gold faces: %d' % (name, tn, gold))
