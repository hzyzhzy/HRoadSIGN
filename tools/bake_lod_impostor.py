# -*- coding: utf-8 -*-
"""八面体 LOD impostor 投影烘焙工具（离线，纯 Python + PIL）。
输出到 src/main/resources/assets/lupai/textures/lod/：
  lod_big_base.png / lod_big_emit.png / lod_pole_base.png / lod_pole_emit.png
每张 = 4 列 × 2 行的 64×64 格 atlas，格 idx = (sx>0?1:0)|(sy>0?2:0)|(sz>0?4:0)，
方向 n=(sx,sy,sz)/√3（八面体的 8 个对角方向）。
与 Java 侧 OctaLod 共用的约定：
  视平面基：up=(0,1,0)，若 |n·up|>0.99 则 up=(0,0,1)；u=normalize(cross(up,n))；v=cross(n,u)。
  投影归一化：R = sqrt(hx^2+hy^2+hz^2)（八面体半轴），
    u01 = 0.5 + dot(P-C,u)/(2R)，v01 = 0.5 - dot(P-C,v)/(2R)，像素 = (u01*64, v01*64)。
  Java 顶点 UV 用视差校正(面内点沿视线投到包围球面再投影)；本工具输出的是正交投影贴图(128×128 格)。
  大牌实例原点 = 方块 (x+0.5, y, z+0.5)，模型局部坐标与 big.obj 一致；包围盒
    cx=-3.085 cy=4.52 hx=3.665 hy=6.02 hz=0.4232（含底座）。
  灯杆（len=3 通用组合）：cx=(0.58+xEnd)/2 xEnd=-(3+1.31)，cy=3.7 hy=5.2 hz=0.8，
    杆 ±0.42 x -1.5..8.9；横杆 x xEnd..0.58 y 8.3..8.7 z ±0.2；灯箱壳 3 个；灯珠 3 个/箱在 z=0.79。
"""
import os, math
import numpy as np
from PIL import Image, ImageDraw

P = r'C:\Users\hzy\mcstudio\HZY Road Signs'
OUT = os.path.join(P, r'src\main\resources\assets\lupai\textures\lod')
os.makedirs(OUT, exist_ok=True)
S = 128


def dir_list():
    out = []
    for idx in range(8):
        sx = 1 if (idx & 1) else -1
        sy = 1 if (idx & 2) else -1
        sz = 1 if (idx & 4) else -1
        out.append((sx, sy, sz))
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


def bake_big():
    cx, cy, hx, hy, hz = -3.085, 4.52, 3.665, 6.02, 0.4232
    R = math.sqrt(hx * hx + hy * hy + hz * hz)
    vs, fs = obj_faces(os.path.join(P, r'src\main\resources\assets\lupai\models\sign\big.obj'))
    d = np.array([cx, cy, 0.0])
    baseA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    emitA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    for idx, (sx, sy, sz) in enumerate(dir_list()):
        n, u, v = basis(sx, sy, sz)
        tri = []
        for (a, b, c) in fs:
            pa, pb, pc = vs[a] - d, vs[b] - d, vs[c] - d
            fn = np.cross(pb - pa, pc - pa); ln = np.linalg.norm(fn)
            if ln < 1e-9: continue
            fn /= ln
            ctr = (pa + pb + pc) / 3.0
            depth = float(np.dot(ctr, n))
            pts = [((0.5 + float(np.dot(q, u)) / (2 * R)) * S, (0.5 - float(np.dot(q, v)) / (2 * R)) * S) for q in (pa, pb, pc)]
            wy = float(ctr[1] + d[1])
            col = (40, 96, 190) if wy > 1.0 else (142, 145, 152)
            lum = 0.50 + 0.50 * abs(float(np.dot(fn, n)))
            if float(np.dot(fn, n)) < 0: lum *= 0.62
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
    cx = (0.58 + xEnd) / 2.0; hx = (0.58 - xEnd) / 2.0
    cy = (8.9 - 1.5) / 2.0; hy = (8.9 + 1.5) / 2.0; hz = 0.8
    R = math.sqrt(hx * hx + hy * hy + hz * hz)
    d = np.array([cx, cy, 0.0])
    boxes = [(-0.42, 0.42, -1.5, 8.9, -0.42, 0.42, (150, 152, 158)),
             (xEnd, 0.58, 8.3, 8.7, -0.2, 0.2, (150, 152, 158))]
    for i in range(length):
        ccx = -(1.5 + i)
        boxes.append((ccx - 0.35, ccx + 0.35, 7.95, 9.05, 0.2, 0.75, (54, 58, 68)))
    baseA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    emitA = Image.new('RGBA', (S * 4, S * 2), (0, 0, 0, 0))
    for idx, (sx, sy, sz) in enumerate(dir_list()):
        n, u, v = basis(sx, sy, sz)
        items = []
        for (x0, x1, y0, y1, z0, z1, col) in boxes:
            corners = [(x, y, z) for x in (x0, x1) for y in (y0, y1) for z in (z0, z1)]
            pts2 = [((0.5 + float(np.dot(np.array(c) - d, u)) / (2 * R)) * S,
                     (0.5 - float(np.dot(np.array(c) - d, v)) / (2 * R)) * S) for c in corners]
            hull = convex_hull(pts2)
            ctr = np.array([(x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2])
            depth = float(np.dot(ctr - d, n))
            items.append((depth, hull, col))
        items.sort(key=lambda t: t[0])
        im = Image.new('RGBA', (S, S), (0, 0, 0, 0)); dr = ImageDraw.Draw(im)
        for depth, hull, col in items:
            dr.polygon(hull, fill=col + (255,))
        baseA.paste(im, ((idx % 4) * S, (idx // 4) * S))
        # emit：灯珠（只在能看见灯箱正面的方向 sz>0 时画）
        if sz > 0:
            im2 = Image.new('RGBA', (S, S), (0, 0, 0, 0)); dr2 = ImageDraw.Draw(im2)
            for i in range(length):
                ccx = -(1.5 + i)
                for yy in (8.5 + 0.45, 8.5, 8.5 - 0.45):
                    q = np.array([ccx, yy, 0.79]) - d
                    px = (0.5 + float(np.dot(q, u)) / (2 * R)) * S
                    py = (0.5 - float(np.dot(q, v)) / (2 * R)) * S
                    rad = max(1.2, 0.14 * S / (2 * R))
                    dr2.ellipse([px - rad, py - rad, px + rad, py + rad], fill=(255, 246, 220, 255))
            emitA.paste(im2, ((idx % 6) * S, (idx // 4) * S) if False else ((idx % 4) * S, (idx // 4) * S))
    return baseA, emitA


if __name__ == '__main__':
    bb, be = bake_big()
    bb.save(os.path.join(OUT, 'lod_big_base.png')); be.save(os.path.join(OUT, 'lod_big_emit.png'))
    pb, pe = bake_pole()
    pb.save(os.path.join(OUT, 'lod_pole_base.png')); pe.save(os.path.join(OUT, 'lod_pole_emit.png'))
    print('saved 4 atlases to', OUT)
    # 预览：2×2 排列（每个 atlas 放大 2 倍）
    prev = Image.new('RGB', (2 * 512 + 12, 2 * 256 + 12), (60, 64, 72))
    for i, im in enumerate((bb, be, pb, pe)):
        im2 = im.resize((512, 256), Image.NEAREST)
        prev.paste(im2, ((i % 2) * 512 + 4, (i // 2) * 256 + 4), im2)
    prev.save(r'E:\Desktop\lod投影预览2.png')
    print('preview saved')
