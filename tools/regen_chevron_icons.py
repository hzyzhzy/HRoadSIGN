# -*- coding: utf-8 -*-
"""① 箭头贴图改成「很多小反光格」拼成的反光膜效果；② 用新箭头贴图重建 7 个诱导标图标。"""
import os, math
import numpy as np
from PIL import Image, ImageDraw

T = r'src\main\resources\assets\lupai\textures\decor'
D = r'src\main\resources\assets\lupai\models\decor'
ITEM = r'src\main\resources\assets\lupai\textures\item'

GREEN = (6, 105, 55)
GOLD = (174, 141, 0)


def make_arrow(name, bg, fg):
    W = 64
    # 先画底（背景 + 三重箭头），再叠加反光小格
    im = Image.new('RGBA', (W, W), bg + (255,))
    d = ImageDraw.Draw(im)
    w = 7
    for x in (4, 21, 38):
        if name.startswith('arrow_right'):
            pts = [(x, 8), (x + 14, 32), (x, 56)]
        else:
            pts = [(x + 14, 8), (x, 32), (x + 14, 56)]
        d.line(pts, fill=fg + (255,), width=w, joint='curve')
    arr = np.asarray(im).astype(np.float32)
    # 反光格：每格 4px，亮度在 ±8% 间抖动，并略带方向（菱形/矩形反光片感觉）
    rng = np.random.RandomState(hash(name) & 0xFFFF)
    cell = 4
    for gy in range(0, W, cell):
        for gx in range(0, W, cell):
            k = 1.0 + (rng.rand() - 0.5) * 0.16
            # 沿对角方向的轻微渐变，像反光膜在不同角度反光
            k += 0.04 * math.sin((gx + gy) * 0.35)
            arr[gy:gy + cell, gx:gx + cell, :3] *= k
    arr[..., :3] = np.clip(arr[..., :3], 0, 255)
    out = Image.fromarray(arr.astype(np.uint8), 'RGBA')
    out.save(os.path.join(T, name + '.png'))
    print('arrow mosaic', name)


make_arrow('arrow_right_green', GREEN, (245, 245, 245))
make_arrow('arrow_left_green', GREEN, (245, 245, 245))
make_arrow('arrow_right_gold', GOLD, (20, 20, 20))
make_arrow('arrow_left_gold', GOLD, (20, 20, 20))

ARROW = {
    'chevron_bent_left': 'arrow_left_green',
    'chevron_bent_right': 'arrow_right_green',
    'chevron_straight_right': 'arrow_right_green',
    'chevron_straight_left': 'arrow_left_green',
    'chevron_bent_right_rev': 'arrow_right_green',
    'chevron_straight_left_s': 'arrow_left_gold',
    'chevron_straight_right_s': 'arrow_right_gold',
}
MAIN_TEX = {
    'chevron_bent_left': 'lupai1', 'chevron_bent_right': 'lupai1',
    'chevron_straight_right': 'lupai1', 'chevron_straight_left': 'lupai1',
    'chevron_bent_right_rev': 'lupai1', 'chevron_straight_left_s': 'lupai2',
    'chevron_straight_right_s': 'lupai2',
}


