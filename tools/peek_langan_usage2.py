# -*- coding: utf-8 -*-
import os
D = r'src\main\resources\assets\lupai\models\decor'
# 黄灯 UV 区域（langan.png 64x64，y 46..58 → v=1-y/64）
U0, U1 = 22 / 64.0, 31 / 64.0
V0, V1 = 1 - 59 / 64.0, 1 - 45 / 64.0
for name in ['guardrail_double_wave', 'guardrail_triple_wave', 'highway_median']:
    obj = os.path.join(D, name + '.obj')
    VT = []
    for line in open(obj, encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
    hits = 0; faces = 0
    for line in open(obj, encoding='utf-8', errors='replace'):
        if line.startswith('f '):
            faces += 1
            ids = [t.split('/') for t in line.split()[1:]]
            us = [VT[int(p[1]) - 1][0] for p in ids if len(p) > 1 and p[1]]
            vs = [VT[int(p[1]) - 1][1] for p in ids if len(p) > 1 and p[1]]
            if us and not (max(us) < U0 or min(us) > U1 or max(vs) < V0 or min(vs) > V1):
                hits += 1
    print('%-24s UV 包围盒与黄灯区相交的面: %d / %d' % (name, hits, faces))
