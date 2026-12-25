"""从模组的细模 OBJ/JSON 与实际贴图软件烘焙 32px 远景图集，不手绘任何图案。"""
from pathlib import Path
import json
import math
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/lupai'
OUT = ASSETS / 'textures/lod'
S = 32
SS = 4
PAD = 1
TEX = {}


def texture(name):
    if name not in TEX:
        im = Image.open(ASSETS / 'textures' / name).convert('RGBA')
        TEX[name] = np.asarray(im, dtype=np.uint8)
    return TEX[name]


def average_rgb(name):
    a = texture(name).reshape(-1, 4)
    m = a[:, 3] > 32
    if not m.any():
        return np.array([140, 140, 140], dtype=np.float32)
    return a[m, :3].mean(axis=0)


def parse_face(tok, nv, nt, nv_out, nt_out):
    parts = tok.split('/')
    vi = int(parts[0])
    vi = vi - 1 if vi > 0 else nv + vi
    ti = -1
    if len(parts) > 1 and parts[1]:
        ti = int(parts[1])
        ti = ti - 1 if ti > 0 else nt + ti
    return vi, ti


def rotate_model(tris, rotate90):
    if not rotate90:
        return tris
    out = []
    for p, t, tex in tris:
        q = np.array(p, dtype=np.float32)
        q = np.stack([q[:, 2], q[:, 1], -q[:, 0]], axis=1)
        out.append((q, t, tex))
    return out


def load_obj(rel, default_tex=None, mats=None, solid=False, rotate90=False):
    path = ASSETS / 'models' / rel
    pos, uv, faces = [], [], []
    curmat = ''
    for line in path.read_text(encoding='utf8', errors='ignore').splitlines():
        a = line.split()
        if not a:
            continue
        if a[0] == 'v' and len(a) >= 4:
            pos.append((float(a[1]), float(a[2]), float(a[3])))
        elif a[0] == 'vt' and len(a) >= 3:
            uv.append((float(a[1]), float(a[2])))
        elif a[0] == 'usemtl':
            curmat = a[1] if len(a) > 1 else ''
        elif a[0] == 'f' and len(a) >= 4:
            idx = [parse_face(x, len(pos), len(uv), 0, 0) for x in a[1:]]
            for i in range(1, len(idx) - 1):
                faces.append((curmat, idx[0], idx[i], idx[i + 1]))
    tris = []
    for mat, a, b, c in faces:
        pts = [pos[x[0]] for x in (a, b, c)]
        if any(x[1] < 0 or x[1] >= len(uv) for x in (a, b, c)):
            t = None
        else:
            t = np.array([uv[x[1]] for x in (a, b, c)], dtype=np.float32)
        tex = None if solid else (mats or {}).get(mat, default_tex)
        if tex is not None and not solid:
            tex = texture(tex)
        else:
            tex = np.array(average_rgb(default_tex), dtype=np.float32)
        tris.append((np.array(pts, dtype=np.float32), t, tex))
    return rotate_model(tris, rotate90)


def load_json_elems(rel, names, color_tex):
    d = json.loads((ASSETS / 'models' / rel).read_text(encoding='utf8'))
    tris = []
    col = average_rgb(color_tex)
    for e in d['elements']:
        if e.get('name') not in names:
            continue
        v = np.array(e['v'], dtype=np.float32).reshape(-1, 3)
        for face in e['f']:
            idx = list(face)
            for i in range(1, len(idx) - 1):
                pts = v[[idx[0], idx[i], idx[i + 1]]]
                tris.append((pts, None, col))
    return tris


