# -*- coding: utf-8 -*-
"""从 big.obj 生成 poster.obj（海报牌专用，双面）。

需求（用户 2026-12-14）：
  1. 牌面伸出主杆的长度延长一点  -> <b>整块牌往外平移</b>（不是拉伸）
  2. 主杆另一边镜像一个相同的路牌面
  3. 背面的扣件和竖杆也要复制过去
  4. 两边的图片可以不同 -> 右侧牌面用单独材质名 m_panel_r

做法（纯几何变换）：
  - 牌体 = 顶点 Y > 6.0 的所有面（底座 Y<0 不动）
  - 整块牌沿 X 负方向平移 SHIFT 格（面板 + 外框 + 扣件 + 竖杆一起）
  - 把整个牌体按 X -> -X 复制一份（顶点/UV/法线都新建），面顶点顺序反过来
          保证法线方向正确；m_panel 改成 m_panel_r，UV 的 u 翻成 1-u（不然图是左右反的）
  - 主杆/底座保留
输出：src/main/resources/assets/lupai/models/sign/poster.obj
"""
import io

SRC = r'src\main\resources\assets\lupai\models\sign\big.obj'
DST = r'src\main\resources\assets\lupai\models\sign\poster.obj'

SHIFT = -0.5    # 整块牌沿 X 往外(左)平移的格数
SPLIT = 6.0     # 牌体最低 Y（底座在 Y<0）

vs = []
vts = []
vns = []
faces = []
mtl = None

for line in io.open(SRC, encoding='utf-8', errors='replace'):
    if line.startswith('v '):
        a = line.split()
        vs.append([float(a[1]), float(a[2]), float(a[3])])
    elif line.startswith('vt '):
        a = line.split()
        vts.append([float(a[1]), float(a[2])])
    elif line.startswith('vn '):
        a = line.split()
        vns.append([float(a[1]), float(a[2]), float(a[3])])
    elif line.startswith('usemtl '):
        mtl = line.split()[1]
    elif line.startswith('f '):
        idx = []
        for tok in line.split()[1:]:
            p = tok.split('/')
            vi = int(p[0]) - 1
            ti = int(p[1]) - 1 if len(p) > 1 and p[1] else -1
            ni = int(p[2]) - 1 if len(p) > 2 and p[2] else -1
            idx.append((vi, ti, ni))
        faces.append((mtl, idx))

print('原模型: 顶点 %d, vt %d, vn %d, 面 %d' % (len(vs), len(vts), len(vns), len(faces)))

# ---------- 1) 整块牌往外平移 ----------
for p in vs:
    if p[1] > SPLIT:
        p[0] += SHIFT

# ---------- 2) 镜像牌体到右侧 ----------
vmap = {}
tmap = {}
nmap = {}
new_faces = []
for m, idx in faces:
    ys = [vs[vi][1] for vi, ti, ni in idx]
    if max(ys) <= SPLIT:
        continue
    out = []
    for vi, ti, ni in idx:
        if vi not in vmap:
            x, y, z = vs[vi]
            vmap[vi] = len(vs)
            vs.append([-x, y, z])
        if ti >= 0:
            if ti not in tmap:
                u, v = vts[ti]
                tmap[ti] = len(vts)
                vts.append([1.0 - u, v])
            ti2 = tmap[ti]
        else:
            ti2 = -1
        if ni >= 0:
            if ni not in nmap:
                nx, ny, nz = vns[ni]
                nmap[ni] = len(vns)
                vns.append([-nx, ny, nz])
            ni2 = nmap[ni]
        else:
            ni2 = -1
        out.append((vmap[vi], ti2, ni2))
    out.reverse()          # 镜像后绕序反过来
    m2 = 'm_panel_r' if (m == 'm_panel') else m
    new_faces.append((m2, out))

faces.extend(new_faces)

# ---------- 3) 写出来 ----------
lines = []
lines.append('# 海报牌（双面）：整块牌外移 %.2f 格，另一侧镜像一份' % SHIFT)
lines.append('# 由 big.obj 生成，见 tools/gen_poster_obj.py')
lines.append('mtllib lupai_big.mtl')
for p in vs:
    lines.append('v %.5f %.5f %.5f' % (p[0], p[1], p[2]))
for p in vts:
    lines.append('vt %.5f %.5f' % (p[0], p[1]))
for p in vns:
    lines.append('vn %.5f %.5f %.5f' % (p[0], p[1], p[2]))
cur = None
for m, idx in faces:
    if m != cur:
        lines.append('usemtl %s' % m)
        cur = m
    parts = []
    for vi, ti, ni in idx:
        if ti >= 0 and ni >= 0:
            parts.append('%d/%d/%d' % (vi + 1, ti + 1, ni + 1))
        elif ti >= 0:
            parts.append('%d/%d' % (vi + 1, ti + 1))
        else:
            parts.append('%d' % (vi + 1))
    lines.append('f ' + ' '.join(parts))

io.open(DST, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
print('已生成 %s' % DST)
print('  顶点 %d, vt %d, vn %d, 面 %d' % (len(vs), len(vts), len(vns), len(faces)))
