# -*- coding: utf-8 -*-
"""从 big.obj 生成 poster2.obj（双面海报牌模型）—— 按「面」整体处理。

之前的错误：
  - 按「顶点」判断是否属于牌（X < -0.4），结果横杆这种**跨面的大条**只移动了一半顶点
    -> 面被拉长（用户：「靠近左侧牌面的加强板被拉长了」）
  - 镜像时用 max(xs) > -0.4 排除「跨界面」-> 横杆没被镜像（用户：「右侧牌面没有横杆」）

现在的规则（按面）：
  - 一个面的顶点里只要**有任何一个**在牌区（X < -0.4），这个面就算「牌体」的一部分
    （牌面、外框、背板、横杆、抱箍左 都算）
  - 牌体面：所有顶点一起平移 SHIFT，然后整面镜像一份到右侧
  - 主杆相关的面（顶点全在 X >= -0.4）：原样不动、不镜像
"""
import io

SRC = r'src\main\resources\assets\lupai\models\sign\big.obj'
DST = r'src\main\resources\assets\lupai\models\sign\poster2.obj'

SHIFT = -0.5     # 整块牌沿 X 往外(左)平移的格数
SPLIT = 6.0      # 牌体最低 Y（底座在 Y<0）
P_OOR = -0.6     # 「牌区」的 X 分界：牌体/横杆最小到 -0.75；加强板只到 -0.50（两侧各一份，不能动）

vs, vts, vns, faces = [], [], [], []
mtl = None
for line in io.open(SRC, encoding='utf-8', errors='replace'):
    if line.startswith('v '):
        a = line.split(); vs.append([float(a[1]), float(a[2]), float(a[3])])
    elif line.startswith('vt '):
        a = line.split(); vts.append([float(a[1]), float(a[2])])
    elif line.startswith('vn '):
        a = line.split(); vns.append([float(a[1]), float(a[2]), float(a[3])])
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

# ---------- 1) 找出「牌体面」（面里只要有顶点 X < P_OOR 且 Y > SPLIT） ----------
def is_body(m, idx):
    ys = [vs[vi][1] for vi, ti, ni in idx]
    if max(ys) <= SPLIT:
        return False
    xs = [vs[vi][0] for vi, ti, ni in idx]
    return min(xs) < P_OOR

# ---------- 2) 整面平移（同一面所有顶点一起动，不能只动一半） ----------
moved = set()
for m, idx in faces:
    if is_body(m, idx):
        for vi, ti, ni in idx:
            if vi not in moved:
                moved.add(vi)
                vs[vi][0] += SHIFT

# ---------- 3) 整面镜像一份到右侧 ----------
vmap, tmap, nmap = {}, {}, {}
new_faces = []
for m, idx in faces:
    if not is_body(m, idx):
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
    out.reverse()
    m2 = 'm_panel_r' if (m == 'm_panel') else m
    new_faces.append((m2, out))

faces.extend(new_faces)

# ---------- 4) 输出 ----------
lines = ['# 双面海报牌：整块牌外移 %.2f 格，另一侧镜像一份（主杆不复制）' % SHIFT,
         '# 由 big.obj 生成，见 tools/gen_poster2_obj.py',
         'mtllib lupai_big.mtl']
for p in vs:
    lines.append('v %.5f %.5f %.5f' % (p[0], p[1], p[2]))
for p in vts:
    lines.append('vt %.5f %.5f' % (p[0], p[1]))
for p in vns:
    lines.append('vn %.5f %.5f %.5f' % (p[0], p[1], p[2]))
cur = None
for m, idx in faces:
    if m != cur:
        lines.append('usemtl %s' % m); cur = m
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
