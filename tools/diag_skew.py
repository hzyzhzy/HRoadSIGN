# -*- coding: utf-8 -*-
"""量车流路网「歪」的程度：每条 route 的中间点偏离「首尾连线」多少。

如果偏离很大，说明中心校准（_shift_pts_weighted 沿法线平移）把路中间推歪了 ——
端点钉在 howtogo 节点上、中间被推出去，视觉上整条路就是斜的。

用法: python tools/diag_skew.py <howtogo json> <traffic json>
"""
import json
import math
import sys

JS = sys.argv[1]
TJ = sys.argv[2]

htg = json.load(open(JS, encoding="utf-8"))
segs = {("howtogo_%d" % s["id"]): s for s in htg["segments"]}
nodes = {n["id"]: n for n in htg["nodes"]}
tj = json.load(open(TJ, encoding="utf-8"))

rows = []
for r in tj["routes"]:
    pts = r["points"]
    if len(pts) < 3:
        continue
    ax, az = pts[0][0], pts[0][2]
    bx, bz = pts[-1][0], pts[-1][2]
    vx, vz = bx - ax, bz - az
    L = math.hypot(vx, vz)
    if L < 1e-6:
        continue
    # 单位法线
    nx, nz = -vz / L, vx / L
    worst = 0.0
    worst_i = -1
    signed = 0.0
    for i, p in enumerate(pts):
        d = (p[0] - ax) * nx + (p[2] - az) * nz
        if abs(d) > abs(worst):
            worst = d
            worst_i = i
    if abs(worst) > abs(signed):
        signed = worst
    rows.append((abs(worst), signed, r["id"], L, worst_i, len(pts), r.get("width"),
                 r.get("lanes_per_direction")))

rows.sort(reverse=True)
print("route 总数: %d（点数 >= 3 的 %d 条）" % (len(tj["routes"]), len(rows)))
print()
print("偏离首尾连线 > 6 格的 route 数: %d" % sum(1 for r in rows if r[0] > 6))
print("偏离 > 3 格的 route 数: %d" % sum(1 for r in rows if r[0] > 3))
print("偏离 > 1.5 格的 route 数: %d" % sum(1 for r in rows if r[0] > 1.5))
print()
print("%-16s %8s %8s %6s %5s %6s %s" % ("id", "偏离", "带符号", "段长", "点", "宽/车道", "howtogo 端点"))
print("-" * 92)
for dev, signed, rid, L, wi, n, w, lanes in rows[:20]:
    s = segs.get(rid)
    extra = ""
    if s:
        a = nodes.get(s["from"], {})
        b = nodes.get(s["to"], {})
        extra = "(%s,%s)->(%s,%s)" % (a.get("x"), a.get("z"), b.get("x"), b.get("z"))
    print("%-16s %8.1f %8.1f %6.0f %5d %6s %s"
          % (rid, dev, signed, L, n, "%s/%s" % (w, lanes), extra))

# 分布
print()
buckets = {}
for dev, *_ in rows:
    k = int(dev // 2) * 2
    buckets[k] = buckets.get(k, 0) + 1
print("偏离分档（格）:", dict(sorted(buckets.items())))
