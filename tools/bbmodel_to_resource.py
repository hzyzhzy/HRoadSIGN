# -*- coding: utf-8 -*-
"""把用户精修后的 Blockbench .bbmodel 转成游戏渲染器可用的 JSON 资源。

v3（修 origin/rotation）：
  - Blockbench 的 mesh 顶点是**相对元素 origin**的，且旋转是绕 origin 的；
    之前只除了 16、忽略 origin 和 rotation → 所有元素被堆在原点附近，和桌面上的完全不一样。
  - 现在：pos = (origin + R(rotation) * vertex) / 16
  - rotation: [rx, ry, rz] 角度制，按 Z → Y → X 顺序应用（本文件里只有 brace_far 的 rz=-70）
输入：E:\\Desktop\\高速信息屏.bbmodel
输出：src/main/resources/assets/lupai/models/sign/info_screen_user.json
"""
import io, json, math

SRC = r'E:\Desktop\高速信息屏.bbmodel'
DST = r'src\main\resources\assets\lupai\models\sign\info_screen_user.json'


def rot_point(p, rot):
    x, y, z = p
    rx, ry, rz = (math.radians(a) for a in rot)
    if abs(rz) > 1e-9:
        c, s = math.cos(rz), math.sin(rz)
        x, y = x * c - y * s, x * s + y * c
    if abs(ry) > 1e-9:
        c, s = math.cos(ry), math.sin(ry)
        x, z = x * c + z * s, -x * s + z * c
    if abs(rx) > 1e-9:
        c, s = math.cos(rx), math.sin(rx)
        y, z = y * c - z * s, y * s + z * c
    return (x, y, z)


d = json.load(open(SRC, encoding='utf-8'))
out = []
for e in d.get('elements', []):
    if e.get('type') != 'mesh':
        continue
    name = e.get('name', 'part')
    origin = e.get('origin', [0, 0, 0])
    rot = e.get('rotation', [0, 0, 0])
    vs = e.get('vertices', {})
    keys = sorted(vs.keys(), key=lambda k: int(k) if k.lstrip('-').isdigit() else 0)
    vlist = []
    idxmap = {}
    for k in keys:
        p = vs[k]
        rp = rot_point((p[0], p[1], p[2]), rot)
        idxmap[k] = len(vlist)
        vlist.append((round((rp[0] + origin[0]) / 16.0, 5),
                      round((rp[1] + origin[1]) / 16.0, 5),
                      round((rp[2] + origin[2]) / 16.0, 5)))
    faces = []
    for fi in e.get('faces', {}).values():
        ids = fi.get('vertices', [])
        ind = [idxmap[x] for x in ids if x in idxmap]
        if len(ind) == 3:
            ind = ind + [ind[2]]
        if len(ind) != 4:
            continue
        faces.append(ind)
    if not faces:
        continue
    flat = []
    for p in vlist:
        flat.extend([p[0], p[1], p[2]])
    out.append({'name': name, 'v': flat, 'f': faces})
    xs = [p[0] for p in vlist]
    ys = [p[1] for p in vlist]
    print('  %-20s 顶点 %3d 面 %3d  X %7.2f~%7.2f Y %7.2f~%7.2f' %
          (name, len(vlist), len(faces), min(xs), max(xs), min(ys), max(ys)))

json.dump({'elements': out}, open(DST, 'w', encoding='utf-8'), ensure_ascii=False)
print('已写出', DST, '元素', len(out))
