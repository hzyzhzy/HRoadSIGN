# -*- coding: utf-8 -*-
"""把高速信息屏的渲染几何导出为 Blockbench .bbmodel（默认横杆长 9），放到桌面精修。

v2（用户 2026-12-18 反馈）：
  - 之前 (12-y)*16 把模型翻倒了 → 不再翻转，直接 y*16（Blockbench 的 Y 是向上的）
  - 之前整个模型是一个 mesh → 现在按结构拆成 17 个独立元素（outliner 里可逐个选中）：
      pole_near_base/shaft, pole_far_base/shaft,
      collar_near, collar_far,
      arm, chord_lower,
      truss_vertical, truss_diagonal,
      brace_near, brace_far,
      screen_bezel, screen_back, screen_bottom_rail,
      screen_rods, screen_rod_braces, screen_back_ribs,
      railing_left, railing_right
  坐标：x_bb = x*16, y_bb = y*16, z_bb = z*16。
"""
import io, json, math, uuid, base64

OUT = r'E:\Desktop\高速信息屏.bbmodel'
OBJ = r'src\main\resources\assets\lupai\models\sign\info_pole.obj'
TEX_METAL = r'src\main\resources\assets\lupai\textures\sign\metal.png'

LEN = 9
ARM_Y = 8.5
JOINT_RIGHT_X = 0.58
SIDES = 8

verts = {}
vindex = {}
groups = []          # [(name, [ (ids, uv), ... ]), ...]
group_map = {}
cur = None


def set_group(name):
    global cur
    if name not in group_map:
        group_map[name] = []
        groups.append((name, group_map[name]))
    cur = group_map[name]


def bb(x, y, z):
    return (round(x * 16, 3), round(y * 16, 3), round(z * 16, 3))


def add_v(x, y, z):
    key = (round(x, 4), round(y, 4), round(z, 4))
    if key not in vindex:
        vindex[key] = str(len(vindex))
        verts[vindex[key]] = bb(x, y, z)
    return vindex[key]


def face(pts):
    ids = [add_v(*p) for p in pts]
    cur.append((ids, [0, 0, 16, 16]))


def box(x0, y0, z0, x1, y1, z1):
    face([(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)])
    face([(x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)])
    face([(x0, y0, z0), (x0, y1, z0), (x0, y1, z1), (x0, y0, z1)])
    face([(x1, y0, z1), (x1, y1, z1), (x1, y1, z0), (x1, y0, z0)])
    face([(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)])
    face([(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)])


def coneX(x0, x1, yc, r0, r1):
    for i in range(SIDES):
        a0 = i * 2.0 * math.pi / SIDES
        a1 = (i + 1) * 2.0 * math.pi / SIDES
        c0, s0 = math.cos(a0), math.sin(a0)
        c1, s1 = math.cos(a1), math.sin(a1)
        face([(x0, yc + r0 * c0, r0 * s0), (x1, yc + r1 * c0, r1 * s0),
              (x1, yc + r1 * c1, r1 * s1), (x0, yc + r0 * c1, r0 * s1)])


def coneY(y0, y1, xc, zc, r):
    for i in range(SIDES):
        a0 = i * 2.0 * math.pi / SIDES
        a1 = (i + 1) * 2.0 * math.pi / SIDES
        c0, s0 = math.cos(a0), math.sin(a0)
        c1, s1 = math.cos(a1), math.sin(a1)
        face([(xc + r * c0, y0, zc + r * s0), (xc + r * c0, y1, zc + r * s0),
              (xc + r * c1, y1, zc + r * s1), (xc + r * c1, y0, zc + r * s1)])
    for i in range(SIDES):
        a0 = i * 2.0 * math.pi / SIDES
        a1 = (i + 1) * 2.0 * math.pi / SIDES
        c0, s0 = math.cos(a0), math.sin(a0)
        c1, s1 = math.cos(a1), math.sin(a1)
        face([(xc, y1, zc), (xc + r * c0, y1, zc + r * s0),
              (xc + r * c1, y1, zc + r * s1), (xc + r * c1, y1, zc + r * s1)])
        face([(xc, y0, zc), (xc + r * c1, y0, zc + r * s1),
              (xc + r * c0, y0, zc + r * s0), (xc + r * c0, y0, zc + r * s0)])


