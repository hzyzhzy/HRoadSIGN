# -*- coding: utf-8 -*-
"""离线复刻 JunctionFinder.findAll 的筛选过程，找出「明明有路口却查不到」的原因。

用法: python tools/diag_junctions.py <howtogo json> <x> <z> [半径]
"""
import json
import math
import sys
from collections import defaultdict

SRC = sys.argv[1]
CX = float(sys.argv[2])
CZ = float(sys.argv[3])
RADIUS = float(sys.argv[4]) if len(sys.argv) > 4 else 200.0

NOISE = ("服务区", "收费站", "互通", "辅路", "立交桥", "停车场", "高架")


def is_noise(n):
    return (not n) or any(k in n for k in NOISE)


d = json.load(open(SRC, encoding="utf-8"))
nodes = {n["id"]: n for n in d["nodes"]}
segs = d["segments"]

node_segs = defaultdict(list)
for s in segs:
    for nid in (s["from"], s["to"]):
        node_segs[nid].append(s)


def effective_names(nid):
    """复刻 effectiveNames：噪声段穿透到对端找有名路"""
    names = set()
    for s in node_segs.get(nid, []):
        if not is_noise(s.get("name")):
            names.add(s["name"])
            continue
        far = s["to"] if s["from"] == nid else s["from"]
        for s3 in node_segs.get(far, []):
            if s3["id"] != s["id"] and not is_noise(s3.get("name")):
                names.add(s3["name"])
    return names


# 1) 候选路口节点
inter = [nid for nid in node_segs if len(effective_names(nid)) >= 2]
print("候选路口节点:", len(inter))

# 2) 聚类（y 差 <= 14，距离 <= 95）
parent = {nid: nid for nid in inter}


def find(a):
    while parent[a] != a:
        parent[a] = parent[parent[a]]
        a = parent[a]
    return a


def union(a, b):
    ra, rb = find(a), find(b)
    if ra != rb:
        parent[ra] = rb


for i, a in enumerate(inter):
    na = nodes.get(a)
    if not na:
        continue
    for b in inter[i + 1:]:
        nb = nodes.get(b)
        if not nb:
            continue
        if abs(na["y"] - nb["y"]) <= 14:
            if (na["x"] - nb["x"]) ** 2 + (na["z"] - nb["z"]) ** 2 <= 95 * 95:
                union(a, b)

groups = defaultdict(list)
for nid in inter:
    groups[find(nid)].append(nid)

# 3) 只看靠近查询点的组
print("\n=== %.0f 格内的路口组 ===" % RADIUS)
shown = 0
for root, nids in groups.items():
    xs = [nodes[n]["x"] for n in nids if n in nodes]
    zs = [nodes[n]["z"] for n in nids if n in nodes]
    if not xs:
        continue
    gx, gz = sum(xs) / len(xs), sum(zs) / len(zs)
    dist = math.hypot(gx - CX, gz - CZ)
    if dist > RADIUS:
        continue
    shown += 1
    names = set()
    for nid in nids:
        names |= effective_names(nid)
    # 出口数（复刻 junctionExits 的过滤）
    id_set = set(nids)
    exits = []
    done = set()
    for nid in nids:
        for s in node_segs.get(nid, []):
            if s["id"] in done:
                continue
            far = s["to"] if s["from"] == nid else s["from"]
            if far in id_set:
                continue
            if is_noise(s.get("name")):
                hop = None
                for s3 in node_segs.get(far, []):
                    if s3["id"] == s["id"]:
                        continue
                    far2 = s3["to"] if s3["from"] == far else s3["from"]
                    if far2 in id_set:
                        continue
                    if not is_noise(s3.get("name")):
                        hop = s3
                        break
                if hop is None:
                    continue
                done.add(s["id"])
                exits.append(hop["name"])
            else:
                done.add(s["id"])
                exits.append(s["name"])
    print("  组 @ (%.0f,%.0f) 距离=%.0f 节点数=%d" % (gx, gz, dist, len(nids)))
    print("     有效路名(%d): %s" % (len(names), ", ".join(sorted(names))))
    print("     出口(%d): %s" % (len(exits), ", ".join(exits)))
    verdict = []
    if len(names) < 2:
        verdict.append("路名<2 → 淘汰")
    if len(exits) < 2:
        verdict.append("出口<2 → buildPanels 返回空 → 淘汰")
    print("     判定: " + ("通过" if not verdict else "; ".join(verdict)))

if shown == 0:
    print("  （该范围内没有任何候选路口组）")
