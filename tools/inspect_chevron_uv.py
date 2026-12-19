# -*- coding: utf-8 -*-
import os
D = r'src\main\resources\assets\lupai\models\decor'
for name in ['chevron_straight_right', 'chevron_straight_left_s', 'chevron_bent_left']:
    obj = os.path.join(D, name + '.obj')
    V = []; VT = []
    for line in open(obj, encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('v '):
            a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
        elif ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
    print('==', name, 'verts', len(V), 'vt', len(VT))
    li = 0
    for line in open(obj, encoding='utf-8', errors='replace'):
        if not line.startswith('f '): continue
        ids = [t.split('/') for t in line.split()[1:]]
        pts = [V[int(p[0]) - 1] for p in ids]
        uvs = [VT[int(p[1]) - 1] for p in ids]
        li += 1
        if li > 40: break
        xs = [p[0] for p in pts]; ys = [p[1] for p in pts]; zs = [p[2] for p in pts]
        us = [u for u, v in uvs]; vs = [v for u, v in uvs]
        print('  f%02d pts X[%.2f,%.2f] Y[%.2f,%.2f] Z[%.2f,%.2f]  UV u[%.3f,%.3f] v[%.3f,%.3f] n=%d' % (
            li, min(xs), max(xs), min(ys), max(ys), min(zs), max(zs), min(us), max(us), min(vs), max(vs), len(ids)))