def raster_view(tris, view, radius, ymin, ymax):
    th = math.radians(view * 45.0)
    sin, cos = math.sin(th), math.cos(th)
    P = S * SS
    img = np.zeros((P, P, 4), dtype=np.uint8)
    zbuf = np.full((P, P), -1e9, dtype=np.float32)
    span = max(1e-6, ymax - ymin)
    for pts, uvt, tex in tris:
        px = pts[:, 0] * cos - pts[:, 2] * sin
        depth = pts[:, 0] * sin + pts[:, 2] * cos
        sx = PAD * SS + (px / max(radius, 1e-6) * 0.5 + 0.5) * (P - 1 - 2 * PAD * SS)
        sy = PAD * SS + ((ymax - pts[:, 1]) / span) * (P - 1 - 2 * PAD * SS)
        x0 = max(0, int(math.floor(sx.min()))); x1 = min(P - 1, int(math.ceil(sx.max())))
        y0 = max(0, int(math.floor(sy.min()))); y1 = min(P - 1, int(math.ceil(sy.max())))
        if x1 < x0 or y1 < y0:
            continue
        den = (sy[1] - sy[2]) * (sx[0] - sx[2]) + (sx[2] - sx[1]) * (sy[0] - sy[2])
        if abs(den) < 1e-6:
            continue
        yy, xx = np.mgrid[y0:y1 + 1, x0:x1 + 1].astype(np.float32)
        w0 = ((sy[1] - sy[2]) * (xx - sx[2]) + (sx[2] - sx[1]) * (yy - sy[2])) / den
        w1 = ((sy[2] - sy[0]) * (xx - sx[2]) + (sx[0] - sx[2]) * (yy - sy[2])) / den
        w2 = 1.0 - w0 - w1
        inside = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
        if not inside.any():
            continue
        z = w0 * depth[0] + w1 * depth[1] + w2 * depth[2]
        subz = zbuf[y0:y1 + 1, x0:x1 + 1]
        mask = inside & (z > subz)
        if not mask.any():
            continue
        if uvt is None or tex.ndim == 1:
            col = np.broadcast_to(tex[:3], (y1 - y0 + 1, x1 - x0 + 1, 3)).astype(np.float32).copy()
            a = np.full((y1 - y0 + 1, x1 - x0 + 1), 255, dtype=np.uint8)
        else:
            u = w0 * uvt[0, 0] + w1 * uvt[1, 0] + w2 * uvt[2, 0]
            v = w0 * uvt[0, 1] + w1 * uvt[1, 1] + w2 * uvt[2, 1]
            h, w = tex.shape[:2]
            u = np.clip(u, 0.0, 1.0); v = np.clip(v, 0.0, 1.0)
            tx = np.minimum((u * w).astype(np.int32), w - 1)
            # 本模组的 Blockbench OBJ 贴图坐标顶行为 0，与游戏内提交一致。
            ty = np.minimum((v * h).astype(np.int32), h - 1)
            smp = tex[ty, tx]
            col = smp[..., :3].astype(np.float32)
            a = smp[..., 3]
            mask &= a > 32
            if not mask.any():
                continue
        # 画纯色模型时加一点法线明暗，贴图模型保持原色。
        if uvt is None or tex.ndim == 1:
            n = np.cross(pts[1] - pts[0], pts[2] - pts[0])
            nl = float(np.linalg.norm(n)) or 1.0
            light = np.array([-0.35, 0.8, 0.45], dtype=np.float32); light /= np.linalg.norm(light)
            shade = 0.62 + 0.38 * abs(float(np.dot(n / nl, light)))
            col = np.clip(col * shade, 0, 255)
        subz[mask] = z[mask]
        subimg = img[y0:y1 + 1, x0:x1 + 1]
        subimg[mask, :3] = col[mask].astype(np.uint8)
        subimg[mask, 3] = 255
    # 超采样后缩小到 32px；按覆盖率保留细梁/细柱，避免直接低分辨率采样丢件。
    a = img.astype(np.float32)
    b = a.reshape(S, SS, S, SS, 4)
    al = b[..., 3] / 255.0
    cov = al.mean(axis=(1, 3))
    rgb = (b[..., :3] * al[..., None]).sum(axis=(1, 3)) / np.maximum(al.sum(axis=(1, 3)), 1e-6)[..., None]
    out = np.zeros((S, S, 4), dtype=np.uint8)
    out[..., :3] = np.clip(rgb, 0, 255).astype(np.uint8)
    out[..., 3] = np.clip(cov * 255 * 3, 0, 255).astype(np.uint8)
    out[cov < 0.06, 3] = 0
    return Image.fromarray(out, 'RGBA')


def tri_is_green(tri):
    _, uvt, tex = tri
    if uvt is None or tex.ndim == 1:
        return False
    h, w = tex.shape[:2]
    u = float(np.clip(uvt[:, 0].mean(), 0, 1)); v = float(np.clip(uvt[:, 1].mean(), 0, 1))
    r, g, b, a = tex[min(int(v * h), h - 1), min(int(u * w), w - 1)]
    return a > 32 and int(g) > int(r) + 8


