# -*- coding: utf-8 -*-
"""沿一条段逐点采样，看它在存档里到底有没有路面（判断「直线插值跑偏」还是「路没建」）。

用法: python tools/diag_along.py <saves> <howtogo json> <段id> [步长]
"""
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
MAIN = os.path.join(HERE, "howtogo2traffic.py")

SAVES = sys.argv[1]
SRC = sys.argv[2]
SID = int(sys.argv[3])
STEP = float(sys.argv[4]) if len(sys.argv) > 4 else 64.0

sys.argv = [MAIN, SAVES, SRC, os.path.join(HERE, "_diag_out.json"), "SKIsXZvIFwA="]
_src = open(MAIN, encoding="utf-8").read()
_head = _src[:_src.index("PROF = {")]
G = {"__name__": "pre", "__file__": MAIN}
exec(compile(_head, MAIN, "exec"), G)

_surface = G["_surface"]
_col_ash = G["column_asphalt_levels"]
_block_state_at = G["_block_state_at"]
_fence = G["has_road_fence"]

d = json.load(open(SRC, encoding="utf-8"))
s = next(x for x in d["segments"] if x["id"] == SID)
x0, z0 = s["xs"][0], s["zs"][0]
x1, z1 = s["xs"][-1], s["zs"][-1]
L = math.hypot(x1 - x0, z1 - z0)
nx, nz = -((z1 - z0) / L), (x1 - x0) / L
print("段 id=%d  %s  长 %.0f  (%d,%d)->(%d,%d)" % (SID, s.get("name"), L, x0, z0, x1, z1))

n = max(2, int(L / STEP) + 1)
print("%6s %9s %9s %6s %-6s %s" % ("t", "x", "z", "地表", "沥青", "该列方块(最高3格)"))
print("-" * 88)
hit = 0
for i in range(n):
    t = i / (n - 1.0)
    px = x0 + (x1 - x0) * t
    pz = z0 + (z1 - z0) * t
    ix, iz = int(round(px)), int(round(pz))
    sy = _surface(ix, iz)
    lv = _col_ash(px, pz, (sy or 80) + 4) if sy is not None else []
    if lv:
        hit += 1
    # 该列最高的三个非空气方块
    names = []
    if sy is not None:
        for y in range(sy + 1, sy - 5, -1):
            st = _block_state_at(ix, iz, y)
            nm = st.get("Name", "") if st else ""
            if nm and nm != "minecraft:air" and nm != "minecraft:cave_air":
                names.append("%d:%s" % (y, nm.split(":")[-1][:18]))
            if len(names) >= 3:
                break
    print("%6.2f %9d %9d %6s %-6s %s"
          % (t, ix, iz, sy, (str(lv[0]) if lv else "-"), " ".join(names) or "(空)"))

print()
print("有沥青的点: %d / %d" % (hit, n))
