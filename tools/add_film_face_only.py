# -*- coding: utf-8 -*-
"""只给 7 个诱导标 OBJ 添加透明反光膜面（film 材质），不重新生成贴图。"""
import os, io
import numpy as np

D = r'src\main\resources\assets\lupai\models\decor'
for mid in ['chevron_bent_left', 'chevron_bent_right', 'chevron_straight_right', 'chevron_straight_left',
            'chevron_bent_right_rev', 'chevron_straight_left_s', 'chevron_straight_right_s']:
    p = os.path.join(D, mid + '.obj')
    lines = io.open(p, encoding='utf-8', errors='replace').read().splitlines()
    if any(l.strip() == 'usemtl film' for l in lines):
        print(mid, '已有 film 面，跳过'); continue
    V = []
    for l in lines:
        if l.startswith('v '):
            a = l.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    best = None; bestA = 0; bestPts = None
    for i, l in enumerate(lines):
        if not l.startswith('f '): continue
        ids = [t.split('/') for t in l.split()[1:]]
        pts = [V[int(q[0]) - 1] for q in ids]
        if len(pts) != 4: continue
        zs = [q[2] for q in pts]
        if max(zs) - min(zs) > 1e-6: continue
        a, b, c = pts[0], pts[1], pts[2]
        nz0 = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        A = 0.0
        for k in range(1, 3):
            A += abs((pts[k][0] - pts[0][0]) * (pts[k + 1][1] - pts[0][1]) - (pts[k][1] - pts[0][1]) * (pts[k + 1][0] - pts[0][0])) * 0.5
        if A > bestA and abs(nz0) > 1e-9 and zs[0] > 0.05:
            bestA = A; best = i; bestPts = pts
    if bestPts is None:
        print(mid, '未找到 +Z 主面'); continue
    nv = len(V)
    last_v = max(i for i, l in enumerate(lines) if l.startswith('v '))
    lines[last_v + 1:last_v + 1] = ['v %.6f %.6f %.6f' % (q[0], q[1], q[2] + 0.0015) for q in bestPts]
    nvt = sum(1 for l in lines if l.startswith('vt '))
    xs = [q[0] for q in bestPts]; ys = [q[1] for q in bestPts]
    xmin, xmax = min(xs), max(xs); ymin, ymax = min(ys), max(ys)
    uvs = ['vt %.5f %.5f' % ((q[0] - xmin) / (xmax - xmin), (ymax - q[1]) / (ymax - ymin)) for q in bestPts]
    last_vt = max(i for i, l in enumerate(lines) if l.startswith('vt '))
    lines[last_vt + 1:last_vt + 1] = uvs
    lines += ['usemtl film', 'f ' + ' '.join('%d/%d' % (nv + k + 1, nvt + k + 1) for k in range(4))]
    io.open(p, 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
    print('%-26s film 面已加（z=%.4f 面积 %.2f）' % (mid, bestPts[0][2], bestA))