def median_tris():
    # 下半：细模灰色波形护栏（压缩到模型下半高度）；上半：从细模取绿色防眩板真实板叶，
    # 沿长度排布展示，不画横梁、不混入灰色。
    grey = []
    for tri in load_obj('decor/highway_median.obj', 'decor/langan.png', rotate90=True):
        if tri_is_green(tri):
            continue
        pts, uvt, tex = tri
        if pts[:, 1].max() > 1.51:
            continue
        q = pts.copy(); q[:, 1] *= (1.25 / 1.4969)
        grey.append((q, uvt, tex))
    blades = [t for t in load_obj('decor/highway_median.obj', 'decor/langan.png')
              if tri_is_green(t) and t[0][:, 2].mean() < -0.9]
    out = list(grey)
    for dx in (-1.35, -0.9, -0.45, 0.0, 0.45, 0.9, 1.35):
        for pts, uvt, tex in blades:
            q = pts.copy()
            q[:, 0] += dx
            q[:, 1] = 1.25 + (q[:, 1] - 1.5) * 1.25
            out.append((q, uvt, tex))
    return out


def baked_tiles(tris, radius=None, ymin=None, ymax=None):
    raw = np.concatenate([t[0] for t in tris], axis=0)
    cx = (float(raw[:, 0].min()) + float(raw[:, 0].max())) * 0.5
    cz = (float(raw[:, 2].min()) + float(raw[:, 2].max())) * 0.5
    centred = []
    for pts, uvt, tex in tris:
        q = pts.copy(); q[:, 0] -= cx; q[:, 2] -= cz
        centred.append((q, uvt, tex))
    tris = centred
    allp = np.concatenate([t[0] for t in tris], axis=0)
    if radius is None:
        radius = float(np.sqrt(allp[:, 0] ** 2 + allp[:, 2] ** 2).max())
    if ymin is None:
        ymin = float(allp[:, 1].min())
    if ymax is None:
        ymax = float(allp[:, 1].max())
    return [raster_view(tris, v, radius, ymin, ymax) for v in range(8)]


def direct_texture(name, emissive=False):
    a = texture(name).copy()
    if emissive:
        lum = (0.299 * a[..., 0] + 0.587 * a[..., 1] + 0.114 * a[..., 2])
        alpha = np.where(lum > 24, np.clip(lum * 1.6, 0, 255), 0).astype(np.uint8)
        out = np.zeros_like(a); out[..., :3] = 255; out[..., 3] = alpha
        a = out
    return [Image.fromarray(a, 'RGBA').resize((S, S), Image.Resampling.LANCZOS) for _ in range(8)]






def gray_tile(im):
    """去色（保留 alpha），供 OctaLod 的 rgb tint 上色。"""
    a = np.asarray(im).copy()
    lum = (0.299 * a[..., 0] + 0.587 * a[..., 1] + 0.114 * a[..., 2])
    # 顶点色 tint 是乘法，底色灰度偏暗会把 6 种背景色压成深色 —— gamma 提升后再乘
    GAMMA = 0.35
    lum = (255.0 * (np.clip(lum, 0, 255) / 255.0) ** GAMMA).astype(np.uint8)
    a[..., 0] = lum; a[..., 1] = lum; a[..., 2] = lum
    return Image.fromarray(a, 'RGBA')


def trim_tile(im):
    """把 tile 的 alpha 包围盒裁紧再放大到 S×S，供 OctaLod 的整格 UV 铺满几何面。"""
    bb = im.getchannel('A').getbbox()
    if bb is None:
        return im
    return im.crop(bb).resize((S, S), Image.Resampling.LANCZOS)

