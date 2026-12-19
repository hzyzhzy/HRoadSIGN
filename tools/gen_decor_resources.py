# -*- coding: utf-8 -*-
"""为 15 个装饰方块（14 个护栏/标线 + 路灯）生成：
  - blockstates/<id>.json
  - models/block/decor/<id>.json  （仅粒子贴图；世界中的模型由 BER 画）
  - models/item/<id>.json
  - textures/item/<id>.png        （用 OBJ 简易正交投影光栅成 32×32 图标）
"""
import os, json, math
from PIL import Image, ImageDraw

ROOT = r'src\main\resources\assets\lupai'
MODEL_DIR = os.path.join(ROOT, 'models', 'decor')
TEX_DIR = os.path.join(ROOT, 'textures', 'decor')

# id -> (tex name, )
ITEMS = [
    ('delineator_post', 'texture3'),
    ('fishbone_line_a', 'texture1'),
    ('fishbone_line_b', 'texture1'),
    ('guardrail_double_wave', 'langan'),
    ('guardrail_triple_wave', 'langan'),
    ('highway_median', 'langan'),
    ('divider_barrier_1', 'langan2'),
    ('divider_barrier_2', 'langan5'),
    ('divider_barrier_3', 'langan6'),
    ('guardrail_concrete_side', 'langan3'),
    ('guardrail_concrete_center', 'langan3'),
    ('guardrail_bridge_1', 'langan10'),
    ('guardrail_bridge_2', 'langan11'),
    ('divider_barrier_miku', 'langan7'),
    ('street_lamp', 'ludeng1'),
    ('chevron_bent_left', 'lupai1'),
    ('chevron_bent_right', 'lupai1'),
    ('chevron_straight_right', 'lupai1'),
    ('chevron_straight_left', 'lupai1'),
    ('chevron_bent_right_rev', 'lupai1'),
    ('chevron_straight_left_s', 'lupai2'),
    ('chevron_straight_right_s', 'lupai2'),
]

os.makedirs(os.path.join(ROOT, 'blockstates'), exist_ok=True)
os.makedirs(os.path.join(ROOT, 'models', 'block', 'decor'), exist_ok=True)
os.makedirs(os.path.join(ROOT, 'textures', 'item'), exist_ok=True)


def parse_obj(path):
    V = []; VT = []; VN = []; faces = []
    for line in open(path, encoding='utf-8', errors='replace'):
        ls = line.strip()
        if ls.startswith('v '):
            a = ls.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
        elif ls.startswith('vt '):
            a = ls.split(); VT.append((float(a[1]), float(a[2])))
        elif ls.startswith('vn '):
            a = ls.split(); VN.append((float(a[1]), float(a[2]), float(a[3])))
        elif ls.startswith('f '):
            ids = []
            for t in ls.split()[1:]:
                p = t.split('/')
                vi = int(p[0]) - 1
                ti = int(p[1]) - 1 if len(p) > 1 and p[1] else -1
                ni = int(p[2]) - 1 if len(p) > 2 and p[2] else -1
                ids.append((vi, ti, ni))
            if len(ids) >= 3:
                faces.append(ids)
    return V, VT, VN, faces


def avg_color(tex, u0, v0, u1, v1):
    w, h = tex.size
    xs = sorted(set([min(w - 1, max(0, int(u0 * w))), min(w - 1, max(0, int(u1 * w))) ]))
    r = g = b = n = 0
    for y in range(max(0, int((1 - max(v0, v1)) * h)), min(h, int((1 - min(v0, v1)) * h)) + 1):
        for x in range(max(0, int(min(u0, u1) * w)), min(w, int(max(u0, u1) * w)) + 1):
            px = tex.getpixel((min(w - 1, x), min(h - 1, y)))
            if px[3] > 10:
                r += px[0]; g += px[1]; b += px[2]; n += 1
    if n == 0:
        return (150, 150, 150)
    return (r // n, g // n, b // n)


def make_icon(mid, texname):
    obj = os.path.join(MODEL_DIR, mid + '.obj')
    V, VT, VN, faces = parse_obj(obj)
    tex = Image.open(os.path.join(TEX_DIR, texname + '.png')).convert('RGBA')
    yaw = math.radians(35); pitch = math.radians(22)
    cy, sy = math.cos(yaw), math.sin(yaw)
    cp, sp = math.cos(pitch), math.sin(pitch)

    def proj(p):
        x, y, z = p
        xr = x * cy - z * sy
        zr = x * sy + z * cy
        yr = y * cp - zr * sp
        zr2 = y * sp + zr * cp
        return (xr, yr, zr2)

    # 归一化到 0..1 的模型，方便统一光照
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

    # 统一光照（模型空间）
    lx, ly, lz = 0.35, 0.85, 0.4
    ll = math.sqrt(lx * lx + ly * ly + lz * lz); lx /= ll; ly /= ll; lz /= ll

    draw_faces = []
    for f in faces:
        pts = [to_screen(P2[v[0]]) for v in f]
        # 法线：几何法线或 vn
        a = Vn[f[0][0]]; b = Vn[f[1][0]]; c = Vn[f[2][0]]
        ux, uy, uz = b[0] - a[0], b[1] - a[1], b[2] - a[2]
        vx, vy, vz = c[0] - a[0], c[1] - a[1], c[2] - a[2]
        nx, ny, nz = uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx
        nl = math.sqrt(nx * nx + ny * ny + nz * nz) or 1e-9
        nx /= nl; ny /= nl; nz /= nl
        if ny < 0: nx, ny, nz = -nx, -ny, -nz
        sh = 0.45 + 0.55 * abs(nx * lx + ny * ly + nz * lz)
        # uv 平均色
        uvs = [VT[v[1]] for v in f if v[1] >= 0 and v[1] < len(VT)]
        if uvs:
            u0 = min(u for u, _ in uvs); u1 = max(u for u, _ in uvs)
            v0 = min(v for _, v in uvs); v1 = max(v for _, v in uvs)
            col = avg_color(tex, u0, v0, u1, v1)
        else:
            col = (150, 150, 150)
        col = tuple(min(255, int(c * sh)) for c in col)
        depth = sum(P2[v[0]][2] for v in f) / len(f)
        draw_faces.append((depth, pts, col))

    draw_faces.sort(key=lambda t: t[0])
    img = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for depth, pts, col in draw_faces:
        d.polygon(pts, fill=(col[0], col[1], col[2], 255))
    out = os.path.join(ROOT, 'textures', 'item', mid + '.png')
    img.save(out)
    print('icon', mid, 'faces', len(faces))


for mid, tex in ITEMS:
    # blockstate
    bs = {'variants': {}}
    for facing in ('north', 'east', 'south', 'west'):
        bs['variants']['facing=' + facing] = {'model': 'lupai:block/decor/' + mid}
    json.dump(bs, open(os.path.join(ROOT, 'blockstates', mid + '.json'), 'w'), indent=2)
    # block model
    bm = {'textures': {'particle': 'lupai:decor/' + tex}}
    json.dump(bm, open(os.path.join(ROOT, 'models', 'block', 'decor', mid + '.json'), 'w'), indent=2)
    # item model
    im = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'lupai:item/' + mid}}
    json.dump(im, open(os.path.join(ROOT, 'models', 'item', mid + '.json'), 'w'), indent=2)
    make_icon(mid, tex)

print('resources done')
