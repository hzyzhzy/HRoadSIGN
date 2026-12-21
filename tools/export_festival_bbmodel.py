"""导出中国结灯杆的 Blockbench 检查模型：灯杆直接使用原 traffic/pole.obj 的真实 mesh 顶点/UV。"""
from pathlib import Path
import base64
import io
import json
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
A = ROOT / 'src/main/resources/assets/lupai'
DESK = Path(r'E:\Desktop')
W, H = 512, 512

# 检查用合并贴图：左半中国结灯箱，右半为路灯灯杆贴图。
atlas = Image.new('RGBA', (W, H), (120, 125, 131, 255))
knot = Image.open(A / 'textures/decor/festival_knot.png').convert('RGBA')
atlas.paste(knot, (0, 0))
metal = Image.open(A / 'textures/decor/ludeng1.png').convert('RGBA')
for y in range(0, H, metal.height):
    for x in range(256, W, metal.width):
        atlas.paste(metal, (x, y))
buf = io.BytesIO()
atlas.save(buf, format='PNG')
TEX = [{'name': 'festival_pole_bb.png', 'id': 0, 'particle': True, 'render_mode': 'default', 'visible': True,
        'mode': 'bitmap', 'saved': False, 'uuid': 't0', 'relative_path': '',
        'source': 'data:image/png;base64,' + base64.b64encode(buf.getvalue()).decode('ascii')}]
ELEMS = []


def px(x, y, z):
    return [(x + 0.5) * 16.0, y * 16.0, (z + 0.5) * 16.0]


def box(name, x0, y0, z0, x1, y1, z1, kind='metal'):
    a = px(x0, y0, z0); b = px(x1, y1, z1)
    fr = [min(a[0], b[0]), min(a[1], b[1]), min(a[2], b[2])]
    to = [max(a[0], b[0]), max(a[1], b[1]), max(a[2], b[2])]
    uv = [0, 0, 256, 512] if kind == 'knot' else [260, 4, 420, 164]
    faces = {f: {'uv': uv, 'texture': 0} for f in ('north', 'east', 'south', 'west', 'up', 'down')}
    ELEMS.append({'name': name, 'box_uv': False, 'rescale': False, 'locked': False, 'render_order': 'default',
                  'allow_mirror_modeling': True, 'from': fr, 'to': to, 'autouv': 0, 'color': 0,
                  'origin': [8, 0, 8], 'faces': faces, 'type': 'cube'})


def pole_mesh():
    pos, uv, faces = [], [], []
    cur = ''
    for line in (A / 'models/decor/festival_pole.obj').read_text(encoding='utf8', errors='ignore').splitlines():
        s = line.split()
        if not s:
            continue
        if s[0] == 'v' and len(s) >= 4:
            pos.append(tuple(float(x) for x in s[1:4]))
        elif s[0] == 'vt' and len(s) >= 3:
            uv.append(tuple(float(x) for x in s[1:3]))
        elif s[0] == 'f' and len(s) >= 4:
            faces.append(s[1:])
    vertices = {}
    for i, p in enumerate(pos):
        x, y, z = px(*p)
        vertices[f'v{i}'] = [round(x, 4), round(y, 4), round(z, 4)]
    mfaces = {}
    fi = 0
    for face in faces:
        pts = []
        for tok in face:
            parts = tok.split('/')
            vi = int(parts[0]); vi = vi - 1 if vi > 0 else len(pos) + vi
            ti = -1
            if len(parts) > 1 and parts[1]:
                ti = int(parts[1]); ti = ti - 1 if ti > 0 else len(uv) + ti
            pts.append((f'v{vi}', ti))
        for i in range(1, len(pts) - 1):
            tri = [pts[0], pts[i], pts[i + 1]]
            f = {'vertices': [k for k, _ in tri], 'uv': {}, 'texture': 0}
            for k, ti in tri:
                if ti >= 0:
                    u, v = uv[ti]
                    u = u % 1.0; v = v % 1.0
                    f['uv'][k] = [round(260 + u * 250, 3), round(4 + v * 250, 3)]
                else:
                    f['uv'][k] = [260, 4]
            mfaces[f'f{fi}'] = f
            fi += 1
    return {'name': '灯杆底模（原 pole.obj 完整网格）', 'type': 'mesh', 'origin': [8, 0, 8], 'color': 0,
            'uuid': 'm_pole', 'box_uv': False, 'autouv': 0, 'rescale': False, 'locked': False,
            'visibility': True, 'export': True, 'vertices': vertices, 'faces': mfaces}


ELEMS.append(pole_mesh())
DY = 3.2
# 装饰挂架（灰色金属）；中国结外侧不再加框。
for i, (x0, x1, y) in enumerate([(-2.15, 2.15, 8.30), (-2.15, 2.15, 6.04), (-2.05, 2.05, 4.02)]):
    y += DY
    box(f'挂架横梁_{i + 1}', x0, y, -0.10, x1, y + 0.11, 0.10)
for i, x in enumerate((-1.52, 1.44)):
    box(f'挂架内侧竖杆_{i + 1}', x, 6.04 + DY, -0.08, x + 0.08, 8.30 + DY, 0.08)
for i, x in enumerate((-2.0, 1.92)):
    box(f'挂架下竖杆_{i + 1}', x, 4.02 + DY, -0.08, x + 0.08, 6.04 + DY, 0.08)
for sx in (-1, 1):
    for i, y in enumerate((6.24, 6.58)):
        box(f'回纹横档_{sx}_{i}', sx * .72, y + DY, -.07, sx * 1.35, y + .08 + DY, .07)
    box(f'回纹竖档_{sx}', sx * 1.28, 6.24 + DY, -.07, sx * 1.36, 6.66 + DY, .07)

for side, cx in (('左', -1.58), ('右', 1.58)):
    for face, z in (('前', 0.62), ('后', -0.62)):
        box(f'{side}中国结灯箱_{face}', cx - 1.075, 4.02 + DY, z - 0.012, cx + 1.075, 8.32 + DY, z + 0.012, 'knot')

model = {
    'meta': {'format_version': '4.10', 'model_format': 'free', 'box_uv': False},
    'name': 'festival_pole',
    'resolution': {'width': W, 'height': H},
    'elements': ELEMS,
    'outliner': [e['name'] for e in ELEMS],
    'textures': TEX,
    'display': {}
}
DESK.mkdir(parents=True, exist_ok=True)
out = DESK / 'festival_pole.bbmodel'
out.write_text(json.dumps(model, ensure_ascii=False), encoding='utf8')
print(out, out.stat().st_size)
