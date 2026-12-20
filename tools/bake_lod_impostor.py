# -*- coding: utf-8 -*-
"""八面体 LOD impostor 投影烘焙（离线，纯 Python+PIL）。
每方向的正交投影按各自 bbox 紧贴缩放填满 128x128 格（留 4% 边距），输出 4 列×2 行 atlas（512×256 RGBA 透明底）：
  lod_big_base.png / lod_big_emit.png / lod_pole_base.png / lod_pole_emit.png
格序 idx = (sx>0?1:0)|(sy>0?2:0)|(sz>0?4:0)，方向 n=(sx,sy,sz)/√3。
视平面基（与 Java OctaLod 只用于确定“哪个方向”一致）：up=(0,1,0)，|n.y|>0.99 时 (0,0,1)；
  u=normalize(cross(up,n))；v=cross(n,u)。投影坐标 U=dot(X-C,u)、V=dot(X-C,v)；每方向按自己的 min/max 归一化到格内 [margin,1-margin]。
Java 侧 OctaLod 把每个可见三角面直接铺上该方向整格图（三角内 UV=(0,1),(1,1),(0.5,0)），不做视差、不选格。
模型：大牌 = models/sign/big.obj（蓝牌 + 灰杆/底座）；灯杆 = len=3 通用组合（手绘几何）：
  杆 ±0.42, y -1.5..8.9；横杆 x xEnd..0.58, y 8.3..8.7, z ±0.2；3 个灯箱壳；灯珠 3 个/箱在 z=0.79（emit）。
"""
import os, math
import numpy as np
from PIL import Image, ImageDraw

P = r'C:\Users\hzy\mcstudio\HZY Road Signs'
OUT = os.path.join(P, r'src\main\resources\assets\lupai\textures\lod')
os.makedirs(OUT, exist_ok=True)
S = 128
MARGIN = 0.04


def dir_list():
    out = []
    for idx in range(8):
        out.append((1 if (idx & 1) else -1, 1 if (idx & 2) else -1, 1 if (idx & 4) else -1))
    return out


def basis(sx, sy, sz):
    n = np.array([sx, sy, sz], float); n /= np.linalg.norm(n)
    up = np.array([0.0, 1.0, 0.0])
    if abs(n[1]) > 0.99: up = np.array([0.0, 0.0, 1.0])
    u = np.cross(up, n); u /= np.linalg.norm(u)
    v = np.cross(n, u)
    return n, u, v


def convex_hull(pts):
    pts = sorted(set((round(x, 3), round(y, 3)) for x, y in pts))
    if len(pts) <= 2: return pts
    def cr(o, a, b): return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
    lo = []
    for p in pts:
        while len(lo) >= 2 and cr(lo[-2], lo[-1], p) <= 0: lo.pop()
        lo.append(p)
    up = []
    for p in reversed(pts):
        while len(up) >= 2 and cr(up[-2], up[-1], p) <= 0: up.pop()
        up.append(p)
    return lo[:-1] + up[:-1]


def obj_faces(path):
    vs = []; fs = []
    for line in open(path, errors='ignore'):
        if line.startswith('v '):
            p = line.split(); vs.append((float(p[1]), float(p[2]), float(p[3])))
        elif line.startswith('f '):
            ids = [int(t.split('/')[0]) - 1 for t in line.split()[1:]]
            for i in range(1, len(ids) - 1): fs.append((ids[0], ids[i], ids[i + 1]))
    return np.array(vs, float), fs


def mapper(UV, S):
    """UV: list of (U,V) → 返回把 (U,V) 映射到格内像素的闭包（保留 4% 边距，V 向上→像素 y 向下）。"""
    U = UV[:, 0]; V = UV[:, 1]
    minU, maxU, minV, maxV = U.min(), U.max(), V.min(), V.max()
    du = max(1e-6, maxU - minU); dv = max(1e-6, maxV - minV)
    span = (1.0 - 2 * MARGIN) * S
    def f(u, v):
        px = MARGIN * S + (u - minU) / du * span
        py = MARGIN * S + (1.0 - (v - minV) / dv) * span
        return (float(px), float(py))
    return f


