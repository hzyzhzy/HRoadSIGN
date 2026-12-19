# -*- coding: utf-8 -*-
"""发光道钉（road_stud）：OBJ + 贴图（+_n/_s/_e）+ blockstate/json/图标。
   - 钉体：梯形金属座（下大上小的八角/矩形台），材质 m_body
   - 透镜：前后两面各一块矩形琥珀反光面（材质 m_lens），贴图复用 langan.png 的金色菱格灯面（放大裁切 + 提亮）"""
import os, json
import numpy as np
from PIL import Image, ImageDraw

M = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'
ROOT = r'src\main\resources\assets\lupai'

# ---------- 贴图 ----------
# 灯面：从 langan.png 裁金色菱形灯区（x22..31, y45..59）放大到 64x64 并提亮为琥珀
src = Image.open(os.path.join(T, 'langan.png')).convert('RGBA')
crop = src.crop((21, 44, 32, 61)).resize((64, 64), Image.NEAREST)
a = np.asarray(crop).astype(np.float32)
# 透明处填成暗琥珀
rgb = a[..., :3].copy()
opaque = a[..., 3] > 20
rgb[~opaque] = (120, 70, 10)
rgb[opaque] = np.clip(rgb[opaque] * 1.15 + 20, 0, 255)
lens = np.zeros((64, 64, 4), np.uint8)
lens[..., :3] = rgb.astype(np.uint8)
lens[..., 3] = 255
# 叠加细小蜂窝微结构（规则六角/方格点阵）提亮
yy, xx = np.mgrid[0:64, 0:64]
grid = ((xx % 4 == 1) & (yy % 4 == 1))
lens[grid, :3] = np.clip(lens[grid, :3].astype(int) + 45, 0, 255).astype(np.uint8)
Image.fromarray(lens, 'RGBA').save(os.path.join(T, 'road_stud_lens.png'))
# 自发光贴图：与灯面同色（亮琥珀）
e = lens.copy()
e[..., :3] = np.clip(e[..., :3].astype(int) + np.array([20, 15, 5]), 0, 255).astype(np.uint8)
Image.fromarray(e, 'RGBA').save(os.path.join(T, 'road_stud_lens_e.png'))
# 灯面正常+法线+PBR
nrm = np.zeros((64, 64, 4), np.uint8)
cx = (xx % 4) / 4.0 - 0.5; cy = (yy % 4) / 4.0 - 0.5
sgn = np.where(((xx // 4 + yy // 4) % 2) == 0, 1.0, -1.0)
nx = cx * 0.45 * sgn; ny = cy * 0.45 * sgn
nz = np.sqrt(np.clip(1 - nx * nx - ny * ny, 0.05, 1))
nrm[..., 0] = np.clip((nx * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
nrm[..., 1] = np.clip((ny * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
nrm[..., 2] = np.clip((nz * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
nrm[..., 3] = 255
Image.fromarray(nrm, 'RGBA').save(os.path.join(T, 'road_stud_lens_n.png'))
sp = np.zeros((64, 64, 4), np.uint8)
sp[..., 0] = 170; sp[..., 1] = 90; sp[..., 2] = 0; sp[..., 3] = 255
Image.fromarray(sp, 'RGBA').save(os.path.join(T, 'road_stud_lens_s.png'))

# 钉体金属：灰金属底 + 划痕点
body = Image.new('RGBA', (64, 64), (140, 142, 146, 255))
d = ImageDraw.Draw(body)
rng = np.random.RandomState(5)
for _ in range(140):
    x = rng.randint(0, 64); y = rng.randint(0, 64)
    c = int(rng.randint(110, 175))
    d.point((x, y), fill=(c, c, c + 3, 255))
d.rectangle([0, 0, 63, 63], outline=(105, 107, 112, 255))
body.save(os.path.join(T, 'road_stud_body.png'))
bn = np.zeros((64, 64, 4), np.uint8); bn[..., 0] = 128; bn[..., 1] = 128; bn[..., 2] = 255; bn[..., 3] = 255
Image.fromarray(bn, 'RGBA').save(os.path.join(T, 'road_stud_body_n.png'))
bs = np.zeros((64, 64, 4), np.uint8); bs[..., 0] = 120; bs[..., 1] = 160; bs[..., 2] = 0; bs[..., 3] = 255
Image.fromarray(bs, 'RGBA').save(os.path.join(T, 'road_stud_body_s.png'))
print('road_stud textures written')

# ---------- OBJ ----------
lines = ['# road stud', 'mtllib road_stud.mtl', 'o road_stud']
V = []; VT = []; N = []
faces = []

def vtx(x, y, z):
    V.append((x, y, z)); return len(V)

def uv(u, v):
    VT.append((u, v)); return len(VT)

def vn(n):
    N.append(tuple(n)); return len(N)

def quad(ids, uvs, normal, mat):
    ni = vn(normal)
    toks = []
    for vi, (u, v) in zip(ids, uvs):
        ti = uv(u, v)
        toks.append('%d/%d/%d' % (vi, ti, ni))
    faces.append((mat, 'f ' + ' '.join(toks)))

# 钉体：下矩形 ±0.30, y=0；上矩形 ±0.24, y=0.085（梯形台）
b = [vtx(-0.09375, 0, -0.09375), vtx(0.09375, 0, -0.09375), vtx(0.09375, 0, 0.09375), vtx(-0.09375, 0, 0.09375)]
t = [vtx(-0.068, 0.0625, -0.068), vtx(0.068, 0.0625, -0.068), vtx(0.068, 0.0625, 0.068), vtx(-0.068, 0.0625, 0.068)]
G = [(0.5, 0.5), (0.52, 0.5), (0.52, 0.52), (0.5, 0.52)]
# 顶面
quad([t[3], t[2], t[1], t[0]], [(0.2, 0.2), (0.8, 0.2), (0.8, 0.8), (0.2, 0.8)], (0, 1, 0), 'm_body')
# 四个侧面（斜面）
quad([b[0], b[1], t[1], t[0]], [(0.1, 0.1), (0.5, 0.1), (0.45, 0.6), (0.15, 0.6)], (0, 0.7, -0.7), 'm_body')
quad([b[1], b[2], t[2], t[1]], [(0.1, 0.1), (0.5, 0.1), (0.45, 0.6), (0.15, 0.6)], (0.7, 0.7, 0), 'm_body')
quad([b[2], b[3], t[3], t[2]], [(0.1, 0.1), (0.5, 0.1), (0.45, 0.6), (0.15, 0.6)], (0, 0.7, 0.7), 'm_body')
quad([b[3], b[0], t[0], t[3]], [(0.1, 0.1), (0.5, 0.1), (0.45, 0.6), (0.15, 0.6)], (-0.7, 0.7, 0), 'm_body')
# 底面（不需要，可省）— 略

# 透镜：前后斜面上贴一块矩形琥珀反光面（稍微浮出斜面 0.003）
def slope_quad(zsign):
    # 斜面：从 y=0.015 到 y=0.070，x ±0.17；z 随 y 线性（底 0.30 → 顶 0.24）
    ys = [0.010, 0.052]
    xs = [-0.055, 0.055]
    def zof(y):
        return zsign * (0.09375 - (0.09375 - 0.068) * (y / 0.0625) + 0.0025)
    p = []
    for y, x in [(ys[0], xs[0]), (ys[0], xs[1]), (ys[1], xs[1]), (ys[1], xs[0])]:
        p.append(vtx(x, y, zof(y)))
    nz = -zsign * 0.7; ny = 0.7
    if zsign > 0: n = (0, ny, nz)
    else: n = (0, ny, -nz)
    return p, n

for zsign in (1, -1):
    p, n = slope_quad(zsign)
    if zsign > 0:
        quad(p, [(0, 1), (1, 1), (1, 0), (0, 0)], n, 'm_lens')
    else:
        quad([p[1], p[0], p[3], p[2]], [(0, 1), (1, 1), (1, 0), (0, 0)], n, 'm_lens')

for v in V:
    lines.append('v %.5f %.5f %.5f' % v)
for u, v in VT:
    lines.append('vt %.5f %.5f' % (u, v))
for n in N:
    lines.append('vn %.5f %.5f %.5f' % n)
cur = None
for mat, f in faces:
    if mat != cur:
        lines.append('usemtl ' + mat); cur = mat
    lines.append(f)
open(os.path.join(M, 'road_stud.obj'), 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
print('road_stud.obj written', len(V), 'verts', len(faces), 'faces')

# ---------- blockstate / block model / item model / 图标 ----------
bs_json = {'variants': {'facing=' + f: {'model': 'lupai:block/decor/road_stud'} for f in ('north', 'east', 'south', 'west')}}
json.dump(bs_json, open(os.path.join(ROOT, 'blockstates', 'road_stud.json'), 'w'), indent=2)
json.dump({'textures': {'particle': 'lupai:decor/road_stud_body'}}, open(os.path.join(ROOT, 'models', 'block', 'decor', 'road_stud.json'), 'w'), indent=2)
json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'lupai:item/road_stud'}},
          open(os.path.join(ROOT, 'models', 'item', 'road_stud.json'), 'w'), indent=2)

# 图标：32x32 手绘 — 梯形金属底座 + 中间琥珀反光条（正视图）
icon = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
di = ImageDraw.Draw(icon)
di.polygon([(4, 21), (28, 21), (25, 13), (7, 13)], fill=(150, 152, 158, 255))
di.polygon([(7, 13), (25, 13), (23, 10), (9, 10)], fill=(180, 182, 188, 255))
di.rectangle([8, 15, 24, 19], fill=(232, 150, 20, 255))
for xx_ in range(9, 24, 2):
    di.point((xx_, 17), fill=(255, 215, 90, 255))
icon.save(os.path.join(ROOT, 'textures', 'item', 'road_stud.png'))
print('resources done')
