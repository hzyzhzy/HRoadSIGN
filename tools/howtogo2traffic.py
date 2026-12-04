# -*- coding: utf-8 -*-
"""
把 howtogo 路网转成远景车流（TrafficPulse）的路网 json，
高度一律取自存档里区块的 MOTION_BLOCKING（= 最高的非空气方块 + 1，也就是"脚踩上去"的 y）。

howtogo 自带的 segment.y 不是世界高度（那套数据是 MTR 的路径层，和地形无关），
所以必须真的去读地形。
"""
import json
import math
import os
import struct
import sys
import zlib
from collections import defaultdict

SAVES = sys.argv[1]
SRC = sys.argv[2]
OUT = sys.argv[3]
WORLD = sys.argv[4]

REGION = os.path.join(SAVES, "region")

# ---------------------------------------------------------------- NBT

def _read_payload(data, pos, t):
    if t == 1:
        return struct.unpack_from(">b", data, pos)[0], pos + 1
    if t == 2:
        return struct.unpack_from(">h", data, pos)[0], pos + 2
    if t == 3:
        return struct.unpack_from(">i", data, pos)[0], pos + 4
    if t == 4:
        return struct.unpack_from(">q", data, pos)[0], pos + 8
    if t == 5:
        return struct.unpack_from(">f", data, pos)[0], pos + 4
    if t == 6:
        return struct.unpack_from(">d", data, pos)[0], pos + 8
    if t == 7:
        n = struct.unpack_from(">i", data, pos)[0]
        return bytes(data[pos + 4:pos + 4 + n]), pos + 4 + n
    if t == 8:
        n = struct.unpack_from(">H", data, pos)[0]
        return data[pos + 2:pos + 2 + n].decode("utf-8", "replace"), pos + 2 + n
    if t == 9:
        et = data[pos]
        n = struct.unpack_from(">i", data, pos + 1)[0]
        pos += 5
        out = []
        for _ in range(n):
            v, pos = _read_payload(data, pos, et)
            out.append(v)
        return out, pos
    if t == 10:
        out = {}
        while True:
            tt = data[pos]
            pos += 1
            if tt == 0:
                return out, pos
            nl = struct.unpack_from(">H", data, pos)[0]
            pos += 2
            name = data[pos:pos + nl].decode("utf-8", "replace")
            pos += nl
            v, pos = _read_payload(data, pos, tt)
            out[name] = v
    if t == 11:
        n = struct.unpack_from(">i", data, pos)[0]
        pos += 4
        return list(struct.unpack_from(">%di" % n, data, pos)), pos + 4 * n
    if t == 12:
        n = struct.unpack_from(">i", data, pos)[0]
        pos += 4
        return list(struct.unpack_from(">%dq" % n, data, pos)), pos + 8 * n
    raise ValueError("bad tag %d at %d" % (t, pos))


def parse_root(data):
    t = data[0]
    if t != 10:
        raise ValueError("root is not compound")
    pos = 1
    nl = struct.unpack_from(">H", data, pos)[0]
    pos += 2 + nl
    return _read_payload(data, pos, 10)[0]


# ---------------------------------------------------------------- region

_cache = {}


def load_chunk(cx, cz):
    """返回该区块根 compound（dict），没有返回 None"""
    rx, rz = cx >> 5, cz >> 5
    key = (rx, rz)
    if key not in _cache:
        path = os.path.join(REGION, "r.%d.%d.mca" % (rx, rz))
        _cache[key] = path if os.path.isfile(path) else None
    path = _cache[key]
    if path is None:
        return None

    idx = (cx & 31) + (cz & 31) * 32
    with open(path, "rb") as f:
        f.seek(idx * 4)
        off = struct.unpack(">I", f.read(4))[0]
        sector = off >> 8
        if sector == 0:
            return None
        f.seek(sector * 4096)
        head = f.read(5)
        if len(head) < 5:
            return None
        length = struct.unpack(">I", head[:4])[0]
        comp = head[4]
        blob = f.read(max(0, length - 1))

    if comp == 1:
        raw = zlib.decompress(blob, 16 + zlib.MAX_WBITS)
    elif comp == 2:
        raw = zlib.decompress(blob)
    elif comp == 3:
        raw = blob
    else:
        return None
    try:
        return parse_root(raw)
    except Exception:
        return None