def parse_obj(path):
    V = []; VT = []; faces = []; cur = 'none'
    for line in open(path, encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('v '):
            a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
        elif ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
        elif ls.startswith('usemtl'):
            cur = ls.split()[1]
        elif ls.startswith('f '):
            ids = []
            for t in ls.split()[1:]:
                p = t.split('/')
                ids.append((int(p[0]) - 1, int(p[1]) - 1 if len(p) > 1 and p[1] else -1))
            faces.append((cur, ids))
    return V, VT, faces


def avg_color(tex, u0, v0, u1, v1):
    w, h = tex.size
    x0, x1 = sorted((max(0, min(w - 1, int(u0 * w))), max(0, min(w - 1, int(u1 * w)))))
    y0, y1 = sorted((max(0, min(h - 1, int(v0 * h))), max(0, min(h - 1, int(v1 * h)))))
    r = g = b = n = 0
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            px = tex.getpixel((x, y))
            if px[3] > 10:
                r += px[0]; g += px[1]; b += px[2]; n += 1
    return (r // n, g // n, b // n) if n else (150, 150, 150)


def make_icon(mid):
    V, VT, faces = parse_obj(os.path.join(D, mid + '.obj'))
    texs = {
        'main': Image.open(os.path.join(T, MAIN_TEX[mid] + '.png')).convert('RGBA'),
        'arrow': Image.open(os.path.join(T, ARROW[mid] + '.png')).convert('RGBA'),
    }
    yaw = math.radians(35); pitch = math.radians(22)
    cy, sy = math.cos(yaw), math.sin(yaw)
    cp, sp = math.cos(pitch), math.sin(pitch)

    def proj(p):
        x, y, z = p
        xr = x * cy - z * sy; zr = x * sy + z * cy
        yr = y * cp - zr * sp; zr2 = y * sp + zr * cp
        return (xr, yr, zr2)

    xs = [p[0] for p in V]; ys = [p[1] for p in V]; zs = [p[2] for p in V]
    cx0 = (min(xs) + max(xs)) / 2; cy0 = (min(ys) + max(ys)) / 2; cz0 = (min(zs) + max(zs)) / 2
    span = max(max(xs) - min(xs), max(ys) - min(ys), max(zs) - min(zs)) or 1.0
    Vn = [((x - cx0) / span, (y - cy0) / span, (z - cz0) / span) for x, y, z in V]
    P2 = [proj(p) for p in Vn]
    px = [p[0] for p in P2]; py = [p[1] for p in P2]
    minp, maxp = min(px), max(px); minq, maxq = min(py), max(py)
    sc = 30.0 / max(maxp - minp, maxq - minq, 1e-6)
    W = H = 32
    offx = (W - (maxp - minp) * sc) / 2
    offy = (H - (maxq - minq) * sc) / 2

    def to_screen(p2):
        return (offx + (p2[0] - minp) * sc, H - (offy + (p2[1] - minq) * sc) - 1)

    lx, ly, lz = 0.35, 0.85, 0.4
    ll = math.sqrt(lx * lx + ly * ly + lz * lz); lx /= ll; ly /= ll; lz /= ll
    draw_faces = []
    for mat, f in faces:
        if any(i < 0 for _, i in f): continue
        pts3 = [Vn[v] for v, _ in f]
        a, b, c = pts3[0], pts3[1], pts3[2]
        ux, uy, uz = b[0] - a[0], b[1] - a[1], b[2] - a[2]
        vx, vy, vz = c[0] - a[0], c[1] - a[1], c[2] - a[2]
        nx, ny, nz = uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx
        nl = math.sqrt(nx * nx + ny * ny + nz * nz) or 1e-9
        nx /= nl; ny /= nl; nz /= nl
        if ny < 0: nx, ny, nz = -nx, -ny, -nz
        sh = 0.45 + 0.55 * abs(nx * lx + ny * ly + nz * lz)
        tex = texs['arrow'] if mat == 'arrow' else texs['main']
        uvs = [VT[i] for _, i in f]
        u0 = min(u for u, v in uvs); u1 = max(u for u, v in uvs)
        v0 = min(v for u, v in uvs); v1 = max(v for u, v in uvs)
        col = avg_color(tex, u0, v0, u1, v1)
        col = tuple(min(255, int(cc * sh)) for cc in col)
        pts = [to_screen(P2[v]) for v, _ in f]
        depth = sum(P2[v][2] for v, _ in f) / len(f)
        draw_faces.append((depth, pts, col))

    draw_faces.sort(key=lambda t: t[0])
    img = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for depth, pts, col in draw_faces:
        d.polygon(pts, fill=(col[0], col[1], col[2], 255))
    # 物品/方块 id 仍以 _s 结尾，但物品贴图文件名不能以 _s/_n 结尾：
    # Oculus/Iris 会把“去掉 _s 后同名 base 存在”的贴图当作 specular PBR 贴图，
    # 从物品图集里剔除（结果就是紫黑 missing texture）。这里只改图标输出名。
    ICON_NAME = {
        'chevron_straight_left_s': 'chevron_straight_left_short',
        'chevron_straight_right_s': 'chevron_straight_right_short',
    }
    img.save(os.path.join(ITEM, ICON_NAME.get(mid, mid) + '.png'))
    print('icon', mid)


for mid in ARROW:
    make_icon(mid)
print('done')
