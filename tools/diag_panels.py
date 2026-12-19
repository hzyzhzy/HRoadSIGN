# -*- coding: utf-8 -*-
"""离线完整复刻 JunctionFinder（findAll + junctionExits + drive + buildPanels），
打印每个路口的每个出口拿到了什么、又被哪条规则砍掉了。

用法: python tools/diag_panels.py <howtogo json> <x> <z> [半径]
"""
import json
import math
import sys

SRC = sys.argv[1]
CX = float(sys.argv[2])
CZ = float(sys.argv[3])
RADIUS = float(sys.argv[4]) if len(sys.argv) > 4 else 80.0

NOISE = ("服务区", "收费站", "互通", "辅路", "立交桥", "停车场", "高架")
DIRS = ("北", "东", "南", "西")
import os
SAME_LEVEL_TOL = float(os.environ.get("JOINTOL","5.0"))    # junctionExits 容差
DRIVE_LEVEL_TOL = float(os.environ.get("DRIVETOL","5.0"))  # drive / scan 容差
JUNCTION_FILTER = os.environ.get("JFILTER","0") == "1"   # 出口枚举是否筛同层（默认不筛）
MIN_AHEAD_DIST = 50
CROSS_SEARCH_RADIUS = 100.0
CROSS_PERP_TOL = 35.0

d = json.load(open(SRC, encoding="utf-8"))
nodes = {n["id"]: n for n in d["nodes"]}
segs = d["segments"]
seg_by_id = {s["id"]: s for s in segs}

node_segs = {}
for s in segs:
    node_segs.setdefault(s["from"], []).append(s)
    node_segs.setdefault(s["to"], []).append(s)


def is_noise(n):
    if not n:
        return True
    return any(k in n for k in NOISE)


def road_base(n):
    s = n.replace("东", "").replace("西", "").replace("南", "").replace("北", "") \
         .replace("中", "").replace("辅路", "").replace("辅道", "")
    for suf in ("大道", "大街", "公路", "道路", "路", "街", "道", "桥", "巷", "胡同"):
        if s.endswith(suf):
            s = s[: -len(suf)]
            break
    return s.strip()


def same_road(a, b):
    if not a or not b:
        return False
    if a == b:
        return True
    ba, bb = road_base(a), road_base(b)
    return bool(ba) and ba == bb


def deg_between(ax, az, bx, bz):
    return (math.degrees(math.atan2(bx - ax, -(bz - az))) + 360) % 360


def dir_name(deg):
    return DIRS[int(((deg + 45) % 360) / 90)]


def other(s, n):
    return s["to"] if s["from"] == n else s["from"]


def ny(s):
    return s.get("y", 0)


def effective_names(nid):
    names = set()
    for s in node_segs.get(nid, []):
        if not is_noise(s.get("name") or ""):
            names.add(s["name"])
            continue
        far = other(s, nid)
        for s3 in node_segs.get(far, []):
            if s3["id"] != s["id"] and not is_noise(s3.get("name") or ""):
                names.add(s3["name"])
    return names


def scan_segment_crossings(a, b, cur, exclude, hits, base_cum, log, cur_seg_y):
    if a is None or b is None:
        return
    dx1, dz1 = b["x"] - a["x"], b["z"] - a["z"]
    len1 = math.hypot(dx1, dz1)
    if len1 < 1e-6:
        return
    for s in segs:
        nm = s.get("name") or ""
        if not nm or is_noise(nm):
            continue
        if nm == cur or same_road(nm, exclude):
            continue
        if abs(ny(s) - cur_seg_y) > DRIVE_LEVEL_TOL:
            continue
        if s["from"] in (a["id"], b["id"]) or s["to"] in (a["id"], b["id"]):
            continue
        p, q = nodes.get(s["from"]), nodes.get(s["to"])
        if p is None or q is None:
            continue
        dx2, dz2 = q["x"] - p["x"], q["z"] - p["z"]
        den = dx1 * dz2 - dz1 * dx2
        if abs(den) < 1e-9:
            continue
        t = ((p["x"] - a["x"]) * dz2 - (p["z"] - a["z"]) * dx2) / den
        u = ((p["x"] - a["x"]) * dz1 - (p["z"] - a["z"]) * dx1) / den
        if t <= 0.02 or t >= 0.98:
            continue
        if u < -0.02 or u > 1.02:
            continue
        dist = int(round(base_cum + t * len1))
        if any(h[0] == nm for h in hits):
            continue
        hits.append((nm, dist))
        log.append("      [段中相交] %s @%dm" % (nm, dist))


