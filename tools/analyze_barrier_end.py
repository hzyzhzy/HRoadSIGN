# -*- coding: utf-8 -*-
import os
D = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\models\decor'
for mid in ['divider_barrier_1', 'divider_barrier_2', 'divider_barrier_3', 'divider_barrier_miku']:
    V = []
    for line in open(os.path.join(D, mid + '.obj'), encoding='utf-8', errors='replace'):
        if line.startswith('v '):
            a = line.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    print('==', mid)
    ymax = max(p[1] for p in V)
    for lo, hi in ((0.0, 0.2), (0.2, 0.5), (0.5, 0.9), (0.9, 1.2), (1.2, 1.5)):
        sel = [p for p in V if lo <= p[1] < hi and p[2] > 0.5]
        if not sel: continue
        zs = sorted(set(round(p[2], 3) for p in sel))
        print('  y[%.1f,%.1f) z值: %s' % (lo, hi, zs[-10:]))
