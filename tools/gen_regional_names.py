# -*- coding: utf-8 -*-
"""四地小号路名牌 OBJ。

尺寸取自 RoadNameReview-1227/studio.py 的 specs、board() 与各 pole() 分支。
模型原点在底座所占方块的地面中心：+Y 向上，+Z 是正面，+X 是牌面读者右。
牌面单张动态图上下分区：正面 v=0.001..0.499，背面 v=0.501..0.999。
"""
import math
from collections import Counter, OrderedDict
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
OUT_DIR = ROOT / "src/main/resources/assets/lupai/models/sign"
EPS = 0.001
HALF_SPAN = 0.5 - 2.0 * EPS
TAU = 2.0 * math.pi

# studio.py: ('jp',-3.45,2.35,1.81,480/1800,.046,.042) 等四行
SPECS = (
    ("jp", -3.45, 2.35, 1.81, 480 / 1800, 0.046, 0.042),
    ("hk", -1.15, 2.26, 1.94, 554 / 2383, 0.048, 0.035),
    ("us", 1.15, 2.43, 1.93, 380 / 1980, 0.026, 0.039),
    ("sh", 3.45, 2.11, 1.76, 464 / 1780, 0.077, 0.049),
)


def normalize(v):
    length = math.sqrt(sum(c * c for c in v))
    if length < 1e-12:
        raise ValueError("零长度向量")
    return tuple(c / length for c in v)


def cross(a, b):
    return (
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )


def dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


class Mesh:
    """全部面都为四边形，每个面自带位置、UV、平面法线。"""

    def __init__(self):
        self.faces = []

    def quad(self, material, points, uvs, normal=None):
        if material not in ("m_panel", "m_metal"):
            raise ValueError("未知材质 " + material)
        if len(points) != 4 or len(uvs) != 4:
            raise ValueError("只接受四顶点面")
        for i in range(4):
            for j in range(i + 1, 4):
                if all(abs(points[i][k] - points[j][k]) < 1e-10 for k in range(3)):
                    raise ValueError("四边形含重合顶点")
            if not all(0.0 <= c <= 1.0 for c in uvs[i]):
                raise ValueError("UV 越界: %r" % (uvs[i],))
        geo = cross(sub(points[1], points[0]), sub(points[2], points[0]))
        if math.sqrt(dot(geo, geo)) < 1e-10:
            raise ValueError("退化四边形")
        unit = normalize(geo)
        if normal is not None:
            if dot(unit, normal) < 0.995:
                raise ValueError("面绕序与法线方向不一致: %r vs %r" % (unit, normal))
            unit = normalize(normal)
        elif abs(dot(unit, sub(points[3], points[0]))) > 2e-5:
            raise ValueError("四边形不共面")
        self.faces.append((material, tuple((p, uv, unit) for p, uv in zip(points, uvs))))


def add_polygon_quads(mesh, material, ring, normal):
    """按 ObjModel.java 的多边形拆法预拆四边面，规避其三角形补退化点的规则。"""
    count = len(ring)
    if count < 4 or count % 2:
        raise ValueError("该拆法只接受偶数边且至少四边")
    for i in range(1, count - 1, 2):
        pick = (0, i, i + 1, min(i + 2, count - 1))
        if len(set(pick)) != 4:
            raise ValueError("拆出了退化四边形")
        mesh.quad(
            material,
            [ring[k][0] for k in pick],
            [ring[k][1] for k in pick],
            normal,
        )


def add_rod(mesh, p, q, radius, sides):
    """沿 p->q 的等边圆柱；面、端盖全部是四边形。"""
    axis_vec = sub(q, p)
    length = math.sqrt(dot(axis_vec, axis_vec))
    if length < 1e-9 or radius <= 0.0:
        raise ValueError("杆件尺寸非法")
    d = tuple(c / length for c in axis_vec)
    ref = (0.0, 1.0, 0.0) if abs(d[1]) < 0.9 else (1.0, 0.0, 0.0)
    u = normalize(cross(d, ref))
    v = cross(d, u)

    def ring(center):
        pts = []
        for k in range(sides):
            t = TAU * k / sides
            pts.append(tuple(
                center[j] + radius * (math.cos(t) * u[j] + math.sin(t) * v[j])
                for j in range(3)
            ))
        return pts

    def cap_uv(pt, center):
        dx = sub(pt, center)
        return (
            0.5 + dot(dx, u) / (radius * 2.0) * 0.96,
            0.5 + dot(dx, v) / (radius * 2.0) * 0.96,
        )

    low, high = ring(p), ring(q)
    for i in range(sides):
        j = (i + 1) % sides
        su = EPS + i / sides * (1.0 - 2.0 * EPS)
        eu = EPS + (i + 1) / sides * (1.0 - 2.0 * EPS)
        mesh.quad(
            "m_metal",
            [low[i], low[j], high[j], high[i]],
            [(su, 0.02), (eu, 0.02), (eu, 0.98), (su, 0.98)],
        )
    add_polygon_quads(mesh, "m_metal",
                      [(pt, cap_uv(pt, q)) for pt in high], d)
    add_polygon_quads(mesh, "m_metal",
                      [(low[k], cap_uv(low[k], p)) for k in reversed(range(sides))],
                      tuple(-c for c in d))