def drive(start_node, seg, limit, exclude, log):
    cur = seg.get("name") or ""
    cur_seg_y = ny(seg)          # 同层比较基准：当前这条段的 y（不是节点 y）
    hits = []
    visited = {seg["id"]}
    prev = nodes.get(start_node)
    node = other(seg, start_node)
    nd = nodes.get(node)
    if prev is None or nd is None:
        return hits
    vx, vz = nd["x"] - prev["x"], nd["z"] - prev["z"]
    cum = math.hypot(vx, vz)
    seg_from = prev
    seg_start_cum = 0.0

    for step in range(limit):
        cn0 = nodes.get(node)
        vn0 = math.hypot(vx, vz)
        if seg_from is not None:
            scan_segment_crossings(seg_from, cn0, cur, exclude, hits, seg_start_cum, log, cur_seg_y)
        for s2 in node_segs.get(node, []):
            if s2["id"] in visited:
                continue
            # 新判据：有名段按「当前段 y」筛层；无名连接段放行（它是跨层连接器）
            if (s2.get("name") or "") and abs(ny(s2) - cur_seg_y) > DRIVE_LEVEL_TOL:
                continue
            if cn0 is not None and vn0 > 1e-9:
                fn2 = nodes.get(other(s2, node))
                if fn2 is not None:
                    dx2, dz2 = fn2["x"] - cn0["x"], fn2["z"] - cn0["z"]
                    dn2 = math.hypot(dx2, dz2)
                    if dn2 > 1e-9:
                        dot2 = (dx2 * vx + dz2 * vz) / (dn2 * vn0)
                        if dot2 < -0.3:
                            continue
            n2 = s2.get("name") or ""
            if n2 and n2 != cur and not same_road(n2, exclude) and not is_noise(n2):
                if not any(h[0] == n2 for h in hits):
                    hits.append((n2, int(round(cum))))
                    log.append("      [节点] %s @%dm" % (n2, int(round(cum))))
            elif not n2:
                far = other(s2, node)
                fn = nodes.get(far)
                nn = nodes.get(node)
                if fn is None or nn is None:
                    continue
                d2 = math.hypot(fn["x"] - nn["x"], fn["z"] - nn["z"])
                for s3 in node_segs.get(far, []):
                    n3 = s3.get("name") or ""
                    if not n3 or n3 == cur or is_noise(n3):
                        continue
                    if not any(h[0] == n3 for h in hits):
                        hits.append((n3, int(round(cum + d2))))
                        log.append("      [穿透无名段] %s @%dm" % (n3, int(round(cum + d2))))
        best = None
        best_score = -2.0
        cn = nodes.get(node)
        if cn is None:
            break
        vn = math.hypot(vx, vz)
        if vn < 1e-9:
            break
        for s2 in node_segs.get(node, []):
            if s2["id"] in visited:
                continue
            far = other(s2, node)
            fn = nodes.get(far)
            if fn is None:
                continue
            dx, dz = fn["x"] - cn["x"], fn["z"] - cn["z"]
            dn = math.hypot(dx, dz)
            if dn < 1e-9:
                continue
            dot = (dx * vx + dz * vz) / (dn * vn)
            nm2 = s2.get("name") or ""
            same_name = bool(nm2) and (nm2 == cur or same_road(nm2, cur))
            if same_name:
                if dot < -0.5:
                    continue
                score = 2.0 + dot * 0.001
            elif not nm2:
                if dot <= 0.9:
                    continue
                score = dot
            else:
                continue
            if score > best_score:
                best_score, best = score, s2
        if best is None:
            break
        if best.get("name"):
            cur = best["name"]
        cur_seg_y = ny(best)
        visited.add(best["id"])
        far = other(best, node)
        fn = nodes.get(far)
        if fn is None:
            break
        seg_start_cum = cum
        seg_from = cn
        vx, vz = fn["x"] - cn["x"], fn["z"] - cn["z"]
        cum += math.hypot(vx, vz)
        node = far
    return hits[:6]


def junction_exits(nids, verbose=False):
    id_set = set(nids)
    out = []
    done = set()
    for nid in nids:
        n = nodes.get(nid)
        if n is None:
            continue
        for s in node_segs.get(nid, []):
            if s["id"] in done:
                continue
            far = other(s, nid)
            if far in id_set:
                continue
            fn = nodes.get(far)
            if fn is None:
                continue
            use, far_node = s, fn
            if is_noise(s.get("name") or ""):
                hop = None
                for s3 in node_segs.get(far, []):
                    if s3["id"] == s["id"]:
                        continue
                    if other(s3, far) in id_set:
                        continue
                    if not is_noise(s3.get("name") or ""):
                        hop = s3
                        break
                if hop is None:
                    continue
                use = hop
                far_node = nodes.get(other(hop, far))
                if far_node is None:
                    continue
            if JUNCTION_FILTER and abs(ny(use) - ny(n)) > SAME_LEVEL_TOL:
                print("      [腿被同层过滤吞掉] 段=%s y=%s 节点y=%s 差=%s" % (use.get("name") or "(无名)", ny(use), ny(n), abs(ny(use)-ny(n))))
                continue
            done.add(s["id"])
            e = {
                "node": nid,
                "seg": use,
                "deg": deg_between(n["x"], n["z"], far_node["x"], far_node["z"]),
                "road": use.get("name") or "",
            }
            log = []
            e["hits"] = drive(nid, use, 120, e["road"], log)
            e["log"] = log
            out.append(e)
    return out


