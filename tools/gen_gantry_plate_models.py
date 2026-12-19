# -*- coding: utf-8 -*-
"""从 big.obj 抽取「牌板本体」(slab 6 面：正面 m_panel + 背面/侧面 m_metal) 生成龙门架用的独立牌体 OBJ。

原 big.obj 牌板：X[-6.75,-0.75]（宽 6.0） Y[6.5,10.5]（高 4.0） Z[0.12,0.20]。
生成时把 X 居中到 0，Y/Z 保持原值；宽度按目标比例缩放（高恒为 4.0）。
尺寸：6×4, 5×4, 4×4, 3.5×3.5, 7×4。
"""
import io

SRC = r'src\main\resources\assets\lupai\models\sign\big.obj'
OUT = r'src\main\resources\assets\lupai\models\sign'
RIGHT = -0.75
RATIOS = [(0, '64', 6.0, 4.0), (1, '54', 5.0, 4.0), (2, '44', 4.0, 4.0), (3, '35', 3.5, 3.5), (4, '74', 7.0, 4.0)]
CY = 8.5

vs, vts, vns, faces = [], [], [], []
mtl = None
for line in io.open(SRC, encoding='utf-8', errors='replace'):
    if line.startswith('v '):
        a = line.split(); vs.append(tuple(float(x) for x in a[1:4]))
    elif line.startswith('vt '):
        a = line.split(); vts.append(tuple(float(x) for x in a[1:3]))
    elif line.startswith('vn '):
        a = line.split(); vns.append(tuple(float(x) for x in a[1:4]))
    elif line.startswith('usemtl '):
        mtl = line.split()[1]
    elif line.startswith('f '):
        idx = []
        for tok in line.split()[1:]:
            p = tok.split('/')
            idx.append((int(p[0]) - 1, int(p[1]) - 1 if len(p) > 1 and p[1] else -1,
                        int(p[2]) - 1 if len(p) > 2 and p[2] else -1))
        faces.append((mtl, idx))

# 只取牌板 6 面（与 gen_sign_models.classify 的 slab 判据一致）
slab = []
for m, idx in faces:
    xs = [vs[vi][0] for vi, ti, ni in idx]
    ys = [vs[vi][1] for vi, ti, ni in idx]
    zs = [vs[vi][2] for vi, ti, ni in idx]
    if max(ys) <= 6.0 or min(zs) < 0.119:
        continue
    if min(xs) < -6.76 or max(xs) > -0.74:
        continue
    slab.append((m, idx))
assert len(slab) == 6, len(slab)

for code, tag, W, H in RATIOS:
    # 宽从 6.0、高从 4.0 缩放到 W×H，X/Y 都以牌面中心 (0, 8.5) 对齐；Z 保持 0.12..0.20
    cx0 = (RIGHT + (RIGHT - 6.0)) / 2.0   # = -3.75
    kx = W / 6.0
    ky = H / 4.0
    # 只写牌板 6 面实际引用的顶点/UV/法线（重新编号）
    vmap, vlist = {}, []
    tmap, tlist = {}, []
    nmap, nlist = {}, []
    out_faces = []
    for m, idx in slab:
        ids = []
        for vi, ti, ni in idx:
            if vi not in vmap:
                vmap[vi] = len(vlist)
                vlist.append(((vs[vi][0] - cx0) * kx, CY + (vs[vi][1] - CY) * ky, vs[vi][2]))
            if ti >= 0 and ti not in tmap:
                tmap[ti] = len(tlist)
                tlist.append(vts[ti])
            if ni >= 0 and ni not in nmap:
                nmap[ni] = len(nlist)
                nlist.append(vns[ni])
            ids.append((vmap[vi], tmap.get(ti, -1), nmap.get(ni, -1)))
        out_faces.append((m, ids))
    lines = ['# 龙门架海报牌独立牌体 %s：宽 %.2f 高 %.2f，以 (0,8.5) 居中，Z[0.12,0.20]' % (tag, W, H),
             '# 由 big.obj 的牌板 6 面生成，见 tools/gen_gantry_plate_models.py',
             'mtllib lupai_big.mtl']
    for p in vlist:
        lines.append('v %.5f %.5f %.5f' % p)
    for uv in tlist:
        lines.append('vt %.5f %.5f' % uv)
    for n in nlist:
        lines.append('vn %.5f %.5f %.5f' % n)
    cur = None
    for m, ids in out_faces:
        if m != cur:
            lines.append('usemtl %s' % m); cur = m
        parts = []
        for vi, ti, ni in ids:
            if ti >= 0 and ni >= 0:
                parts.append('%d/%d/%d' % (vi + 1, ti + 1, ni + 1))
            elif ti >= 0:
                parts.append('%d/%d' % (vi + 1, ti + 1))
            else:
                parts.append('%d' % (vi + 1))
        lines.append('f ' + ' '.join(parts))
    path = '%s\\gantry_plate_%s.obj' % (OUT, tag)
    io.open(path, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
    print('wrote', path, 'v=%d f=%d' % (len(vlist), len(out_faces)))
print('done')
