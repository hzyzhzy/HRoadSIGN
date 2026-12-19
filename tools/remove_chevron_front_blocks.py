# -*- coding: utf-8 -*-
"""只删除诱导标正面内部的灰色凸台/内框条几何（不改牌面材质/UV/贴图，保留原色原贴图 + 透明反光膜）。"""
import io, os
import numpy as np

D = r'src\main\resources\assets\lupai\models\decor'
MODELS = ['chevron_bent_left', 'chevron_bent_right', 'chevron_straight_right',
          'chevron_straight_left', 'chevron_bent_right_rev',
          'chevron_straight_left_s', 'chevron_straight_right_s']


def poly(pts):
    n = np.zeros(3)
    for i in range(len(pts)):
        n += np.cross(pts[i], pts[(i + 1) % len(pts)])
    L = np.linalg.norm(n)
    return (n / L if L > 1e-12 else n), L / 2.0


def parse(lines):
    V = []; VT = []; flines = {}
    cur = 'default'
    for i, l in enumerate(lines):
        s = l.strip()
        if not s or s.startswith('#'): continue
        t = s.split()
        if t[0] == 'v': V.append(tuple(float(x) for x in t[1:4]))
        elif t[0] == 'vt': VT.append(tuple(float(x) for x in t[1:3]))
        elif t[0] == 'usemtl': cur = t[1] if len(t) > 1 else ''
        elif t[0] == 'f':
            ids = []
            for tok in t[1:]:
                p = tok.split('/')
                ids.append((int(p[0]) - 1 if p[0] else -1,
                            int(p[1]) - 1 if len(p) > 1 and p[1] else -1,
                            int(p[2]) - 1 if len(p) > 2 and p[2] else -1))
            flines[i] = (cur, ids)
    return V, VT, flines


for mid in MODELS:
    path = os.path.join(D, mid + '.obj')
    lines = io.open(path, encoding='utf-8', errors='replace').read().splitlines()
    V, VT, flines = parse(lines)

    # 找 +Z 主牌面
    best = None
    for li, (mat, ids) in flines.items():
        if mat == 'film': continue
        pts = [np.array(V[vi]) for vi, _, _ in ids]
        n, a = poly(pts)
        if n[2] > 0.7 and a > 0.3:
            zmax = max(p[2] for p in pts)
            if best is None or (a > 0.5 and zmax > best[0]):
                best = (zmax, li, pts, a)
    assert best is not None, mid
    zf, li_main, pts_main, area_main = best
    xs = [p[0] for p in pts_main]; ys = [p[1] for p in pts_main]
    x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)

    delete = set()
    for li, (mat, ids) in flines.items():
        if li == li_main or mat == 'film': continue
        pts = [np.array(V[vi]) for vi, _, _ in ids]
        n, a = poly(pts)
        if a >= 0.5: continue
        pxs = [p[0] for p in pts]; pys = [p[1] for p in pts]; pzs = [p[2] for p in pts]
        inside = (min(pxs) > x0 + 1e-3 and max(pxs) < x1 - 1e-3 and
                  min(pys) > y0 + 1e-3 and max(pys) < y1 - 1e-3)
        if not inside: continue
        if (min(pzs) > zf - 0.012
                or (max(pzs) > zf + 0.0005 and min(pzs) > zf - 0.045)
                or (min(pzs) > zf - 0.045 and max(pzs) < zf - 0.034)):
            delete.add(li)

    out = [l for i, l in enumerate(lines) if i not in delete]
    io.open(path, 'w', encoding='utf-8', newline='\n').write('\n'.join(out) + '\n')
    print('%-26s 删除正面内部装饰面 %d 个（保留主面原材质/UV + film 面）' % (mid, len(delete)))
