# -*- coding: utf-8 -*-
"""生成「出口编号小牌」用的三个小模型（渲染时按比例/位置动态摆，不预生成组合）：

  exit_badge.obj : 小牌面片（2.0 宽 × 1.0 高，朝 +Z，UV 0..1）—— 材质 m_exit
  exit_rib.obj   : 竖杆延伸段（来自 big.obj 站点竖杆：x ±0.04，z 0.07~0.12，y 归一到 0..1）—— m_metal
  exit_clamp.obj : 扣件模板（从 big.obj 站点 -6.25 的顶部扣件 Y 9.86~10.14 提出，
                   归零到 x 中心 0、y 从 0 起）—— m_metal

渲染器根据该侧的「牌面比例」算出牌宽/竖杆位置，再把这些件摆到牌顶上方。
"""
import io

SRC = r'src\main\resources\assets\lupai\models\sign\big.obj'
OUTDIR = r'src\main\resources\assets\lupai\models\sign'

vs, vts, vns, faces = [], [], [], []
mtl = None
for line in io.open(SRC, encoding='utf-8', errors='replace'):
    if line.startswith('v '):
        a = line.split(); vs.append((float(a[1]), float(a[2]), float(a[3])))
    elif line.startswith('vt '):
        a = line.split(); vts.append((float(a[1]), float(a[2])))
    elif line.startswith('vn '):
        a = line.split(); vns.append((float(a[1]), float(a[2]), float(a[3])))
    elif line.startswith('usemtl '):
        mtl = line.split()[1]
    elif line.startswith('f '):
        idx = []
        for tok in line.split()[1:]:
            p = tok.split('/')
            idx.append((int(p[0]) - 1,
                        int(p[1]) - 1 if len(p) > 1 and p[1] else -1,
                        int(p[2]) - 1 if len(p) > 2 and p[2] else -1))
        faces.append((mtl, idx))


def is_station(idx, cx=-6.25):
    xs = [vs[vi][0] for vi, ti, ni in idx]
    ys = [vs[vi][1] for vi, ti, ni in idx]
    return max(ys) > 6 and cx - 0.15 <= min(xs) and max(xs) <= cx + 0.15


clamp = []
for m, idx in faces:
    if not is_station(idx):
        continue
    ys = [vs[vi][1] for vi, ti, ni in idx]
    if min(ys) >= 9.8 and max(ys) <= 10.16:
        clamp.append((m, idx))
print('扣件模板面数:', len(clamp), '（期望 20）')

rib = []
for m, idx in faces:
    if not is_station(idx):
        continue
    ys = [vs[vi][1] for vi, ti, ni in idx]
    if max(ys) > 10.3:          # 竖杆贯穿 6.55~10.45（扣件最高只到 10.14）
        rib.append((m, idx))
print('竖杆模板面数:', len(rib), '（期望 6）')


def write_from_source(path, face_list, xf, header):
    """把 big.obj 的面经 xf 变换写成一个新 obj"""
    lines = list(header) + ['mtllib lupai_big.mtl']
    vmap, tmap, nmap = {}, {}, {}
    vlist, tlist, nlist = [], [], []
    out = []
    for m, idx in face_list:
        ids = []
        for vi, ti, ni in idx:
            p = xf(vs[vi])
            key = (round(p[0], 5), round(p[1], 5), round(p[2], 5))
            if key not in vmap:
                vmap[key] = len(vlist) + 1
                vlist.append(p)
            vk = vmap[key]
            if ti >= 0:
                tk = (round(vts[ti][0], 5), round(vts[ti][1], 5))
                if tk not in tmap:
                    tmap[tk] = len(tlist) + 1
                    tlist.append(vts[ti])
                tv = tmap[tk]
            else:
                if not tlist:
                    tlist.append((0.0, 0.0))
                tv = 1
            if ni >= 0:
                nk = (round(vns[ni][0], 4), round(vns[ni][1], 4), round(vns[ni][2], 4))
                if nk not in nmap:
                    nmap[nk] = len(nlist) + 1
                    nlist.append(vns[ni])
                nv = nmap[nk]
            else:
                nk = (0.0, 0.0, 1.0)
                if nk not in nmap:
                    nmap[nk] = len(nlist) + 1
                    nlist.append(nk)
                nv = nmap[nk]
            ids.append((vk, tv, nv))
        out.append((m, ids))
    for p in vlist:
        lines.append('v %.5f %.5f %.5f' % p)
    for p in tlist:
        lines.append('vt %.5f %.5f' % p)
    for p in nlist:
        lines.append('vn %.5f %.5f %.5f' % p)
    cur = None
    for m, ids in out:
        if m != cur:
            lines.append('usemtl %s' % m); cur = m
        lines.append('f ' + ' '.join('%d/%d/%d' % i for i in ids))
    io.open(path, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
    print('  写入', path, len(vlist), '顶点', len(out), '面')


# ---------- exit_clamp.obj：扣件归零（x 中心 0，y 从 0 起） ----------
write_from_source(OUTDIR + r'\exit_clamp.obj', clamp,
                  lambda p: (p[0] + 6.25, p[1] - 9.86, p[2]),
                  ['# 出口小牌用的扣件模板（来自 big.obj 顶部扣件，归零到 x=0/y=0）'])

# ---------- exit_rib.obj：竖杆延伸段（y 归一到 0..1，x 中心 0） ----------
write_from_source(OUTDIR + r'\exit_rib.obj', rib,
                  lambda p: (p[0] + 6.25, (p[1] - 6.55) / 3.9, p[2]),
                  ['# 出口小牌用的竖杆延伸段（来自 big.obj 站点竖杆，x 中心 0，y 归一到 0..1）'])

# ---------- exit_badge.obj：小牌面片 2x1 朝 +Z ----------
badge = '''# 出口编号小牌：有厚度的薄板（前面 m_exit 编号贴图；背面 + 上下左右 m_metal）
# 尺寸 2.0 x 1.0，厚度 0.08（和主牌牌板 z 0.12~0.20 同厚），前面在 z=0
mtllib lupai_big.mtl
v 0.00000 0.00000 0.00000
v 2.00000 0.00000 0.00000
v 2.00000 1.00000 0.00000
v 0.00000 1.00000 0.00000
v 0.00000 0.00000 -0.08000
v 2.00000 0.00000 -0.08000
v 2.00000 1.00000 -0.08000
v 0.00000 1.00000 -0.08000
vt 0.00000 1.00000
vt 1.00000 1.00000
vt 1.00000 0.00000
vt 0.00000 0.00000
vn 0.00000 0.00000 1.00000
vn 0.00000 0.00000 -1.00000
vn 0.00000 1.00000 0.00000
vn 0.00000 -1.00000 0.00000
vn 1.00000 0.00000 0.00000
vn -1.00000 0.00000 0.00000
usemtl m_exit
f 1/1/1 2/2/1 3/3/1 4/4/1
usemtl m_metal
f 6/1/2 5/2/2 8/3/2 7/4/2
f 8/1/3 7/2/3 3/3/3 4/4/3
f 1/1/4 2/2/4 6/3/4 5/4/4
f 2/1/5 6/2/5 7/3/5 3/4/5
f 5/1/6 1/2/6 4/3/6 8/4/6
'''
io.open(OUTDIR + r'\exit_badge.obj', 'w', encoding='utf-8').write(badge)
print('  写入 exit_badge.obj')

print('完成')
