# -*- coding: utf-8 -*-
"""修复线形诱导标正面（可复现）。

根因：玩家面向模型 +Z 侧（DecorBlock.FACING 朝向玩家，DecorRenderer yaw 使 +Z 对准 FACING），
旧脚本却把背面 f036（-Z、z=0.031）改成 arrow；真正可见的正面 f038（+Z、z=0.062）仍是
lupai1/lupai2 材质，且上面还有原资源包遗留的 2 个灰色 3D 凸台（z=0.053~0.072）和一圈内框条
（z=0.025~0.075）—— 光影下这些斜面/平面受光明暗不同，就是“6 块规整区域”。

本脚本对 7 个 chevron_*.obj：
  1. 找到 +Z 侧最大的牌面主面（z_front=0.062）及其 XY 矩形；
  2. 删除矩形内部、向前凸出的装饰面（凸台 12 面 + 内框条 20 面），保留牌体侧面与杆子；
  3. 把主面材质改为 arrow，UV 按 XY 连续映射到整张 0..1（整面一张箭头贴图）；
  4. 原文件备份到 backup-deploy/chevron_front_fix_backup/（只备份一次，不覆盖旧备份）。
"""
import io, os, shutil
import numpy as np

D = r'src\main\resources\assets\lupai\models\decor'
BACKUP = r'backup-deploy\chevron_front_fix_backup'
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
    V = []; VT = []
    flines = {}   # line index -> (mat, ids)
    cur = 'default'
    for i, l in enumerate(lines):
        s = l.strip()
        if not s or s.startswith('#'):
            continue
        t = s.split()
        if t[0] == 'v':
            V.append(tuple(float(x) for x in t[1:4]))
        elif t[0] == 'vt':
            VT.append(tuple(float(x) for x in t[1:3]))
        elif t[0] == 'usemtl':
            cur = t[1] if len(t) > 1 else ''
        elif t[0] == 'f':
            ids = []
            for tok in t[1:]:
                p = tok.split('/')
                ids.append((int(p[0]) - 1 if p[0] else -1,
                            int(p[1]) - 1 if len(p) > 1 and p[1] else -1,
                            int(p[2]) - 1 if len(p) > 2 and p[2] else -1))
            flines[i] = (cur, ids)
    return V, VT, flines


def fix(mid):
    path = os.path.join(D, mid + '.obj')
    os.makedirs(BACKUP, exist_ok=True)
    bak = os.path.join(BACKUP, mid + '.obj')
    if not os.path.exists(bak):
        shutil.copyfile(path, bak)
    lines = io.open(path, encoding='utf-8', errors='replace').read().splitlines()
    V, VT, flines = parse(lines)

    # ---- 找 +Z 主牌面：面积最大（>0.3）、法线朝 +Z、且 z 最大者 ----
    best = None
    for li, (mat, ids) in flines.items():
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
    if not (x0 >= 0 or True):
        pass

    # ---- 标记要删的装饰小面：完全在牌面矩形内部（内缩 1e-3）、面积<0.5，且满足其一：----
    #   a) min z > zf - 0.012：凸台（z 0.053~0.072）
    #   b) max z > zf + 0.0005 且 min z > zf - 0.045：内框条（z 0.025~0.075，含其朝 -Z 的 z=0.025 背面）
    #   杆子分段面（z<=-0.03）与牌背卡条内面（z=0.031）不满足，保留；牌体侧面/背面在矩形边界外，保留。
    delete = set()
    for li, (mat, ids) in flines.items():
        if li == li_main:
            continue
        pts = [np.array(V[vi]) for vi, _, _ in ids]
        n, a = poly(pts)
        if a >= 0.5:
            continue
        pxs = [p[0] for p in pts]; pys = [p[1] for p in pts]; pzs = [p[2] for p in pts]
        inside = (min(pxs) > x0 + 1e-3 and max(pxs) < x1 - 1e-3 and
                  min(pys) > y0 + 1e-3 and max(pys) < y1 - 1e-3)
        if not inside:
            continue
        if (min(pzs) > zf - 0.012
                or (max(pzs) > zf + 0.0005 and min(pzs) > zf - 0.045)
                or (min(pzs) > zf - 0.045 and max(pzs) < zf - 0.034)):
            delete.add(li)

    # ---- 主面重写 UV（按 XY 连续映射整张 0..1） ----
    mat_main, ids_main = flines[li_main]
    vt_base = len(VT)
    new_vt = []
    new_toks = []
    for k, (vi, ti, ni) in enumerate(ids_main):
        x, y, z = V[vi]
        u = (x - x0) / (x1 - x0)
        v = (y1 - y) / (y1 - y0)      # v=0 在贴图顶部（y1）
        new_vt.append((u, v))
        new_toks.append('%d/%d/%d' % (vi + 1, vt_base + k + 1, ni + 1) if ni >= 0
                        else '%d/%d' % (vi + 1, vt_base + k + 1))
    new_face = 'f ' + ' '.join(new_toks)

    # ---- 重建行列表 ----
    out = []
    for i, l in enumerate(lines):
        if i in delete:
            continue
        if i == li_main:
            out.append('usemtl arrow')
            out.append(new_face)
            out.append('usemtl ' + mat_main)
            continue
        out.append(l)
    # 把新 vt 插到最后一个 vt 行后面（在所有 f 之前）
    last_vt = max(i for i, l in enumerate(out) if l.startswith('vt '))
    out[last_vt + 1:last_vt + 1] = ['vt %.5f %.5f' % uv for uv in new_vt]

    io.open(path, 'w', encoding='utf-8', newline='\n').write('\n'.join(out) + '\n')
    print('%-26s 主面 f%03d %s 面积%.4f rect X[%.3f,%.3f] Y[%.3f,%.3f] zf=%.3f | 删除装饰面 %d 个 | 新UV %s' % (
        mid, li_main, mat_main[:8], area_main, x0, x1, y0, y1, zf, len(delete),
        '(%s)' % ', '.join('%.2f,%.2f' % (u, v) for u, v in new_vt)))


if __name__ == '__main__':
    for mid in MODELS:
        fix(mid)
    print('done')
