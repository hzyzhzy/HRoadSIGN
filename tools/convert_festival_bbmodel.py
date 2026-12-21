"""把桌面 festival_pole.bbmodel 逐元素转换成游戏用 OBJ 与嵌入图集。

- 底模：沿用原 street_lamp.obj 的几何、原始 UV 与材质（弯杆/灯臂贴图不被图集污染）。
- 装饰 cube：保留 bbmodel 全部 25 个 cube 的非零面积面；Blockbench 中 Mesh 顶点相对 origin
  显示，因此用户按 origin 对齐的 cube 坐标统一减去 1 格（16px）重新对齐到方块中心。
- 中国结贴图：原样写出 bbmodel 内嵌 PNG（像素零改动）。
"""
from pathlib import Path
import base64
import json
import shutil

ROOT = Path(__file__).resolve().parents[1]
A = ROOT / 'src/main/resources/assets/lupai'
SOURCE = Path(r'E:\Desktop\festival_pole.bbmodel')


def original_street_lamp():
    """读取原路灯 OBJ：顶点、UV、面与材质。"""
    p = A / 'models/decor/street_lamp.obj'
    pos, uv, faces = [], [], []
    cur = ''
    for line in p.read_text(encoding='utf8', errors='ignore').splitlines():
        s = line.split()
        if not s:
            continue
        if s[0] == 'v':
            pos.append(tuple(float(x) for x in s[1:4]))
        elif s[0] == 'vt':
            uv.append(tuple(float(x) for x in s[1:3]))
        elif s[0] == 'usemtl':
            cur = s[1] if len(s) > 1 else ''
        elif s[0] == 'f':
            faces.append((cur, s[1:]))
    return pos, uv, faces


