# -*- coding: utf-8 -*-
"""检查车流数据在「路口节点」处的 y 是否连续。

「车在路口内凭空消失/出现」的直接成因就是：相邻两条 route 在共享节点处的
路面高度对不上 —— 一条在 70、另一条在 84，于是 A 段的车开到端头就没了，
B 段的车在 14 格高的地方重新冒出来。

用法: python tools/diag_join.py <howtogo json> <traffic json> [容差,默认2]
"""
import json
import math
import sys

JS = sys.argv[1]
TJ = sys.argv[2]
TOL = float(sys.argv[3]) if len(sys.argv) > 3 else 2.0

d = json.load(open(JS, encoding="utf-8"))
nodes = {n["id"]: n for n in d["nodes"]}
segs = d["segments"]

tj = json.load(open(TJ, encoding="utf-8"))
routes = {r["id"]: r for r in tj["routes"]}


def end_y(route, nx, nz):
    """取该 route 两端里离节点 (nx,nz) 更近的那一端的 y。"""
    pts = route["points"]
    a, b = pts[0], pts[-1]
    da = (a[0] - nx) ** 2 + (a[2] - nz) ** 2
    db = (b[0] - nx) ** 2 + (b[2] - nz) ** 2
    return (a[1], "首") if da <= db else (b[1], "尾")


# 节点 -> [(段id, y, 端)]
node_ends = {}
missing = 0
for s in segs:
    rid = "howtogo_%d" % s["id"]
    r = routes.get(rid)
    if r is None:
        missing += 1
        continue
    for nid in (s["from"], s["to"]):
        n = nodes.get(nid)
        if n is None:
            continue
        y, which = end_y(r, n["x"], n["z"])
        node_ends.setdefault(nid, []).append((s["id"], y, which, s.get("name") or "", s.get("y")))

print("段 %d 条，其中未生成 route 的 %d 条" % (len(segs), missing))

bad = []
for nid, lst in node_ends.items():
    ys = [t[1] for t in lst]
    if len(ys) < 2:
        continue
    spread = max(ys) - min(ys)
    if spread > TOL:
        bad.append((spread, nid, lst))

bad.sort(reverse=True)
print("进出段 y 落差 > %.1f 的节点数: %d / %d" % (TOL, len(bad), len(node_ends)))

n = nodes
for spread, nid, lst in bad[:20]:
    nd = n.get(nid, {})
    print("  节点 %-5s (%s,%s) 落差 %.0f" % (nid, nd.get("x"), nd.get("z"), spread))
    for sid, y, which, nm, sy in sorted(lst, key=lambda t: t[1]):
        print("     段 %-6s y=%-6.0f %s  %-14s (howtogo段y=%s)" % (sid, y, which, nm, sy))

# 汇总：落差分布
from collections import Counter
c = Counter(int(round(sp)) for sp, _, _ in bad)
print()
print("落差分档:", dict(sorted(c.items())))

# ---------------------------------------------------------------- 端点 x/z 连续性
# 「车凭空消失」也可能是<b>平面</b>上接不上：applied_shift（中心校准）会整段平移，
# 连端点一起移，于是相邻两段的端点错开，车走到一段的端头就没了。
print()
print("=" * 70)
print("端点 x/z 连续性")
bad_geo = []
for nid, lst in node_ends.items():
    nd = nodes.get(nid)
    if nd is None or len(lst) < 2:
        continue
    pts = []
    for sid, y, which, nm, sy in lst:
        r = routes.get("howtogo_%d" % sid)
        if r is None:
            continue
        a, b = r["points"][0], r["points"][-1]
        da = (a[0] - nd["x"]) ** 2 + (a[2] - nd["z"]) ** 2
        db = (b[0] - nd["x"]) ** 2 + (b[2] - nd["z"]) ** 2
        p = a if da <= db else b
        pts.append((sid, p[0], p[2], nm))
    if len(pts) < 2:
        continue
    xs = [t[1] for t in pts]
    zs = [t[2] for t in pts]
    spread = max(max(xs) - min(xs), max(zs) - min(zs))
    if spread > 0.6:
        bad_geo.append((spread, nid, pts))

bad_geo.sort(reverse=True)
print("端点平面错开 > 0.6 格的节点数: %d / %d" % (len(bad_geo), len(node_ends)))
for spread, nid, pts in bad_geo[:15]:
    nd = nodes.get(nid, {})
    print("  节点 %-5s (%s,%s) 错开 %.1f 格" % (nid, nd.get("x"), nd.get("z"), spread))
    for sid, x, z, nm in pts:
        print("     段 %-6s (%8.2f,%8.2f) %s" % (sid, x, z, nm))