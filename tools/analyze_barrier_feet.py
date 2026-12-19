# -*- coding: utf-8 -*-
import os
from collections import Counter
D = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\models\decor'
for mid in ['divider_barrier_1', 'divider_barrier_2', 'divider_barrier_3', 'divider_barrier_miku']:
    V = []
    for line in open(os.path.join(D, mid + '.obj'), encoding='utf-8', errors='replace'):
        if line.startswith('v '):
            a = line.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    ys = [p[1] for p in V]; ymin = min(ys)
    # 底部（脚）顶点
    foot = [p for p in V if p[1] <= ymin + 0.08]
    zf = sorted(set(round(p[2], 3) for p in foot))
    print('%-22s ymin %.3f  脚部顶点数 %d  Z 范围 [%.3f, %.3f]  不同 Z: %s' % (
        mid, ymin, len(foot), min(p[2] for p in foot), max(p[2] for p in foot), zf[:12]))
    # 底部 X 中心与 Z 中心的“杆”位置：按 |z|>0.8 分两端
    for side, sel in (('负端', [p for p in foot if p[2] < -0.5]), ('正端', [p for p in foot if p[2] > 0.5])):
        if sel:
            print('     %s: z[%.3f,%.3f] x[%.3f,%.3f] 顶点%d' % (side, min(p[2] for p in sel), max(p[2] for p in sel), min(p[0] for p in sel), max(p[0] for p in sel), len(sel)))
