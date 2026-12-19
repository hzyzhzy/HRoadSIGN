# -*- coding: utf-8 -*-
"""把桌面 龙门架.bbmodel 转成资源 json（坐标 /16，Y 向上，应用 origin + rotation）。"""
import io, json, math

SRC = r'E:\Desktop\龙门架.bbmodel'
DST = r'src\main\resources\assets\lupai\models\sign\gantry.json'


def rot_point(p, rot):
    x, y, z = p
    rx, ry, rz = (math.radians(a) for a in rot)
    if abs(rz) > 1e-9:
        c, s = math.cos(rz), math.sin(rz); x, y = x * c - y * s, x * s + y * c
    if abs(ry) > 1e-9:
        c, s = math.cos(ry), math.sin(ry); x, z = x * c + z * s, -x * s + z * c
    if abs(rx) > 1e-9:
        c, s = math.cos(rx), math.sin(rx); y, z = y * c - z * s, y * s + z * c
    return (x, y, z)


d = json.load(open(SRC, encoding='utf-8'))
out = []
for e in d.get('elements', []):
    if e.get('type') != 'mesh': continue
    origin = e.get('origin', [0, 0, 0]); rot = e.get('rotation', [0, 0, 0])
    vs = e.get('vertices', {})
    keys = sorted(vs.keys(), key=lambda k: int(k) if k.lstrip('-').isdigit() else 0)
    idx = {}; vl = []
    for k in keys:
        p = rot_point(vs[k], rot); idx[k] = len(vl)
        vl.append((round((p[0] + origin[0]) / 16.0, 5), round((p[1] + origin[1]) / 16.0, 5), round((p[2] + origin[2]) / 16.0, 5)))
    fs = []
    for fi in e.get('faces', {}).values():
        ids = [idx[x] for x in fi.get('vertices', []) if x in idx]
        if len(ids) == 3: ids = ids + [ids[2]]
        if len(ids) == 4: fs.append(ids)
    flat = []
    for p in vl: flat += [p[0], p[1], p[2]]
    xs = [p[0] for p in vl]; ys = [p[1] for p in vl]
    out.append({'name': e.get('name'), 'v': flat, 'f': fs})
    print('%-18s 顶点 %d 面 %d X[%.2f,%.2f] Y[%.2f,%.2f]' % (e.get('name'), len(vl), len(fs), min(xs), max(xs), min(ys), max(ys)))
json.dump({'elements': out}, open(DST, 'w', encoding='utf-8'), ensure_ascii=False)
print('wrote', DST)
