# -*- coding: utf-8 -*-
"""① 诱导标：在每个模型 +Z 正面（arrow 面）前 0.0015 处加一层「透明反光膜面」（材质 film，UV 0~1）。
   ② 生成透明反光膜贴图 film_overlay.png + 更细更密（1px 颗粒，64×64=4096 粒）的 _n 与 _s。
   ③ langan_s.png：仅修 alpha（黄灯 254 发光 / 其余 255 不发光），RGB 保持源包原件。"""
import os, io
import numpy as np
from PIL import Image

D = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'

# ---------- ② 透明反光膜贴图 ----------
W = 64
col = np.zeros((W, W, 4), np.uint8)
col[..., 0] = 255; col[..., 1] = 255; col[..., 2] = 255; col[..., 3] = 90   # 半透明白膜（35%）
Image.fromarray(col, 'RGBA').save(os.path.join(T, 'film_overlay.png'))

yy, xx = np.mgrid[0:W, 0:W].astype(np.float32)
# 1px 一粒微棱镜：按 (x%2, y%2) 四象限棋盘交错倾斜 → 每像素一个颗粒，共 4096 粒，比之前 2px×32×32 更细更多
sx = np.where((xx % 2) == 0, 1.0, -1.0)
sy = np.where((yy % 2) == 0, 1.0, -1.0)
nx = 0.26 * sx
ny = 0.26 * sy
nz = np.sqrt(np.clip(1 - nx * nx - ny * ny, 0.05, 1))
n = np.zeros((W, W, 4), np.uint8)
n[..., 0] = np.clip((nx * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
n[..., 1] = np.clip((ny * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
n[..., 2] = np.clip((nz * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
n[..., 3] = 255
Image.fromarray(n, 'RGBA').save(os.path.join(T, 'film_overlay_n.png'))

s = np.zeros((W, W, 4), np.uint8)
s[..., 0] = 225   # 光滑度
s[..., 1] = 120   # F0 ≈ 0.47
s[..., 2] = 0
s[..., 3] = 255   # 不发光
Image.fromarray(s, 'RGBA').save(os.path.join(T, 'film_overlay_s.png'))
print('film_overlay 贴图已生成（64×64，1px 颗粒 4096 粒）')

# ---------- ① 诱导标 OBJ 加透明反光膜面 ----------
for mid in ['chevron_bent_left', 'chevron_bent_right', 'chevron_straight_right', 'chevron_straight_left',
            'chevron_bent_right_rev', 'chevron_straight_left_s', 'chevron_straight_right_s']:
    p = os.path.join(D, mid + '.obj')
    lines = io.open(p, encoding='utf-8', errors='replace').read().splitlines()
    # 已有 film 面则跳过（幂等）
    if any(l.strip() == 'usemtl film' for l in lines):
        print(mid, '已有 film 面，跳过'); continue
    V = []; 
    for l in lines:
        if l.startswith('v '):
            a = l.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    # 找 +Z 正面主面：法线 +Z、面积最大的面
    best = None; bestA = 0; bestPts = None
    for i, l in enumerate(lines):
        if not l.startswith('f '): continue
        ids = [t.split('/') for t in l.split()[1:]]
        pts = [V[int(q[0]) - 1] for q in ids]
        if len(pts) != 4: continue
        zs = [q[2] for q in pts]
        if max(zs) - min(zs) > 1e-6: continue        # 非平面水平面
        # 法线方向：叉积 z
        a, b, c = pts[0], pts[1], pts[2]
        ux, uy = b[0] - a[0], b[1] - a[1]; vx, vy = c[0] - a[0], c[1] - a[1]
        nz0 = ux * vy - uy * vx
        A = 0.0
        for k in range(1, 3):
            A += abs((pts[k][0] - pts[0][0]) * (pts[k + 1][1] - pts[0][1]) - (pts[k][1] - pts[0][1]) * (pts[k + 1][0] - pts[0][0])) * 0.5
        if A > bestA and abs(nz0) > 1e-9:
            bestA = A; best = i; bestPts = pts
    # 判断 +Z 面：顶点 z 是牌面最大值（牌体 z 约 0.031~0.062，背面 z=0.031、正面 0.062）
    zboard = max(bestPts and [q[2] for q in bestPts])
    if zboard < 0.05:
        # 选错了（背面），改找 z 最大的平面
        cand = []
        for i, l in enumerate(lines):
            if not l.startswith('f '): continue
            ids = [t.split('/') for t in l.split()[1:]]
            pts = [V[int(q[0]) - 1] for q in ids]
            if len(pts) != 4: continue
            zs = [q[2] for q in pts]
            if max(zs) - min(zs) > 1e-6: continue
            A = 0.0
            for k in range(1, 3):
                A += abs((pts[k][0] - pts[0][0]) * (pts[k + 1][1] - pts[0][1]) - (pts[k][1] - pts[0][1]) * (pts[k + 1][0] - pts[0][0])) * 0.5
            cand.append((A, zs[0], i, pts))
        cand.sort(key=lambda t: (-t[0], -t[1]))
        bestA, zboard, best, bestPts = cand[0]
    # 加 4 个新顶点（z + 0.0015）
    nv = len(V)
    new_v = ['v %.6f %.6f %.6f' % (q[0], q[1], q[2] + 0.0015) for q in bestPts]
    # 加 4 个新 vt：从上往下 (0,1),(1,1),(1,0),(0,0) 依 XY 位置计算
    xs = [q[0] for q in bestPts]; ys = [q[1] for q in bestPts]
    xmin, xmax = min(xs), max(xs); ymin, ymax = min(ys), max(ys)
    uvs = []
    for q in bestPts:
        u = (q[0] - xmin) / (xmax - xmin); v = (ymax - q[1]) / (ymax - ymin)
        uvs.append('vt %.5f %.5f' % (u, v))
    nvt = sum(1 for l in lines if l.startswith('vt '))
    last_v = max(i for i, l in enumerate(lines) if l.startswith('v '))
    lines[last_v + 1:last_v + 1] = new_v
    # 重新找最后 vt 行（索引偏移）
    last_vt = max(i for i, l in enumerate(lines) if l.startswith('vt '))
    lines[last_vt + 1:last_vt + 1] = uvs
    # 结尾追加 usemtl film + f 面
    fids = ' '.join('%d/%d/%s' % (nv + k + 1, nvt + k + 1, '') for k in range(4))
    # 去掉尾部空斜杠
    parts = []
    for k in range(4):
        parts.append('%d/%d' % (nv + k + 1, nvt + k + 1))
    lines += ['usemtl film', 'f ' + ' '.join(parts)]
    io.open(p, 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
    print('%-26s film 面已加（z=%.4f → +0.0015，面积 %.2f）' % (mid, bestPts[0][2], bestA))

# ---------- ③ langan_s alpha（只改 alpha，RGB 保持源包原件） ----------
SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'
sarr = np.asarray(Image.open(SRC + r'\langanb\langan_s.png').convert('RGBA')).astype(np.uint8).copy()
base = np.asarray(Image.open(os.path.join(T, 'langan.png')).convert('RGBA')).astype(int)
yel = (base[..., 0] > 100) & (base[..., 1] > 80) & (base[..., 2] < 80) & (base[..., 3] > 20)
sarr[..., 3] = 255
sarr[yel, 3] = 254
Image.fromarray(sarr, 'RGBA').save(os.path.join(T, 'langan_s.png'))
print('langan_s.png: RGB 源包原件，alpha 255（仅黄灯 %d px=254）' % int(yel.sum()))
