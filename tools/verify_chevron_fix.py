# -*- coding: utf-8 -*-
"""验证修复后的 chevron OBJ：
  1) 对比备份，列出被删的面（确认没有误删牌体/杆子）；
  2) 确认 arrow 材质面只有 1 个、朝 +Z、UV 0..1；
  3) 确认 rect 内没有 z>0.0625 的残留装饰面；
  4) 统计各模型保留的面数。
"""
import os
import numpy as np

D = r'src\main\resources\assets\lupai\models\decor'
B = r'backup-deploy\chevron_front_fix_backup'
MODELS = ['chevron_bent_left', 'chevron_bent_right', 'chevron_straight_right',
          'chevron_straight_left', 'chevron_bent_right_rev',
          'chevron_straight_left_s', 'chevron_straight_right_s']


def parse(path):
    V = []; VT = []; VN = []; faces = []; cur = 'default'
    for line in open(path, encoding='utf-8', errors='replace'):
        s = line.strip()
        if not s or s.startswith('#'): continue
        t = s.split()
        if t[0] == 'v': V.append(tuple(float(x) for x in t[1:4]))
        elif t[0] == 'vt': VT.append(tuple(float(x) for x in t[1:3]))
        elif t[0] == 'vn': VN.append(tuple(float(x) for x in t[1:4]))
        elif t[0] == 'usemtl': cur = t[1] if len(t) > 1 else ''
        elif t[0] == 'f':
            ids = []
            for tok in t[1:]:
                p = tok.split('/')
                ids.append((int(p[0]) - 1 if p[0] else -1,
                            int(p[1]) - 1 if len(p) > 1 and p[1] else -1,
                            int(p[2]) - 1 if len(p) > 2 and p[2] else -1))
            faces.append((cur, ids))
    return V, VT, VN, faces


def narea(pts):
    n = np.zeros(3)
    for i in range(len(pts)):
        n += np.cross(pts[i], pts[(i + 1) % len(pts)])
    L = np.linalg.norm(n)
    return (n / L if L > 1e-12 else n), L / 2


def key(V, VT, f):
    mat, ids = f
    pts = [tuple(round(x, 5) for x in V[vi]) for vi, _, _ in ids]
    uvs = [tuple(round(x, 5) for x in VT[ti]) if ti >= 0 else None for _, ti, _ in ids]
    return (mat, tuple(pts), tuple(uvs))


for mid in MODELS:
    V0, VT0, VN0, F0 = parse(os.path.join(B, mid + '.obj'))
    V1, VT1, VN1, F1 = parse(os.path.join(D, mid + '.obj'))
    keys0 = {key(V0, VT0, f) for f in F0}
    keys1 = {key(V1, VT1, f) for f in F1}
    # 被删的面：在 F0 不在 F1（按几何+材质+UV 匹配）
    removed = [f for f in F0 if key(V0, VT0, f) not in keys1]
    added = [f for f in F1 if key(V1, VT1, f) not in keys0]
    # 主面（arrow）
    arrows = [(f, narea([np.array(V1[vi]) for vi, _, _ in f[1]])) for f in F1 if f[0] == 'arrow']
    print('=' * 90)
    print('%s 面数 %d -> %d | 删除 %d | 新增/修改 %d | arrow 面 %d' % (mid, len(F0), len(F1), len(removed), len(added), len(arrows)))
    rem_summary = {}
    for f in removed:
        mats = f[0][:6]
        pts = [np.array(V0[vi]) for vi, _, _ in f[1]]
        n, a = narea(pts)
        zmin = min(p[2] for p in pts); zmax = max(p[2] for p in pts)
        key2 = (round(zmin, 2), round(zmax, 2))
        rem_summary.setdefault(key2, [0, 0.0])
        rem_summary[key2][0] += 1; rem_summary[key2][1] += a
    print('  删除面 z 范围汇总:', {str(k): (v[0], round(v[1], 3)) for k, v in sorted(rem_summary.items())})
    for f, (n, a) in arrows:
        pts = [np.array(V1[vi]) for vi, _, _ in f[1]]
        uvs = [VT1[ti] for _, ti, _ in f[1]]
        print('  arrow: n=(%.2f,%.2f,%.2f) area=%.4f z=%.3f uv=%s vn=%s' % (
            n[0], n[1], n[2], a, max(p[2] for p in pts),
            [(round(u, 2), round(v, 2)) for u, v in uvs], [VN1[ni] for _, _, ni in f[1]][:1]))
    # 残留的 rect 内部 z > 0.0625 的面
    pts_main = [np.array(V1[vi]) for vi, _, _ in arrows[0][0][1]]
    x0, x1 = min(p[0] for p in pts_main), max(p[0] for p in pts_main)
    y0, y1 = min(p[1] for p in pts_main), max(p[1] for p in pts_main)
    resid = []
    for f in F1:
        pts = [np.array(V1[vi]) for vi, _, _ in f[1]]
        xs = [p[0] for p in pts]; ys = [p[1] for p in pts]; zs = [p[2] for p in pts]
        if min(xs) > x0 - 1e-6 and max(xs) < x1 + 1e-6 and min(ys) > y0 - 1e-6 and max(ys) < y1 + 1e-6 and max(zs) > 0.0625:
            resid.append((f[0][:6], round(max(zs), 3)))
    print('  rect 内 z>0.0625 残留:', resid[:10], '共', len(resid))
