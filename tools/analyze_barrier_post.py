# -*- coding: utf-8 -*-
import os
from collections import Counter
D = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\models\decor'
cur = {'divider_barrier_1': 1.208, 'divider_barrier_2': 1.0486, 'divider_barrier_3': 1.1353, 'divider_barrier_miku': 1.1353}
for mid, sc in cur.items():
    V = []
    for line in open(os.path.join(D, mid + '.obj'), encoding='utf-8', errors='replace'):
        if line.startswith('v '):
            a = line.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    for lo, hi, nm in ((0.2, 0.9, '中段'), (0.9, 1.3, '上段')):
        sel = [p for p in V if lo <= p[1] <= hi]
        zs = sorted(set(round(abs(p[2]), 3) for p in sel))
        print('%-22s %s |z| 值: %s' % (mid, nm, zs[:20]))
    # 当前倍率下两端最外沿
    zmax = max(abs(p[2]) for p in V); ymax = max(p[1] for p in V); xmax = max(abs(p[0]) for p in V)
    print('    原始外沿 z=%.3f x=%.3f h=%.3f  当前倍率 %.4f → z=%.3f h=%.3f' % (zmax, xmax, ymax, sc, zmax * sc, ymax * sc))