def bake_big():
    cx, cy = -3.085, 4.52
    vs, fs = obj_faces(os.path.join(P, r'src\main\resources\assets\lupai\models\sign\big.obj'))
    d = np.array([cx, cy, 0.0])
    baseA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    emitA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    for idx, (sx, sy, sz) in enumerate(dir_list()):
        n, u, v = basis(sx, sy, sz)
        rel = vs - d
        UV = np.stack([rel @ u, rel @ v], axis=1)
        mp = mapper(UV, S)
        tri = []
        for (a, b, c) in fs:
            pa, pb, pc = rel[a], rel[b], rel[c]
            fn = np.cross(pb - pa, pc - pa); ln = np.linalg.norm(fn)
            if ln < 1e-9: continue
            fn /= ln
            ctr = (pa + pb + pc) / 3.0
            depth = float(ctr @ n)
            pts = [mp(float(q @ u), float(q @ v)) for q in (pa, pb, pc)]
            wy = float(ctr[1] + d[1])
            col = (40, 96, 190) if wy > 1.0 else (142, 145, 152)
            lum = 0.55 + 0.45 * abs(float(fn @ n))
            if float(fn @ n) < 0: lum *= 0.65
            colr = tuple(int(max(0, min(255, cc * lum))) for cc in col) + (255,)
            tri.append((depth, pts, colr))
        tri.sort(key=lambda t: t[0])
        im = Image.new('RGBA', (S, S), (0, 0, 0, 0)); dr = ImageDraw.Draw(im)
        for depth, pts, colr in tri: dr.polygon(pts, fill=colr)
        baseA.paste(im, ((idx % 4) * S, (idx // 4) * S))
    return baseA, emitA


def bake_pole():
    length = 3
    xEnd = -(length + 1.31)
    cx = (0.58 + xEnd) / 2.0; cy = (8.9 - 1.5) / 2.0
    d = np.array([cx, cy, 0.0])
    boxes = [(-0.42, 0.42, -1.5, 8.9, -0.42, 0.42, (150, 152, 158)),
             (xEnd, 0.58, 8.3, 8.7, -0.2, 0.2, (150, 152, 158))]
    for i in range(length):
        ccx = -(1.5 + i)
        boxes.append((ccx - 0.35, ccx + 0.35, 7.95, 9.05, 0.2, 0.75, (54, 58, 68)))
    allcorners = np.array([(x, y, z) for (x0, x1, y0, y1, z0, z1, _) in boxes
                           for x in (x0, x1) for y in (y0, y1) for z in (z0, z1)]) - d
    baseA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    emitA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    for idx, (sx, sy, sz) in enumerate(dir_list()):
        n, u, v = basis(sx, sy, sz)
        UV = np.stack([allcorners @ u, allcorners @ v], axis=1)
        mp = mapper(UV, S)
        items = []
        for (x0, x1, y0, y1, z0, z1, col) in boxes:
            corners = [(x, y, z) for x in (x0, x1) for y in (y0, y1) for z in (z0, z1)]
            hull = convex_hull([mp(float((np.array(c) - d) @ u), float((np.array(c) - d) @ v)) for c in corners])
            ctr = np.array([(x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2]) - d
            items.append((float(ctr @ n), hull, col))
        items.sort(key=lambda t: t[0])
        im = Image.new('RGBA', (S, S), (0, 0, 0, 0)); dr = ImageDraw.Draw(im)
        for depth, hull, col in items: dr.polygon(hull, fill=col + (255,))
        baseA.paste(im, ((idx % 4) * S, (idx // 4) * S))
        if sz > 0:   # 灯珠只在能看见灯箱正面的方向
            im2 = Image.new('RGBA', (S, S), (0, 0, 0, 0)); dr2 = ImageDraw.Draw(im2)
            for i in range(length):
                ccx = -(1.5 + i)
                for yy in (8.5 + 0.45, 8.5, 8.5 - 0.45):
                    q = np.array([ccx, yy, 0.79]) - d
                    px, py = mp(float(q @ u), float(q @ v))
                    rad = max(2.0, 0.14 * S / 2.6)
                    dr2.ellipse([px - rad, py - rad, px + rad, py + rad], fill=(255, 246, 220, 255))
            emitA.paste(im2, ((idx % 4) * S, (idx // 4) * S))
    return baseA, emitA


if __name__ == '__main__':
    bb, be = bake_big(); bb.save(os.path.join(OUT, 'lod_big_base.png')); be.save(os.path.join(OUT, 'lod_big_emit.png'))
    pb, pe = bake_pole(); pb.save(os.path.join(OUT, 'lod_pole_base.png')); pe.save(os.path.join(OUT, 'lod_pole_emit.png'))
    print('saved 4 atlases', S, 'px cells ->', OUT)
    prev = Image.new('RGB', (2 * 512 + 12, 2 * 256 + 12), (60, 64, 72))
    for i, im in enumerate((bb, be, pb, pe)):
        im2 = im.resize((512, 256), Image.NEAREST)
        prev.paste(im2, ((i % 2) * 512 + 4, (i // 2) * 256 + 4), im2)
    prev.save(r'E:\Desktop\lod投影预览2.png')
    print('preview -> lod投影预览2.png')
