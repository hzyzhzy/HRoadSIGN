# -*- coding: utf-8 -*-
"""查若干节点上挂着的所有路段（含高度/层），用来判断哪条腿被同层过滤吞掉了。

用法: python tools/diag_node.py <howtogo json> <节点id> [更多id...]
"""
import json
import sys

SRC = sys.argv[1]
ids = [int(v) for v in sys.argv[2:]]

d = json.load(open(SRC, encoding="utf-8"))
nodes = {n["id"]: n for n in d["nodes"]}

for nid in ids:
    n = nodes.get(nid)
    if n is None:
        print("节点 %d 不存在" % nid)
        continue
    print("=== 节点 %d  (%s,%s,%s) type=%s" % (nid, n["x"], n["y"], n["z"], n.get("type")))
    for s in d["segments"]:
        if nid in (s["from"], s["to"]):
            far = s["to"] if s["from"] == nid else s["from"]
            fn = nodes.get(far) or {}
            print("   seg %-5s %-14s %-8s y=%-5s layer=%s -> 节点 %s (%s,%s,%s)"
                  % (s["id"], (s.get("name") or "(无名)"), s.get("roadClass"),
                     s.get("y"), s.get("layer"), far, fn.get("x"), fn.get("y"), fn.get("z")))
    print()
