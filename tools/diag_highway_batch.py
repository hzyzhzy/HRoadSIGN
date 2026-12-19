# -*- coding: utf-8 -*-
"""批量扫描所有高速段的车道识别依据：划线数 / 虚实分类 / 是否有护栏 / 实测宽度。

用法: python tools/diag_highway_batch.py <saves> <howtogo json> [等级过滤,默认HIGHWAY]
"""
import json
import math
import os
import sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
MAIN = os.path.join(HERE, "howtogo2traffic.py")

SAVES = sys.argv[1]
SRC = sys.argv[2]
FILTER = sys.argv[3] if len(sys.argv) > 3 else "HIGHWAY"

sys.argv = [MAIN, SAVES, SRC, os.path.join(HERE, "_diag_out.json"), "SKIsXZvIFwA="]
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
collect_arrow_dirs = G["collect_arrow_dirs"]

d = json.load(open(SRC, encoding="utf-8"))
allsegs = [s for s in d["segments"] if s["roadClass"] == FILTER]
print("过滤 %s -> %d 段" % (FILTER, len(allsegs)))

rows = []
for s in allsegs:
    x0, z0 = s["xs"][0], s["zs"][0]
    x1, z1 = s["xs"][-1], s["zs"][-1]
    fx, fz = (x0 + x1) / 2.0, (z0 + z1) / 2.0
    dx, dz = x1 - x0, z1 - z0
    L = math.hypot(dx, dz)
    if L < 1.0:
        continue
    nx, nz = -dz / L, dx / L
    tx, tz = dx / L, dz / L

    surf = _surface(int(round(fx)), int(round(fz)))
    if surf is None:
        rows.append(dict(s=s, L=L, w=None, marks=0, normal=0, fence=False,
                         arrows=0, road_y=None, note="无地表"))
        continue
    levels = _col_ash(fx, fz, surf + 4)
    road_y = levels[0] if levels else surf - 1

    marks = scan_lane_marks(fx, fz, nx, nz, road_y, half=32)
    arrows = collect_arrow_dirs(fx, fz, nx, nz, road_y)
    fence = has_road_fence(fx, fz, nx, nz, road_y, half=40)
    w = measure_width(int(round(fx)), int(round(fz)), nx, nz, span=30)

    normal = 0
    merged = []
    for k in sorted(marks):
        if not merged or k - merged[-1] >= 4:
            merged.append(k)
    if merged:
        cls = classify_marks(fx, fz, nx, nz, tx, tz, road_y, merged)
        for i in range(len(cls) - 1):
            if not (cls[i][1] and cls[i + 1][1]):
                normal += 1

    note = ""
    if not marks:
        note = "无划线"
    elif normal < 2:
        note = "划线不足(normal=%d)" % normal

    rows.append(dict(s=s, L=L, w=w, marks=len(merged), normal=normal,
                     fence=fence, arrows=len(arrows), road_y=road_y, note=note))

print()
print("%-6s %-22s %5s %5s %6s %5s %5s %-14s" %
      ("id", "名称", "长", "宽", "划线", "normal", "护栏", "备注"))
print("-" * 82)
for r in rows:
    print("%-6s %-22s %5.0f %5s %6d %5d %5s %-14s" % (
        r["s"]["id"], (r["s"].get("name") or "")[:22], r["L"],
        (r["w"][0] if isinstance(r["w"], tuple) else r["w"]) if r["w"] is not None else "-", r["marks"], r["normal"],
        "有" if r["fence"] else "", r["note"]))

print()
print("=" * 82)
noman = sum(1 for r in rows if r["note"] == "无划线")
fill = Counter(r["note"] or "可判定" for r in rows)
print("总段数 %d：%s" % (len(rows), dict(fill)))

ok = [r for r in rows if not r["note"]]
print()
print("【可判定段（有划线且 normal>=2）】共 %d 段" % len(ok))
if ok:
    print("  normal 分布:", dict(Counter(r["normal"] for r in ok)))
    print("  车道线推算 lanes 分布(按双向):",
          dict(Counter(max(1, min(8, (r["normal"] + 1) // 2)) for r in ok)))
    print("  车道线推算 lanes 分布(按单向):",
          dict(Counter(max(1, min(8, r["normal"])) for r in ok)))
    print("  护栏检出:", sum(1 for r in ok if r["fence"]), "/", len(ok))
    print("  宽度分布:", dict(Counter(r["w"][0] if isinstance(r["w"], tuple) else r["w"] for r in ok)))

print()
print("【无划线段】共 %d 段 —— 只能靠宽度" % noman)
if noman:
    print("  宽度分布:", dict(Counter(r["w"][0] if isinstance(r["w"], tuple) else r["w"] for r in rows if r["note"] == "无划线")))
    print("  名称 TOP:", Counter((r["s"].get("name") or "(无名)")[:12] for r in rows if r["note"] == "无划线").most_common(8))
