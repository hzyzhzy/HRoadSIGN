# -*- coding: utf-8 -*-
"""模拟 Java 端 probeJunctionY：给一个路口附近，看各条腿中点探到的沥青层，
算出重算后的路口高度（中位数），并且模拟「牌子按这个高度能不能匹配上」。

用法：
    python tools/probe_junction.py <saves目录> <路网json> <x> <z>
"""
import json
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import probe_column as pc


def main():
    saves, netjson, qx, qz = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
    pc.REGION = os.path.join(saves, "region")

    net = json.load(open(netjson, encoding="utf-8"))
    nodes = {n["id"]: n for n in net["nodes"]}
    segs = net["segments"]

    # 找路网里离 (qx,qz) 最近的节点
    near = []
    for n in net["nodes"]:
        d = math.hypot(n["x"] - qx, n["z"] - qz)
        if d <= 120:
            near.append((d, n))
    near.sort(key=lambda t: t[0])
    if not near:
        print("120 格内没有路网节点")
        return

    print("== 附近路网节点 ==")
    for d, n in near[:6]:
        print("   node %-5d (%d,%d)  路网y=%-5s 距目标 %.0f" % (n["id"], n["x"], n["z"], n.get("y"), d))

    # 取最近的那个节点的所有腿
    d0, n0 = near[0]
    print("\n== 以最近节点 %d (%d,%d) 的各条腿探沥青 ==" % (n0["id"], n0["x"], n0["z"]))
    ys = []
    ref = float(n0.get("y") or 70)
    for s in segs:
        if s["from"] != n0["id"] and s["to"] != n0["id"]:
            continue
        xs = s.get("xs") or []
        zs = s.get("zs") or []
        if len(xs) < 2:
            continue
        mx = int(round((xs[0] + xs[-1]) / 2.0))
        mz = int(round((zs[0] + zs[-1]) / 2.0))
        lv = pc.column_levels(mx, mz, 200, -20)
        if not lv:
            # 逐圈扩，和 Java 端一致（radius=3）
            for r in range(1, 4):
                done = False
                for dx in range(-r, r + 1):
                    for dz in range(-r, r + 1):
                        if max(abs(dx), abs(dz)) != r:
                            continue
                        lv = pc.column_levels(mx + dx, mz + dz, 200, -20)
                        if lv:
                            done = True
                            break
                    if done:
                        break
                if lv:
                    break
        nm = (s.get("name") or "(无名)")[:12]
        if lv:
            ys.append(lv[-1])
            print("   %-14s 轮网y=%-5s 中点(%d,%d) 沥青层=%s" % (nm, s.get("y"), mx, mz, lv))
        else:
            print("   %-14s 轮网y=%-5s 中点(%d,%d) 沥青层=无" % (nm, s.get("y"), mx, mz))

    print()
    if ys:
        ys.sort()
        med = ys[len(ys) // 2]
        print("重算后的路口高度 y = %d（中位数，共 %d 条腿有沥青）" % (med, len(ys)))
        print("路网原来的 y = %.1f  →  差 %+d 格" % (ref, med - int(ref)))
        print("\n如果牌子也探到沥青 y≈%d，两者相差 0 格 → 能匹配 ✓" % med)
    else:
        print("⚠ 一条腿都没探到沥青 → Java 端会保持路网 y = %.0f（不会重算）" % ref)


if __name__ == "__main__":
    main()