def findAll():
    inter = [nid for nid in node_segs if len(effective_names(nid)) >= 2]
    parent = {i: i for i in inter}

    def find(a):
        while parent[a] != a:
            parent[a] = parent[parent[a]]
            a = parent[a]
        return a

    def union(a, b):
        ra, rb = find(a), find(b)
        if ra != rb:
            parent[ra] = rb

    for i in range(len(inter)):
        a = nodes.get(inter[i])
        if a is None:
            continue
        for j in range(i + 1, len(inter)):
            b = nodes.get(inter[j])
            if b is None:
                continue
            if abs(a["y"] - b["y"]) <= 14:
                dx, dz = a["x"] - b["x"], a["z"] - b["z"]
                if dx * dx + dz * dz <= 95.0 * 95.0:
                    union(inter[i], inter[j])
    groups = {}
    for nid in inter:
        groups.setdefault(find(nid), []).append(nid)
    return list(groups.values())


groups = findAll()
print("路口候选组总数: %d" % len(groups))

near = []
for nids in groups:
    sx = sum(nodes[n]["x"] for n in nids) / len(nids)
    sz = sum(nodes[n]["z"] for n in nids) / len(nids)
    dist = math.hypot(sx - CX, sz - CZ)
    if dist <= RADIUS:
        near.append((dist, sx, sz, nids))

near.sort()
print("半径 %.0f 内的组: %d\n" % (RADIUS, len(near)))

for dist, sx, sz, nids in near:
    names = {}
    for nid in nids:
        for nm in effective_names(nid):
            names[nm] = names.get(nm, 0) + 1
    print("=" * 90)
    print("路口组 @ (%.0f,%.0f)  距离 %.0f  节点 %s" % (sx, sz, dist, nids))
    print("  有效路名: %s" % ", ".join(names))
    exits = junction_exits(nids)
    print("  出口数: %d" % len(exits))
    for e in exits:
        print("    ├ 出口 本=%s  朝向=%.0f°(%s)  hits=%s"
              % (e["road"], e["deg"], dir_name(e["deg"]), e["hits"]))
        for line in e["log"]:
            print(line)
    if len(exits) < 2:
        print("  → 出口<2，buildPanels 直接返回空 ✗")
        continue
    cy = sum(nodes[n].get("y", 0) for n in nids) / len(nids)
    for e in exits:
        off_e = None
        # 横穿路
        x = None
        best_abs = 1e9
        for o in exits:
            if o is e:
                continue
            rel = ((o["deg"] - e["deg"] + 180) % 360 + 360) % 360 - 180
            dd = abs(abs(rel) - 90)
            if dd > CROSS_PERP_TOL:
                continue
            if dd < best_abs:
                best_abs, x = dd, o
        cross = "" if (x is None or same_road(x["road"], e["road"])) else x["road"]
        # 左右
        left = right = None
        bl = br = 1e9
        for o in exits:
            if o is e:
                continue
            rel = ((o["deg"] - e["deg"] + 180) % 360 + 360) % 360 - 180
            if -135 <= rel <= -45:
                dd = abs(rel + 90)
                if dd < bl:
                    bl, left = dd, o
            elif 45 <= rel <= 135:
                dd = abs(rel - 90)
                if dd < br:
                    br, right = dd, o
        n_e = nodes.get(e["node"])
        off_e = int(round(math.hypot(n_e["x"] - sx, n_e["z"] - sz))) if n_e else 0
        ahead_raw = [h for h in e["hits"] if not same_road(h[0], e["road"])]
        ahead_shift = sorted([(h[0], h[1] + off_e) for h in ahead_raw], key=lambda t: t[1])
        ahead = [h for h in ahead_shift if h[1] >= MIN_AHEAD_DIST]
        dropped = [h for h in ahead_shift if h[1] < MIN_AHEAD_DIST]
        print("  ▶ 面板 %s  本=%s" % (dir_name(e["deg"]), e["road"]))
        print("     横穿 = %s" % (cross if cross else "(空)"))
        print("     前方 raw = %s  (offE=%d)" % (ahead_shift, off_e))
        if dropped:
            print("       ⚠ 被 %dm 阈值砍掉: %s" % (MIN_AHEAD_DIST, dropped))
        print("     前方 = %s" % (ahead if ahead else "(空)"))
        for label, ex in (("左", left), ("右", right)):
            if ex is None:
                print("     %s = (该方向没有出口)" % label)
                continue
            n_x = nodes.get(ex["node"])
            off = int(round(math.hypot(n_x["x"] - sx, n_x["z"] - sz))) if n_x else 0
            h = [t for t in ex["hits"] if not same_road(t[0], e["road"])]
            shifted = sorted([(t[0], t[1] + off) for t in h], key=lambda t: t[1])
            kept = [t for t in shifted if t[1] >= MIN_AHEAD_DIST]
            cut = [t for t in shifted if t[1] < MIN_AHEAD_DIST]
            print("     %s 出口 本=%s (offL=%d) raw=%s%s -> %s"
                  % (label, ex["road"], off, shifted,
                     ("  ⚠砍掉%s" % cut) if cut else "", kept if kept else "(空)"))
    print()