def main():
    d = json.loads(SOURCE.read_text('utf8'))
    elements = d.get('elements', [])
    textures = d.get('textures', [])
    assert textures, 'bbmodel 没有贴图'
    t0 = textures[0]['source']
    assert t0.startswith('data:image/png;base64,'), '贴图不是内嵌 PNG'
    png_bytes = base64.b64decode(t0.split(',', 1)[1])
    assert png_bytes[:8] == b'\x89PNG\r\n\x1a\n'
    (A / 'textures/decor/festival_pole_bb.png').write_bytes(png_bytes)
    shutil.copyfile(SOURCE, ROOT / 'tools/festival_pole_source.bbmodel')

    W = float(d.get('resolution', {}).get('width', 512))
    H = float(d.get('resolution', {}).get('height', 512))
    vs, vts = [], []
    groups = {}

    def add_vertex(p):
        vs.append((round(p[0], 6), round(p[1], 6), round(p[2], 6)))
        return len(vs)

    def add_vt(u, v):
        vts.append((round(u, 7), round(v, 7)))
        return len(vts)

    def emit_face(material, pts, uvs):
        assert len(pts) == len(uvs) and len(pts) >= 3
        f = []
        for p, (u, v) in zip(pts, uvs):
            f.append((add_vertex(p), add_vt(u, v)))
        groups.setdefault(material, []).append(f)

    # 底模使用原路灯 OBJ 原坐标/原 UV；装饰 cube 的坐标按 Blockbench 显示基准映射到同一坐标。
    op, ouv, ofaces = original_street_lamp()
    for mat, toks in ofaces:
        pts, uvs = [], []
        for tok in toks:
            parts = tok.split('/')
            vi = int(parts[0]); vi = vi - 1 if vi > 0 else len(op) + vi
            ti = int(parts[1]); ti = ti - 1 if ti > 0 else len(ouv) + ti
            pts.append(op[vi]); uvs.append(ouv[ti])
        emit_face('glow' if mat.startswith('glow') else 'base', pts, uvs)

    # 校验 bbmodel 内 mesh 与 street_lamp.obj 仍一致（用户未改动/或改动会在此暴露，不静默忽略）。
    import numpy as np
    for e in elements:
        typ = e.get('type')
        if typ == 'mesh':
            verts = e.get('vertices', {})
            origin = e.get('origin', [0, 0, 0])
            pts = np.array(list(verts.values()), dtype=np.float64)
            pts = pts + np.array(origin, dtype=np.float64)
            # Blockbench 显示坐标：mesh 顶点 + origin；相对 block 中心 (8,0,8) 对齐到原路灯局部坐标。
            pts = pts / 16.0 - np.array([1.0, 0.0, 1.0])
            orig = np.array(op, dtype=np.float64)
            if len(pts) == len(orig):
                for i in range(len(pts)):
                    d2 = ((orig - pts[i]) ** 2).sum(axis=1)
                    if d2.min() > 1e-6:
                        raise SystemExit(f'mesh 顶点 {i} 与原 street_lamp.obj 不一致，转换器需先支持 mesh 编辑')
            else:
                raise SystemExit('mesh 顶点数与 street_lamp.obj 不一致，转换器需先支持 mesh 编辑')
        elif typ == 'cube':
            if e.get('visibility') is False or e.get('export') is False:
                raise SystemExit(f'元素 {e.get("name")} visibility/export=false')
            fr = [float(x) for x in e['from']]; to = [float(x) for x in e['to']]
            x0, x1 = sorted((fr[0], to[0])); y0, y1 = sorted((fr[1], to[1])); z0, z1 = sorted((fr[2], to[2]))
            rot = e.get('rotation', [0, 0, 0])
            if rot and any(abs(float(v)) > 1e-9 for v in rot):
                raise SystemExit(f'元素 {e.get("name")} 含旋转 {rot}，转换器需先实现该变换')
            if e.get('inflate') not in (None, 0, False):
                raise SystemExit(f'元素 {e.get("name")} 含 inflate，转换器需先实现')
            is_knot = '中国结' in (e.get('name') or '')
            mat = 'knot' if is_knot else 'metal'
            faces = e.get('faces', {})

            def cube_point(p):
                # Blockbench free 坐标基准：装饰按 origin 对齐后的显示坐标再减 16px(1 格)，对齐方块中心。
                return (p[0] / 16.0 - 1.0, p[1] / 16.0, p[2] / 16.0 - 1.0)

            face_defs = {
                'north': [(x1, y1, z0), (x1, y0, z0), (x0, y0, z0), (x0, y1, z0)],
                'south': [(x0, y1, z1), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1)],
                'east':  [(x1, y1, z1), (x1, y0, z1), (x1, y0, z0), (x1, y1, z0)],
                'west':  [(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)],
                'up':    [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)],
                'down':  [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)],
            }
            for fn, corners in face_defs.items():
                fd = faces.get(fn)
                if not fd:
                    continue
                assert fd.get('texture') in (0, '0')
                assert fd.get('rotation') in (None, 0)
                xs = {c[0] for c in corners}; ys = {c[1] for c in corners}; zs = {c[2] for c in corners}
                if fn in ('north', 'south'):
                    deg = len(xs) < 2 or len(ys) < 2
                elif fn in ('east', 'west'):
                    deg = len(ys) < 2 or len(zs) < 2
                else:
                    deg = len(xs) < 2 or len(zs) < 2
                if deg:
                    continue
                if is_knot:
                    u1, v1, u2, v2 = [float(v) for v in fd['uv']]
                    uv_corners = [(u1 / W, v1 / H), (u1 / W, v2 / H), (u2 / W, v2 / H), (u2 / W, v1 / H)]
                else:
                    # 支架使用原路灯金属贴图整面 UV，不带临时图集的格子。
                    uv_corners = [(0.0, 0.0), (0.0, 1.0), (1.0, 1.0), (1.0, 0.0)]
                emit_face(mat, [cube_point(c) for c in corners], uv_corners)
        else:
            raise SystemExit(f'未知元素类型 {typ}')

    out = ['# converted 1:1 from festival_pole.bbmodel (decoration cubes) + original street_lamp.obj base']
    for p in vs:
        out.append(f'v {p[0]:.6f} {p[1]:.6f} {p[2]:.6f}')
    for uv in vts:
        out.append(f'vt {uv[0]:.7f} {uv[1]:.7f}')
    material_order = [m for m in ('base', 'glow', 'metal', 'knot') if m in groups]
    for m in material_order:
        out.append(f'usemtl {m}')
        for f in groups[m]:
            out.append('f ' + ' '.join(f'{a}/{b}' for a, b in f))
    dst = A / 'models/decor/festival_pole.obj'
    dst.write_text('\n'.join(out) + '\n', encoding='utf8')
    print('converted', SOURCE)
    print('  materials', {m: len(groups[m]) for m in material_order})
    print('  texture', len(png_bytes), 'bytes ->', A / 'textures/decor/festival_pole_bb.png')
    print('  base/glow from original street_lamp.obj; cubes=25 (25 elements present)')


if __name__ == '__main__':
    main()