def build_row(row):
    if row == 0:
        return direct_texture('sign/metal_pole.png')
    if row == 1:
        return direct_texture('sign/metal_arm.png')
    if row == 2:
        t = load_obj('sign/gantry_plate_64.obj', 'sign/metal.png',
                     {'m_panel': 'sign/big_base.png', 'm_metal': 'sign/metal.png'})
        return baked_tiles(t)
    if row == 3:
        t = load_obj('sign/exit_badge.obj', 'sign/metal.png',
                     {'m_exit': 'sign/exit_badge.png', 'm_metal': 'sign/metal.png'})
        return baked_tiles(t)
    if row == 4:
        t = load_obj('sign/gantry_plate_64.obj', 'sign/metal.png',
                     {'m_panel': 'sign/violation_capture.png', 'm_metal': 'sign/metal.png'})
        return baked_tiles(t)
    if row == 5:
        t = load_obj('sign/gantry_plate_64.obj', 'sign/metal.png',
                     {'m_panel': 'sign/small_ns.png', 'm_metal': 'sign/metal.png'})
        return baked_tiles(t)
    if row == 6:
        return direct_texture('sign/light_lamp.png', emissive=True)
    if row == 7:
        return baked_tiles(load_json_elems('sign/info_screen_user.json', {'screen_bezel'}, 'sign/traffic_dark.png'))
    if row == 8:
        return [trim_tile(t) for t in baked_tiles(load_obj('traffic/light_body.obj', 'sign/traffic_dark.png', solid=True))]
    if row == 9:
        return [trim_tile(t) for t in baked_tiles(load_obj('traffic/light_body_horizontal.obj', 'sign/traffic_dark.png', solid=True))]
    if row == 10:
        return direct_texture('sign/light_lamp.png', emissive=True)
    if row == 11:
        return baked_tiles(load_json_elems('sign/gantry.json', {'truss_vertical', 'truss_diagonal'}, 'sign/metal.png'))
    if row == 12:
        return baked_tiles(load_obj('decor/guardrail_double_wave.obj', 'decor/langan.png', rotate90=True))
    if row == 13:
        return baked_tiles(load_obj('decor/guardrail_triple_wave.obj', 'decor/langan.png', rotate90=True))
    if row == 14:
        return baked_tiles(load_obj('decor/divider_barrier_2.obj', 'decor/langan5.png', rotate90=True))
    if row == 15:
        return baked_tiles(median_tris(), radius=1.688, ymin=0.0, ymax=2.5)
    if row == 16:
        return baked_tiles(load_obj('decor/divider_barrier_1.obj', 'decor/langan2.png', rotate90=True))
    if row == 17:
        return baked_tiles(load_obj('decor/divider_barrier_3.obj', 'decor/langan6.png', rotate90=True))
    if row == 18:
        return baked_tiles(load_obj('decor/divider_barrier_miku.obj', 'decor/langan7.png', rotate90=True))
    if row == 19:
        return baked_tiles(load_obj('decor/guardrail_bridge_2.obj', 'decor/langan11.png', rotate90=True))
    if row >= 20:
        return [Image.new('RGBA', (S, S)) for _ in range(8)]
    raise ValueError(row)


def bake():
    OUT.mkdir(parents=True, exist_ok=True)
    # 从细模发光贴图派生透明蒙版：原图 alpha 全为 255，直接叠加会把黑色背景画成黑板。
    miku = Image.open(ASSETS / 'textures/decor/langan7_e.png').convert('RGBA')
    ma = np.asarray(miku).copy()
    lum = ma[..., :3].max(axis=2)
    ma[..., 3] = np.where(lum > 24, 255, 0).astype(np.uint8)
    Image.fromarray(ma, 'RGBA').save(ASSETS / 'textures/decor/langan7_e_mask.png')
    big = [build_row(r) for r in range(8)]
    big[2] = [gray_tile(t) for t in big[2]]
    pole = [build_row(r) for r in range(8, 24)]
    metal = direct_texture('sign/metal.png')
    dark = direct_texture('sign/traffic_dark.png')
    # 完全侧视时零厚度薄片的投影面积为 0；侧边厚度使用细模自身的金属/深色贴图。
    for r in (2, 3, 4, 5):
        for c in (2, 6):
            if big[r][c].getchannel('A').getbbox() is None:
                big[r][c] = metal[c]
    for c in (2, 6):
        if big[7][c].getchannel('A').getbbox() is None:
            big[7][c] = dark[c]
    for c in (2, 6):
        if pole[3][c].getchannel('A').getbbox() is None:
            pole[3][c] = metal[c]
    for r in range(4, 12):
        for c in (2, 6):
            if pole[r][c].getchannel('A').getbbox() is None:
                pole[r][c] = metal[c]
    # 自发光贴图：LED 点阵与灯珠来自细模实际贴图的亮度/透明蒙版。
    dots = direct_texture('sign/light_dots.png', emissive=True)
    lamp = direct_texture('sign/light_lamp.png', emissive=True)
    for name, rows in [('big', big), ('pole', pole)]:
        base = Image.new('RGBA', (S * 8, S * len(rows)))
        emit = Image.new('RGBA', base.size)
        for y, tiles in enumerate(rows):
            for x, tile in enumerate(tiles):
                assert tile.size == (S, S)
                base.paste(tile, (x * S, y * S))
                if name == 'big' and y == 7:
                    emit.paste(dots[x], (x * S, y * S))
                if name == 'pole' and y == 2:
                    emit.paste(lamp[x], (x * S, y * S))
        base.save(OUT / f'lod_{name}_base.png')
        emit.save(OUT / f'lod_{name}_emit.png')
    print('baked 32px LOD atlases:', 16, 'rows x 8 views from fine models')


if __name__ == '__main__':
    bake()
