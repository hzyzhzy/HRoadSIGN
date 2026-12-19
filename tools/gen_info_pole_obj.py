# -*- coding: utf-8 -*-
"""生成「高速公路信息屏」主杆模型 info_pole.obj。

用户 2026-12-17 要求：
  - 模型完全重建，只有【主杆的地面固定形态】可以复用以前灯杆的 pole.obj
  - 横杆的离地高度（Y=8.5）与横杆形状可以复用（在渲染器里画）
  - 贴图用大牌的杆贴图（metal.png，自带 metal_n / metal_s 的 PBR + 法线）

所以本文件 = pole.obj 里 Y<=0 的地面固定底座（原样搬运）
          + 新建的八角立柱（半径 0.26，从 0 到 9.4）
          + 新建抱箍（Y 0~0.5，半径 0.33）
          + 新建横杆接头座（盒子，X -1.0~0.7，Y 8.1~9.0，Z ±0.24）
          + 柱顶盖
"""
import io
import math

POLESRC = r'src\main\resources\assets\lupai\models\traffic\pole.obj'
OUT = r'src\main\resources\assets\lupai\models\sign\info_pole.obj'

# ---------------- 解析旧 pole.obj ----------------
vs, vts, vns, faces = [], [], [], []
mtl = None
for line in io.open(POLESRC, encoding='utf-8', errors='replace'):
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

# 地面固定底座：所有顶点 Y <= 0.05 的面
base = []
for m, idx in faces:
    ys = [vs[vi][1] for vi, ti, ni in idx]
    if max(ys) <= 0.05:
        base.append((m, idx))
print('复用地面固定底座面数:', len(base))


# ---------------- 输出器 ----------------
out_v, out_t, out_n, out_f = [], [], [], []


def add_v(p):
    out_v.append(p); return len(out_v)


def add_t(uv):
    out_t.append(uv); return len(out_t)


def add_n(n):
    out_n.append(n); return len(out_n)


def add_quad(material, pts, uvs, normal):
    """pts: 4 个 (x,y,z)；uvs: 4 个 (u,v)；normal: (nx,ny,nz)"""
    ni = add_n(normal)
    ids = []
    for p, uv in zip(pts, uvs):
        ids.append((add_v(p), add_t(uv), ni))
    out_f.append((material, ids))


# 1) 复用地面固定底座
for m, idx in base:
    ids = []
    for vi, ti, ni in idx:
        vk = add_v(vs[vi])
        tk = add_t(vts[ti] if ti >= 0 else (0.0, 0.0))
        nk = add_n(vns[ni] if ni >= 0 else (0.0, 0.0, 1.0))
        ids.append((vk, tk, nk))
    out_f.append((m, ids))


# 2) 新建八角立柱
def poly_prism(r, y0, y1, n=8, material='m_metal', cap_top=True, cap_bottom=False):
    ang = lambda i: i * 2.0 * math.pi / n
    ring0 = [(r * math.cos(ang(i)), y0, r * math.sin(ang(i))) for i in range(n)]
    ring1 = [(r * math.cos(ang(i)), y1, r * math.sin(ang(i))) for i in range(n)]
    for i in range(n):
        j = (i + 1) % n
        n0 = (math.cos(ang(i) + math.pi / n), 0.0, math.sin(ang(i) + math.pi / n))
        # 绕序必须与顶点法线（外法线）同向（几何法线 = (v1-v0)×(v2-v0)）。
        # 之前是 [ring0[i], ring0[j], ring1[j], ring1[i]]：几何法线朝内，和 vn 相反；
        # 在 Oculus/Iris 光影下被判定为背面 → 法线翻转 → 整根竖杆发黑。
        add_quad(material, [ring0[i], ring1[i], ring1[j], ring0[j]],
                 [(0, 1), (0, 0), (1, 0), (1, 1)], n0)
    if cap_top:
        for i in range(1, n - 1):
            ni = add_n((0.0, 1.0, 0.0))
            ids = []
            # +Y 法线：从上方看要逆时针（(0, i+1, i)），旧写法 (0, i, i+1) 几何法线朝下
            for k in (0, i + 1, i):
                ids.append((add_v(ring1[k]), add_t((0.5, 0.5)), ni))
            out_f.append((material, ids))
    if cap_bottom:
        for i in range(1, n - 1):
            ni = add_n((0.0, -1.0, 0.0))
            ids = []
            # -Y 法线：从下方看要逆时针（(0, i, i+1)）
            for k in (0, i, i + 1):
                ids.append((add_v(ring0[k]), add_t((0.5, 0.5)), ni))
            out_f.append((material, ids))


poly_prism(0.26, -0.10, 8.70, 8, 'm_metal', cap_top=True)   # 柱顶与最高横杆顶(8.5+0.2)平齐
poly_prism(0.33, 0.00, 0.50, 8, 'm_metal', cap_top=True, cap_bottom=True)


# 3) 新建横杆接头座（盒子）
def box(x0, y0, z0, x1, y1, z1, material='m_metal'):
    # 6 个面（外法线）
    def quad(a, b, c, d, n):
        add_quad(material, [a, b, c, d], [(0, 1), (1, 1), (1, 0), (0, 0)], n)

    quad((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1), (0, 0, 1))   # +Z
    quad((x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0), (0, 0, -1))  # -Z
    quad((x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0), (0, 1, 0))   # +Y
    quad((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1), (0, -1, 0))  # -Y
    quad((x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (1, 0, 0))   # +X
    quad((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0), (-1, 0, 0))  # -X


# 柱顶装饰帽

# ---------------- 写出 ----------------
lines = ['# 高速公路信息屏主杆（新）：地面固定底座复用 pole.obj，其余重建',
         'mtllib lupai_big.mtl']
for p in out_v:
    lines.append('v %.5f %.5f %.5f' % p)
for uv in out_t:
    lines.append('vt %.5f %.5f' % uv)
for n in out_n:
    lines.append('vn %.5f %.5f %.5f' % n)
cur = None
for m, ids in out_f:
    if m != cur:
        lines.append('usemtl %s' % m); cur = m
    lines.append('f ' + ' '.join('%d/%d/%d' % i for i in ids))

io.open(OUT, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
print('已生成', OUT, '顶点', len(out_v), '面', len(out_f))