def beam(ax, ay, az, bx, by, bz, r):
    dx, dy, dz = bx - ax, by - ay, bz - az
    ln = math.sqrt(dx * dx + dy * dy + dz * dz)
    if ln < 1e-4:
        return
    dx /= ln; dy /= ln; dz /= ln
    rx, ry, rz = (0.0, 0.0, 1.0) if abs(dz) <= 0.9 else (0.0, 1.0, 0.0)
    sx = dy * rz - dz * ry
    sy = dz * rx - dx * rz
    sz = dx * ry - dy * rx
    sl = math.sqrt(sx * sx + sy * sy + sz * sz)
    if sl < 1e-5:
        return
    sx /= sl; sy /= sl; sz /= sl
    tx = dy * sz - dz * sy
    ty = dz * sx - dx * sz
    tz = dx * sy - dy * sx
    a, b = [], []
    for i in range(4):
        sgS = 1 if (i == 0 or i == 3) else -1
        sgT = 1 if i < 2 else -1
        a.append((ax + sx * r * sgS + tx * r * sgT, ay + sy * r * sgS + ty * r * sgT,
                  az + sz * r * sgS + tz * r * sgT))
        b.append((bx + sx * r * sgS + tx * r * sgT, by + sy * r * sgS + ty * r * sgT,
                  bz + sz * r * sgS + tz * r * sgT))
    for i in range(4):
        j = (i + 1) % 4
        face([a[i], b[i], b[j], a[j]])


def parse_obj(path):
    vs, fs = [], []
    for line in io.open(path, encoding='utf-8', errors='replace'):
        if line.startswith('v '):
            a = line.split(); vs.append((float(a[1]), float(a[2]), float(a[3])))
        elif line.startswith('f '):
            fs.append([int(t.split('/')[0]) - 1 for t in line.split()[1:]])
    return vs, fs


def draw_pole_faces(vs, fs, dx, base_group, shaft_group):
    """把主杆 obj 的面按 Y<=0.05（地面底座）和以上（柱身）分到两个元素"""
    for f in fs:
        pts = [(vs[i][0] + dx, vs[i][1], vs[i][2]) for i in f]
        ymax = max(p[1] for p in pts)
        set_group(base_group if ymax <= 0.05 else shaft_group)
        face(pts)


# ---------- 几何（与 Java 渲染器一致） ----------
pv, pf = parse_obj(OBJ)
farPoleX = -(LEN + 0.9)

draw_pole_faces(pv, pf, 0.0, 'pole_near_base', 'pole_near_shaft')
draw_pole_faces(pv, pf, farPoleX, 'pole_far_base', 'pole_far_shaft')

set_group('collar_near')
coneY(ARM_Y - 0.34, ARM_Y + 0.20, 0.0, 0.0, 0.34)
set_group('collar_far')
coneY(ARM_Y - 0.34, ARM_Y + 0.20, farPoleX, 0.0, 0.34)

ax0 = 0.30
ax1 = farPoleX - 0.30
set_group('arm')
coneX(ax0, ax1, ARM_Y, 0.20, 0.20)   # 两端同半径

LOWER_Y = 7.15
set_group('chord_lower')
coneX(ax0, ax1, LOWER_Y, 0.12, 0.10)

set_group('truss_vertical')
tx = ax0 - 0.6
while tx > ax1 + 0.4:
    box(tx - 0.035, LOWER_Y, -0.035, tx + 0.035, ARM_Y, 0.035)
    tx -= 1.6

set_group('truss_diagonal')
down = True
tx = ax0 - 0.6
while tx > ax1 + 0.4 + 1.6:
    nx2 = tx - 1.6
    y1a, y2a = (ARM_Y, LOWER_Y) if down else (LOWER_Y, ARM_Y)
    beam(tx, y1a, 0, nx2, y2a, 0, 0.035)
    down = not down
    tx -= 1.6