def add_box(mesh, center, size):
    cx, cy, cz = center
    sx, sy, sz = size
    x0, x1 = cx - sx / 2.0, cx + sx / 2.0
    y0, y1 = cy - sy / 2.0, cy + sy / 2.0
    z0, z1 = cz - sz / 2.0, cz + sz / 2.0
    uv = [(0.02, 0.02), (0.98, 0.02), (0.98, 0.98), (0.02, 0.98)]
    sides = (
        ([(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)], (0.0, 0.0, 1.0)),
        ([(x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)], (0.0, 0.0, -1.0)),
        ([(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)], (0.0, 1.0, 0.0)),
        ([(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)], (0.0, -1.0, 0.0)),
        ([(x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (x1, y0, z1)], (1.0, 0.0, 0.0)),
        ([(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)], (-1.0, 0.0, 0.0)),
    )
    for pts, normal in sides:
        mesh.quad("m_metal", pts, uv, normal)


def add_board(mesh, cx, zc, w, h, th, corner_r):
    """由 studio.py 的 28 点圆角轮廓挤出；正面 +Z，背面 -Z。"""
    outline = []
    for a, b, start_deg in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
        for j in range(7):
            t = math.radians(start_deg + 15 * j)
            u = a * (w / 2.0 - corner_r) + corner_r * math.cos(t)
            k = b * (h / 2.0 - corner_r) + corner_r * math.sin(t)
            outline.append((u, k))
    if len(outline) != 28:
        raise AssertionError("定稿每款轮廓为 28 点")

    def surf_uv(u, k, back):
        tx = (u + w / 2.0) / w
        ty = (h / 2.0 - k) / h
        if back:
            return (EPS + (1.0 - tx) * (1.0 - 2.0 * EPS),
                    0.5 + EPS + ty * HALF_SPAN)
        return EPS + tx * (1.0 - 2.0 * EPS), EPS + ty * HALF_SPAN

    front, back = [], []
    for u, k in outline:
        xy = (cx + u, zc + k)
        front.append(((xy[0], xy[1], th / 2.0), surf_uv(u, k, False)))
        back.append(((xy[0], xy[1], -th / 2.0), surf_uv(u, k, True)))

    add_polygon_quads(mesh, "m_panel", front, (0.0, 0.0, 1.0))
    add_polygon_quads(mesh, "m_panel", list(reversed(back)), (0.0, 0.0, -1.0))

    n = len(outline)
    for i in range(n):
        j = (i + 1) % n
        su = EPS + i / n * (1.0 - 2.0 * EPS)
        eu = EPS + (i + 1) / n * (1.0 - 2.0 * EPS)
        mesh.quad(
            "m_metal",
            [front[i][0], back[i][0], back[j][0], front[j][0]],
            [(su, 0.98), (su, 0.02), (eu, 0.02), (eu, 0.98)],
        )


def add_pole_foot(mesh, x, top_y, radius):
    """studio.py pole()：主杆、脚套、底板与四颗六角锚栓。"""
    add_rod(mesh, (x, 0.015, 0.0), (x, top_y, 0.0), radius, 16)
    add_rod(mesh, (x, 0.0, 0.0), (x, 0.14, 0.0), radius * 1.35, 16)
    add_box(mesh, (x, 0.014, 0.0), (0.225, 0.028, 0.225))
    for i in (-1, 1):
        for j in (-1, 1):
            px, pz = x + i * 0.081, j * 0.081
            add_rod(mesh, (px, 0.026, pz), (px, 0.045, pz), 0.013, 6)


def build(key, src_x, zc, w, k, th, corner_r):
    h = k * w
    bot, top = zc - h / 2.0, zc + h / 2.0
    mesh = Mesh()
    if key == "jp":
        # 日本：Blender 杆中心 x-4.436（牌外左侧 .081）；平移后杆 x=0、板在右。
        cx = w / 2.0 + 0.081
        add_board(mesh, cx, zc, w, h, th, corner_r)
        add_pole_foot(mesh, 0.0, top + 0.055, 0.051)
        add_rod(mesh, (0.0, top + 0.043, 0.0), (0.0, top + 0.077, 0.0), 0.057, 16)
        for yc in (zc - 0.15, zc + 0.15):
            add_rod(mesh, (0.0, yc - 0.024, 0.0), (0.0, yc + 0.024, 0.0), 0.059, 16)
            add_box(mesh, (0.077, yc, 0.0), (0.095, 0.033, 0.04))
            add_rod(mesh, (0.0, yc, 0.06), (0.0, yc, 0.067), 0.012, 6)
        for j in range(2):
            y0 = 0.16 + 0.042 * j
            add_rod(mesh, (0.0, y0, 0.0), (0.0, y0 + 0.017, 0.0), 0.054, 16)
    elif key == "hk":
        add_board(mesh, 0.0, zc, w, h, th, corner_r)
        for side in (-1, 1):
            cx = w * 0.34 * side
            add_pole_foot(mesh, cx, bot - 0.005, 0.037)
            add_rod(mesh, (cx, bot - 0.097, 0.0), (cx, bot + 0.002, 0.0), 0.044, 16)
            add_box(mesh, (cx, bot - 0.014, 0.0), (0.116, 0.031, 0.074))
    elif key == "us":
        add_board(mesh, 0.0, zc, w, h, th, corner_r)
        add_pole_foot(mesh, 0.0, bot - 0.035, 0.045)
        add_rod(mesh, (0.0, bot - 0.147, 0.0), (0.0, bot - 0.012, 0.0), 0.061, 16)
        add_box(mesh, (0.0, bot - 0.017, 0.0), (0.39, 0.043, 0.067))
        for side in (-1, 1):
            add_rod(mesh, (side * 0.135, bot - 0.016, 0.032),
                    (side * 0.135, bot - 0.016, 0.04), 0.0085, 6)
        for j in range(17):
            y = 0.26 + j * 0.103
            add_rod(mesh, (0.0, y, 0.043), (0.0, y, 0.046), 0.006, 8)
    elif key == "sh":
        add_board(mesh, 0.0, zc, w, h, th, corner_r)
        add_pole_foot(mesh, 0.0, bot - 0.20, 0.053)
        add_rod(mesh, (0.0, bot - 0.34, 0.0), (0.0, bot - 0.20, 0.0), 0.062, 16)
        for side in (-1, 1):
            add_rod(mesh, (0.0, bot - 0.235, 0.0),
                    (side * 0.38, bot - 0.012, 0.0), 0.024, 16)
            add_box(mesh, (side * 0.38, bot - 0.01, 0.0), (0.135, 0.024, 0.059))
        for j in range(3):
            y0 = bot - 0.38 + j * 0.025
            add_rod(mesh, (0.0, y0, 0.0), (0.0, y0 + 0.010, 0.0), 0.055, 16)
    else:
        raise ValueError(key)
    return mesh, h


def fmt(value, digits=7):
    text = ("%." + str(digits) + "f") % float(value)
    text = text.rstrip("0").rstrip(".")
    return "0" if text in ("", "-0") else text


def write_obj(path, key, mesh):
    vmap, uvmap, nmap = {}, {}, {}
    vlist, uvlist, nlist = [], [], []
    groups = OrderedDict((m, []) for m in ("m_panel", "m_metal"))

    def intern(table, items, value, digits):
        item = tuple(round(c, digits) for c in value)
        idx = table.get(item)
        if idx is None:
            idx = len(items) + 1
            table[item] = idx
            items.append(item)
        return idx

    for material, verts in mesh.faces:
        ids = []
        for p, uv, normal in verts:
            vi = intern(vmap, vlist, p, 7)
            ti = intern(uvmap, uvlist, uv, 7)
            ni = intern(nmap, nlist, normal, 6)
            ids.append("%d/%d/%d" % (vi, ti, ni))
        groups[material].append("f " + " ".join(ids))

    lines = [
        "# 四地小号路名牌 %s；定稿尺寸见 tools/gen_regional_names.py 的 SPECS" % key,
        "# 单位：方块；原点：地面方块中心；+Y 上，+Z 正面，+X 牌面读者右",
        "o sign_small_%s" % key,
    ]
    lines += ["v %s %s %s" % (fmt(p[0]), fmt(p[1]), fmt(p[2])) for p in vlist]
    lines += ["vt %s %s" % (fmt(t[0]), fmt(t[1])) for t in uvlist]
    lines += ["vn %s %s %s" % (fmt(n[0], 6), fmt(n[1], 6), fmt(n[2], 6)) for n in nlist]
    for material, rows in groups.items():
        if rows:
            lines.append("usemtl " + material)
            lines.extend(rows)
    path.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    return len(vlist), len(uvlist), len(nlist)


def check_mesh(mesh, key, h, zc, w, th):
    panel = [(p, uv, n) for m, verts in mesh.faces if m == "m_panel" for p, uv, n in verts]
    front = [(p, uv) for p, uv, n in panel if n[2] > 0.99]
    back = [(p, uv) for p, uv, n in panel if n[2] < -0.99]
    if len(front) + len(back) != len(panel) or not front or not back:
        raise AssertionError(key + ": m_panel 法线异常")
    xs = [p[0] for p, _, _ in panel]
    ys = [p[1] for p, _, _ in panel]
    zs = [p[2] for p, _, _ in panel]
    if abs(max(xs) - min(xs) - w) > 1e-6 or abs(max(ys) - min(ys) - h) > 1e-6:
        raise AssertionError(key + ": 牌面宽高不符")
    if abs((max(ys) + min(ys)) / 2.0 - zc) > 1e-6:
        raise AssertionError(key + ": 牌面中心高度不符")
    if abs(min(zs) + th / 2.0) > 1e-6 or abs(max(zs) - th / 2.0) > 1e-6:
        raise AssertionError(key + ": 牌体厚度不符")

    def ranges(pairs):
        return (min(uv[0] for _, uv in pairs), max(uv[0] for _, uv in pairs),
                min(uv[1] for _, uv in pairs), max(uv[1] for _, uv in pairs))

    fr, br = ranges(front), ranges(back)
    expect_f = (EPS, 1.0 - EPS, EPS, 0.5 - EPS)
    expect_b = (EPS, 1.0 - EPS, 0.5 + EPS, 1.0 - EPS)
    if any(abs(a - b) > 1e-6 for a, b in zip(fr, expect_f)):
        raise AssertionError(key + ": 正面 UV 区间错误 %r" % (fr,))
    if any(abs(a - b) > 1e-6 for a, b in zip(br, expect_b)):
        raise AssertionError(key + ": 背面 UV 区间错误 %r" % (br,))
    for p, uv, n in panel:
        x_norm = (p[0] - (min(xs) + max(xs)) / 2.0) / w
        if n[2] > 0 and abs(uv[0] - (0.5 + x_norm * (1.0 - 2 * EPS))) > 1e-6:
            raise AssertionError(key + ": 正面 UV 与 X 方向不一致")
        if n[2] < 0 and abs(uv[0] - (0.5 - x_norm * (1.0 - 2 * EPS))) > 1e-6:
            raise AssertionError(key + ": 背面未镜像，不能正读")
    if key == "jp" and abs((max(xs) + min(xs)) / 2.0 - (w / 2.0 + 0.081)) > 1e-6:
        raise AssertionError(key + ": 牌板不在杆右侧定稿位置")
    if key != "jp" and abs((max(xs) + min(xs)) / 2.0) > 1e-6:
        raise AssertionError(key + ": 牌板中心未对齐 x=0")


def main():
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for key, src_x, zc, w, k, th, r in SPECS:
        mesh, h = build(key, src_x, zc, w, k, th, r)
        check_mesh(mesh, key, h, zc, w, th)
        nv, nt, nn = write_obj(OUT_DIR / ("sign_small_%s.obj" % key), key, mesh)
        points = [p for _, verts in mesh.faces for p, _, _ in verts]
        bounds = tuple((min(p[i] for p in points), max(p[i] for p in points)) for i in range(3))
        mats = Counter(m for m, _ in mesh.faces)
        print("%s: 宽=%.7f 高=%.7f 板底=%.7f 板顶=%.7f 厚=%.7f" % (key, w, h, zc - h / 2, zc + h / 2, th))
        print("  quads=%d m_panel=%d m_metal=%d  v=%d vt=%d vn=%d" %
              (len(mesh.faces), mats["m_panel"], mats["m_metal"], nv, nt, nn))
        print("  bounds X[%.7f, %.7f] Y[%.7f, %.7f] Z[%.7f, %.7f]" %
              (bounds[0][0], bounds[0][1], bounds[1][0], bounds[1][1], bounds[2][0], bounds[2][1]))


if __name__ == "__main__":
    main()