def unpack_bits(longs, bits, count):
    """MC 的 SimpleBitStorage：每个 long 里塞 64//bits 个值，剩下的位直接丢掉。

    9 bit 时是 64//9 = 7 个/long（占 63 位，浪费 1 位），不是连续 9 位跨 long 紧排。
    按连续位解会整体错位，读出来的高度能到 500 多。
    """
    per = 64 // bits
    mask = (1 << bits) - 1
    out = [0] * count
    for i in range(count):
        v = longs[i // per] & 0xFFFFFFFFFFFFFFFF
        off = (i % per) * bits
        out[i] = (v >> off) & mask
    return out


def surface_y(cx, cz):
    """该区块 16x16 的 MOTION_BLOCKING 高度（含 1，即脚踩的 y）"""
    root = _root_cache.get((cx, cz), 0)
    if root == 0:
        root = load_chunk(cx, cz)
        _root_cache[(cx, cz)] = root
        if len(_root_cache) > 400:
            _root_cache.clear()
            _root_cache[(cx, cz)] = root
    if root is None:
        return None
    hm = root.get("Heightmaps")
    if not isinstance(hm, dict):
        return None
    mb = hm.get("MOTION_BLOCKING")
    if not mb:
        return None
    # 位宽由数组长度反推：256 个值 / (64//bits 个每 long)
    # 384 格高 -> 9 bit -> 37 个 long
    bits = 9
    for b in (9, 8, 10, 7, 11, 12):
        if -(-256 // (64 // b)) == len(mb):
            bits = b
            break
    vals = unpack_bits(mb, bits, 256)
    # 加上世界最低 y：1.20.1 是 yPos(-4) * 16 = -64
    min_y = root.get("yPos", -4) * 16
    return [v + min_y for v in vals]


_root_cache = {}


def _block_at(root, x, y, z):
    if root is None:
        return None
    sy = y >> 4
    for s in (root.get("sections") or []):
        if s.get("Y") != sy:
            continue
        bs = s.get("block_states")
        if not bs:
            return "minecraft:air"
        pal = bs.get("palette") or []
        if not pal:
            return "minecraft:air"
        data = bs.get("data")
        if not data:
            return pal[0].get("Name", "?")
        bits = max(4, (len(pal) - 1).bit_length())
        idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
        per = 64 // bits
        v = data[idx // per] & 0xFFFFFFFFFFFFFFFF
        off = (idx % per) * bits
        pi = (v >> off) & ((1 << bits) - 1)
        return pal[pi].get("Name", "?") if pi < len(pal) else "?"
    return "minecraft:air"


# 沥青路面：悠夏模组的 yuushya:asphalt + 各种标线
ROAD_PREFIX = ("yuushya:asphalt", "yuushya:road_marking")


def _roadish(name):
    return bool(name) and name.startswith(ROAD_PREFIX)


def _surface(x, z):
    h = surface_y(x >> 4, z >> 4)
    if h is None:
        return None
    return h[(z & 15) * 16 + (x & 15)]


# 中央隔离带最多允许跳过几格（绿化带 / 隔离栏 / 中央分隔带）。
# 城市主干道中间那条绿化带 + 护栏实测能到 8~12 格，6 格不够 ——
# 会从中心一口气量到对面，把中央带也当成路面算进宽度。
CENTER_SKIP = 4


def measure_width(x, z, nx, nz, span=30):
    """从路中心沿法线 (nx,nz) 两侧量铺装宽度（格）。

    路上有三种东西会让"从中心一直数连续沥青"失效：
      1. 车道标线 —— 单格，不是 asphalt，要跨过去；
      2. 中央隔离带 —— 有时候就是中央绿化带，中心点本身不是路面，
         所以得先往外跳过它，再开始量；
      3. 辅道 —— 主路和辅道之间隔绿化带，那是另一条路，不能算进本路宽度。
    因此：先跳到最近的一块路面，再往外数连续路面（只容忍 1 格标线），
    遇到绿化带就停。最后把两侧的"车道宽"相加，中央隔离带不计入 width。
    """
    sy = _surface(x, z)
    if sy is None:
        return None

    def measure_side(sign):
        """返回 (start, end)：该侧第一块路面到最后一格连续路面的距离"""
        start = 0
        for k in range(1, CENTER_SKIP + 1):
            bx = int(round(x + nx * k * sign))
            bz = int(round(z + nz * k * sign))
            root = _root_cache.get((bx >> 4, bz >> 4))
            if root is None:
                root = load_chunk(bx >> 4, bz >> 4)
                _root_cache[(bx >> 4, bz >> 4)] = root
            if _roadish(_block_at(root, bx, sy - 1, bz)):
                start = k
                break
        if start == 0:
            return 0, 0

        last, gap = start, 0
        for k in range(start, span + 1):
            bx = int(round(x + nx * k * sign))
            bz = int(round(z + nz * k * sign))
            root = _root_cache.get((bx >> 4, bz >> 4))
            if root is None:
                root = load_chunk(bx >> 4, bz >> 4)
                _root_cache[(bx >> 4, bz >> 4)] = root
            name = _block_at(root, bx, sy - 1, bz)
            if _roadish(name):
                last, gap = k, 0
            else:
                gap += 1
                if gap > 0:      # 标线已在 _roadish 内，真正的非路面一格就停
                    break
        return start, last

    sa, ea = measure_side(1)
    sb, eb = measure_side(-1)

    width = 0
    if ea:
        width += ea - sa + 1
    if eb:
        width += eb - sb + 1
    if width <= 0:
        return None
    return width


# ---------------------------------------------------------------- main

d = json.load(open(SRC, encoding="utf-8"))

PROF = {
    "HIGHWAY": dict(w=12, v=100, den=12, lanes=3),
    "ROAD": dict(w=8, v=50, den=8, lanes=2),
    "PATH": dict(w=3, v=20, den=4, lanes=1),
}

# 先把所有点用到的区块读一遍
needed = set()
for s in d["segments"]:
    for i in range(len(s["xs"])):
        needed.add((s["xs"][i] >> 4, s["zs"][i] >> 4))
print("需要读取的区块:", len(needed))

heights = {}
hit = 0
for n, (cx, cz) in enumerate(sorted(needed)):
    h = surface_y(cx, cz)
    heights[(cx, cz)] = h
    if h is not None:
        hit += 1
    if (n + 1) % 200 == 0:
        print("  %d/%d" % (n + 1, len(needed)))
print("成功取到地形的区块:", hit, "/", len(needed))

routes = []
skipped = 0
for s in d["segments"]:
    prof = PROF.get(s["roadClass"], PROF["ROAD"])
    pts = []
    ok = True
    for i in range(len(s["xs"])):
        x, z = s["xs"][i], s["zs"][i]
        cx, cz = x >> 4, z >> 4
        h = heights.get((cx, cz))
        if h is None:
            ok = False
            break
        lx, lz = x & 15, z & 15
        y = h[lz * 16 + lx]
        if y <= -50:
            ok = False
            break
        pts.append([round(x + 0.5, 2), float(y) - 1.0, round(z + 0.5, 2)])
    if not ok or len(pts) < 2:
        skipped += 1
        continue

    # 路面宽度：沿路段中点、垂直于走向扫沥青铺装的连续宽度
    width = None
    lanes = None
    if s["roadClass"] != "PATH":
        x0, z0 = s["xs"][0], s["zs"][0]
        x1, z1 = s["xs"][-1], s["zs"][-1]
        mx, mz = (x0 + x1) // 2, (z0 + z1) // 2
        dx, dz = x1 - x0, z1 - z0
        L = math.hypot(dx, dz)
        if L > 1.0:
            nxp, nzp = -dz / L, dx / L
            # 沿路段取三处采样再取中位数：路口那一处会横向穿过别的路、
            # 量出来特别宽，单点会把整条路的车道数带跑。
            samples = []
            for t in (0.25, 0.5, 0.75):
                px = int(round(x0 + (x1 - x0) * t))
                pz = int(round(z0 + (z1 - z0) * t))
                wv = measure_width(px, pz, nxp, nzp)
                if wv is not None:
                    samples.append(wv)
            if samples:
                samples.sort()
                # 路口那一处会横向穿过别的路、量出来偏大（宽度突变）。
                # 三处里取最小 = 用相邻段的宽度，避免整条路被路口带跑。
                # 再 -1：扫到的连续路面含最外侧那一格路缘/标线，实际车道少一格。
                width = samples[0] - 1
                width = max(3, min(60, width))
                # 单侧宽度 / 3.5 -> 每方向车道数
                lanes = max(1, min(8, int(round((width / 2.0) / 3.5))))

    routes.append({
        "id": "howtogo_%d" % s["id"],
        "width": width if width is not None else prof["w"],
        "speed_kmh": prof["v"],
        "vehicles_per_km": prof["den"],
        "lanes_per_direction": lanes if lanes is not None else prof["lanes"],
        "one_way": bool(s.get("oneWay")),
        "points": pts,
    })

print("写入路线:", len(routes), " 跳过(无地形/出界):", skipped)

json.dump({
    "format": "heishan-traffic",
    "version": 1,
    "world": WORLD,
    "dimension": "minecraft:overworld",
    "routes": routes,
}, open(OUT, "w", encoding="utf-8"), ensure_ascii=False, indent=1)

print("已写:", OUT, os.path.getsize(OUT) // 1024, "KB")
if routes:
    print("示例:", routes[0]["points"])
