# -*- coding: utf-8 -*-
"""把发光道钉 road_stud.obj 导出为 Blockbench .bbmodel 到桌面（供精修）。"""
import io, json, uuid, base64, os

OBJ = r'src\main\resources\assets\lupai\models\decor\road_stud.obj'
T = r'src\main\resources\assets\lupai\textures\decor'
OUT = r'E:\Desktop\发光道钉.bbmodel'

V = []; VT = []; faces = []; cur = 'm_body'
for l in io.open(OBJ, encoding='utf-8', errors='replace'):
    s = l.strip()
    if s.startswith('v '):
        a = s.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    elif s.startswith('vt '):
        a = s.split(); VT.append((float(a[1]), float(a[2])))
    elif s.startswith('usemtl'):
        cur = s.split()[1]
    elif s.startswith('f '):
        ids = [int(t.split('/')[0]) - 1 for t in s.split()[1:]]
        faces.append((cur, ids))


def bb(p):
    return [round(p[0] * 16, 4), round(p[1] * 16, 4), round(p[2] * 16, 4)]


elements = []; children = []
for mat, name, tex in (('m_body', 'body', 'road_stud_body.png'), ('m_lens', 'lens', 'road_stud_lens.png')):
    fl = [ids for m, ids in faces if m == mat]
    used = sorted(set(i for ids in fl for i in ids))
    remap = {vi: str(k) for k, vi in enumerate(used)}
    verts = {str(k): bb(V[vi]) for k, vi in enumerate(used)}
    fdict = {}
    for fi, ids in enumerate(fl):
        fdict[str(fi)] = {'vertices': [remap[i] for i in ids], 'uv': [0, 0, 16, 16]}
    eu = str(uuid.uuid4()); children.append(eu)
    elements.append({'name': name, 'type': 'mesh', 'uuid': eu, 'origin': [0, 0, 0],
                     'vertices': verts, 'faces': fdict, 'visibility': True})
    elements[-1]['_tex'] = tex

textures = []
for n in ('road_stud_body.png', 'road_stud_lens.png'):
    b64 = base64.b64encode(open(os.path.join(T, n), 'rb').read()).decode()
    textures.append({'name': n, 'id': str(len(textures)), 'uuid': str(uuid.uuid4()),
                     'source': 'data:image/png;base64,' + b64})

for e in elements:
    e.pop('_tex', None)

model = {
    'meta': {'format_version': '4.5', 'model_format': 'free', 'box_uv': False},
    'name': 'road_stud',
    'resolution': {'width': 16, 'height': 16},
    'elements': elements,
    'outliner': [{'name': 'road_stud', 'origin': [0, 0, 0], 'uuid': str(uuid.uuid4()), 'children': children}],
    'textures': textures,
}
io.open(OUT, 'w', encoding='utf-8').write(json.dumps(model, ensure_ascii=False))
print('wrote', OUT, 'elements', len(elements))
