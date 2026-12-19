# -*- coding: utf-8 -*-
import os
D = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\models\decor'
for mid in ['divider_barrier_1', 'divider_barrier_2', 'divider_barrier_3', 'divider_barrier_miku']:
    V = []
    for line in open(os.path.join(D, mid + '.obj'), encoding='utf-8', errors='replace'):
        if line.startswith('v '):
            a = line.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    end = sorted([p for p in V if p[2] > 0.95], key=lambda p: p[2])
    clusters = []
    for p in end:
        if clusters and abs(p[2] - clusters[-1][-1][2]) <= 0.03:
            clusters[-1].append(p)
        else:
            clusters.append([p])
    print('==', mid)
    for c in clusters:
        zs = [p[2] for p in c]; ys = [p[1] for p in c]
        if len(c) >= 4:
            print('   z≈%.3f (%.3f..%.3f) n=%d y[%.2f,%.2f]' % (sum(zs) / len(zs), min(zs), max(zs), len(c), min(ys), max(ys)))