set_group('brace_near')
beam(-0.10, LOWER_Y, 0, -2.0, ARM_Y, 0, 0.04)
set_group('brace_far')
beam(farPoleX + 0.10, LOWER_Y, 0, farPoleX + 2.0, ARM_Y, 0, 0.04)

# 屏幕
armCenter = farPoleX * 0.5
w = max(2.4, min(LEN * 0.55, 12.0))
x0, x1 = armCenter - w / 2, armCenter + w / 2
y0, y1 = 8.85, 8.85 + 1.45
zf, zb = 0.20, 0.12

set_group('screen_bezel')
box(x0 - 0.06, y0 - 0.06, zb - 0.01, x1 + 0.06, y1 + 0.06, zf + 0.004)

set_group('screen_back')
face([(x1, y0, zb), (x0, y0, zb), (x0, y1, zb), (x1, y1, zb)])

set_group('screen_bottom_rail')
box(x0 - 0.02, y0 - 0.12, zb - 0.03, x1 + 0.02, y0 - 0.02, zf)

set_group('screen_rods')
for tx2 in (x0 + 0.35, x1 - 0.35):
    box(tx2 - 0.055, ARM_Y - 0.16, -0.17, tx2 + 0.055, ARM_Y + 0.16, 0.17)
    box(tx2 - 0.045, ARM_Y + 0.16, zb - 0.01, tx2 + 0.045, y0 - 0.10, zf)

set_group('screen_rod_braces')
beam(x0 + 0.35, ARM_Y + 0.12, 0.14, x0 + 1.15, y0 - 0.08, 0.14, 0.025)
beam(x1 - 0.35, ARM_Y + 0.12, 0.14, x1 - 1.15, y0 - 0.08, 0.14, 0.025)

set_group('screen_back_ribs')
box(x0 + 0.15, y0 + 0.25, zb - 0.05, x1 - 0.15, y0 + 0.33, zb)
box(x0 + 0.15, y1 - 0.35, zb - 0.05, x1 - 0.15, y1 - 0.27, zb)


def railing(group_name, xa, xb):
    set_group(group_name)
    if xb - xa < 0.25:
        return
    top, mid, bot = 9.55, 9.10, 8.72
    beam(xa, top, 0, xb, top, 0, 0.025)
    beam(xa, mid, 0, xb, mid, 0, 0.02)
    n = max(1, round((xb - xa) / 0.8))
    for i in range(n + 1):
        x = xa + (xb - xa) * i / n
        box(x - 0.02, bot, -0.02, x + 0.02, top, 0.02)


railing('railing_left', farPoleX + 0.35, x0 - 0.10)
railing('railing_right', x1 + 0.10, -0.35)

# ---------- 写 bbmodel ----------
img64 = base64.b64encode(open(TEX_METAL, 'rb').read()).decode()
elements = []
children = []
for name, flist in groups:
    if not flist:
        continue
    eu = str(uuid.uuid4())
    children.append(eu)
    used = set()
    for ids, uv in flist:
        used.update(ids)
    elements.append({
        "name": name,
        "type": "mesh",
        "uuid": eu,
        "origin": [0, 0, 0],
        "vertices": {k: verts[k] for k in used},
        "faces": {str(i): {"vertices": ids, "uv": uv} for i, (ids, uv) in enumerate(flist)},
        "visibility": True,
    })

model = {
    "meta": {"format_version": "4.5", "model_format": "free", "box_uv": False},
    "name": "highway_info_screen",
    "resolution": {"width": 16, "height": 16},
    "elements": elements,
    "outliner": [{
        "name": "highway_info_screen",
        "origin": [0, 0, 0],
        "uuid": str(uuid.uuid4()),
        "children": children,
    }],
    "textures": [{
        "name": "metal.png",
        "id": "0",
        "uuid": str(uuid.uuid4()),
        "source": "data:image/png;base64," + img64,
    }],
}
io.open(OUT, 'w', encoding='utf-8').write(json.dumps(model, ensure_ascii=False))
print('已写出', OUT, '元素', len(elements), '顶点', len(verts))
for n, f in groups:
    print('  %-20s %d 面' % (n, len(f)))
