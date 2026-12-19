# -*- coding: utf-8 -*-
"""诊断高速公路的车道识别链条：逐格横穿 → 划线位置 → 虚/实分类 → 合并 → lanes。

用法: python tools/diag_highway.py <saves> <howtogo json> <段id 或 x,z>
例:   python tools/diag_highway.py "...\saves\SKIsXZvIFwA=" "...\minecraft_overworld.json" 29
      python tools/diag_highway.py "...\saves\SKIsXZvIFwA=" "...\minecraft_overworld.json" 4001,647
"""
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
MAIN = os.path.join(HERE, "howtogo2traffic.py")

SAVES = sys.argv[1]
SRC = sys.argv[2]
TARGET = sys.argv[3]

sys.argv = [MAIN, SAVES, SRC, os.path.join(HERE, "_diag_out.json"), "SKIsXZvIFwA="]

# 只执行主脚本的「函数区」（到 PROF 定义之前），拿到 NBT 读取与标线扫描函数，
# 不触发整段转换。
_src = open(MAIN, encoding="utf-8").read()
_head = _src[:_src.index("PROF = {")]
G = {"__name__": "howtogo2traffic_head", "__file__": MAIN}
exec(compile(_head, MAIN, "exec"), G)

_block_state_at = G["_block_state_at"]
scan_lane_marks = G["scan_lane_marks"]
classify_marks = G["classify_marks"]
has_road_fence = G["has_road_fence"]
measure_width = G["measure_width"]
_surface = G["_surface"]
_col_ash = G["column_asphalt_levels"]


def names_at(x, z, y):
    st = _block_state_at(x, z, y)
    return st.get("Name", "") if st else ""


def short(n):
    if not n:
        return "·"
    if n.startswith("yuushya:asphalt"):
        return "#"
    if n.startswith("yuushya:road_marking_arrow"):
        return "A"
    if n.startswith("yuushya:road_marking"):
        return "="
    if "road_fence" in n:
        return "F"
    if n == "minecraft:air" or n == "minecraft:cave_air":
        return " "
    return n.split(":")[-1][:1].lower()


d = json.load(open(SRC, encoding="utf-8"))
segs = d["segments"]

if "," in TARGET:
    px, pz = (float(v) for v in TARGET.split(","))
    cx, cz = px, pz
    seg = None
    best = 1e9
    for s in segs:
        mx = (s["xs"][0] + s["xs"][-1]) / 2.0
        mz = (s["zs"][0] + s["zs"][-1]) / 2.0
        dist = math.hypot(mx - cx, mz - cz)
        if dist < best:
            best, seg = dist, s
    print("按坐标最接近的段: id=%s %s (中点距离 %.1f)" % (seg["id"], seg["name"], best))
else:
    sid = int(TARGET)
    seg = next(s for s in segs if s["id"] == sid)

x0, z0 = seg["xs"][0], seg["zs"][0]
x1, z1 = seg["xs"][-1], seg["zs"][-1]
fx, fz = (x0 + x1) / 2.0, (z0 + z1) / 2.0
dx, dz = x1 - x0, z1 - z0
L = math.hypot(dx, dz)
if L < 1e-6:
    nx, nz, tx, tz = 1.0, 0.0, 0.0, 1.0
else:
    nx, nz = -dz / L, dx / L
    tx, tz = dx / L, dz / L

print("=" * 78)
print("段 id=%s  名称=%s  等级=%s  layer=%s  direction=%s  oneWay=%s"
      % (seg["id"], seg["name"], seg["roadClass"], seg.get("layer"), seg.get("direction"), seg.get("oneWay")))
print("端点 (%d,%d) -> (%d,%d)  长度 %.1f  中点 (%.1f,%.1f)" % (x0, z0, x1, z1, L, fx, fz))
print("法线 (%.2f,%.2f)  切线 (%.2f,%.2f)" % (nx, nz, tx, tz))

surf = _surface(int(round(fx)), int(round(fz)))
print("中点地表 y=%s" % surf)

# 找中点列上所有沥青层
levels = _col_ash(fx, fz, (surf or 80) + 4)
print("中点列沥青层 y =", levels)

cand_y = levels if levels else ([surf - 1] if surf else [])
for road_y in cand_y:
    print()
    print("-" * 78)
    print(">>> 设 road_y = %d  （沥青顶）" % road_y)
    for probe_y in (road_y + 2, road_y + 1, road_y, road_y - 1, road_y - 2, road_y - 3):
        row = []
        for k in range(-34, 35):
            row.append(short(names_at(int(round(fx + nx * k)), int(round(fz + nz * k)), probe_y)))
        print("  y=%d |%s|" % (probe_y, "".join(row)))
        print("        " + "".join(str(abs(k) % 10) if k % 5 == 0 else " " for k in range(-34, 35)))

    marks = scan_lane_marks(fx, fz, nx, nz, road_y, half=32)
    print("  scan_lane_marks -> %s" % (marks,))
    if not marks:
        for h in (20, 40, 60):
            print("  护栏 half=%d -> %s" % (h, has_road_fence(fx, fz, nx, nz, road_y, half=h)))
        continue

    cls = classify_marks(fx, fz, nx, nz, tx, tz, road_y, marks)
    print("  分类 (k, ratio, 实线?):")
    for k, solid in cls:
        print("     k=%+4d  %s" % (k, "实线" if solid else "虚线"))

    merged = []
    for k in sorted(marks):
        if not merged or k - merged[-1] >= 4:
            merged.append(k)
    print("  合并(间距<4) -> %s   共 %d 条" % (merged, len(merged)))

    mcls = [(k, s) for k, s in cls if k in merged]
    normal = 0
    detail = []
    for i in range(len(mcls) - 1):
        a, b = mcls[i], mcls[i + 1]
        both = a[1] and b[1]
        if not both:
            normal += 1
        detail.append("(k%+d%s)~%dg~(%+d%s)%s"
                      % (a[0], "实" if a[1] else "虚", b[0] - a[0], b[0], "实" if b[1] else "虚",
                         " [双实线,不计]" if both else ""))
    for dd in detail:
        print("    ", dd)
    print("  normal(非双实线相邻对) = %d" % normal)

    for ow in (True, False):
        if normal >= 2:
            v = max(1, min(8, normal if ow else (normal + 1) // 2))
            print("  若 one_way=%-5s -> lanes=%d" % (ow, v))

    for h in (20, 40, 60):
        print("  护栏 half=%d -> %s" % (h, has_road_fence(fx, fz, nx, nz, road_y, half=h)))

    w = measure_width(int(round(fx)), int(round(fz)), nx, nz, span=30)
    print("  measure_width -> %s" % (w,))
    span_w = merged[-1] - merged[0] + 4
    print("  划线跨度+4 = %d" % span_w)

print()
print("=" * 78)
print("提示：若上面 y=road_y 那一行看不到 = / A（划线/箭头），说明沥青顶选错了层。")
