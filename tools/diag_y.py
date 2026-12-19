# -*- coding: utf-8 -*-
"""对比生成路网里的 y 与该点实际路面方块高度，找出「偏低（车陷地里）」的点。

用法: python tools/diag_y.py <saves目录> <traffic json> [抽样数]
"""
import json
import os
import random
import struct
import sys
import zlib

SAVES = sys.argv[1]
TRAFFIC = sys.argv[2]
SAMPLE = int(sys.argv[3]) if len(sys.argv) > 3 else 40
REGION = os.path.join(SAVES, "region")
_CACHE = {}
ROADISH = ("asphalt", "road_marking")


def read_nbt(data, pos, t):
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
        return data[pos + 4:pos + 4 + n], pos + 4 + n
    if t == 8:
        n = struct.unpack_from(">H", data, pos)[0]
        return data[pos + 2:pos + 2 + n].decode("utf-8", "replace"), pos + 2 + n
    if t == 9:
        et = data[pos]
        n = struct.unpack_from(">i", data, pos + 1)[0]
        p = pos + 5
        out = []
        for _ in range(n):
            v, p = read_nbt(data, p, et)
            out.append(v)
        return out, p
    if t == 10:
        p = pos
        out = {}
        while True:
            tt = data[p]
            p += 1
            if tt == 0:
                break
            n = struct.unpack_from(">H", data, p)[0]
            p += 2
            name = data[p:p + n].decode("utf-8", "replace")
            p += n
            v, p = read_nbt(data, p, tt)
            out[name] = v
        return out, p
    if t == 11:
        n = struct.unpack_from(">i", data, pos)[0]
        p = pos + 4
        out = []
        for _ in range(n):
            out.append(struct.unpack_from(">i", data, p)[0])
            p += 4
        return out, p
    if t == 12:
        n = struct.unpack_from(">i", data, pos)[0]
        p = pos + 4
        out = []
        for _ in range(n):
            out.append(struct.unpack_from(">q", data, p)[0])
            p += 8
        return out, p
    raise ValueError(t)


def root_at(cx, cz):
    key = (cx, cz)
    if key in _CACHE:
        return _CACHE[key]
    rx, rz = cx >> 5, cz >> 5
    path = os.path.join(REGION, "r.%d.%d.mca" % (rx, rz))
    root = None
    if os.path.exists(path):
        with open(path, "rb") as f:
            data = f.read()
        idx = ((cx & 31) + (cz & 31) * 32) * 4
        off = struct.unpack_from(">I", data, idx)[0]
        if off:
            off = (off >> 8) * 4096
            ln = struct.unpack_from(">I", data, off)[0]
            try:
                raw = zlib.decompress(data[off + 5:off + 4 + ln])
                root, _ = read_nbt(raw, 3, 10)
            except Exception:
                root = None
    if len(_CACHE) > 300:
        _CACHE.clear()
    _CACHE[key] = root
    return root


def block_at(x, y, z):
    root = root_at(x >> 4, z >> 4)
    if root is None:
        return None
    for s in root.get("sections", []):
        if s.get("Y") != (y >> 4):
            continue
        bs = s.get("block_states")
        if not bs:
            return "minecraft:air"
        pal = bs.get("palette", [])
        dat = bs.get("data")
        if not dat:
            return pal[0]["Name"] if pal else "minecraft:air"
        bits = max(4, (len(pal) - 1).bit_length())
        per = 64 // bits
        i = ((y & 15) * 256) + ((z & 15) * 16) + (x & 15)
        li = i // per
        if li >= len(dat):
            continue
        v = (dat[li] >> ((i % per) * bits)) & ((1 << bits) - 1)
        if v < len(pal):
            return pal[v]["Name"]
    return "minecraft:air"


def top_road_y(x, z, guess):
    """在 guess 附近向下找最近的路面方块（返回其 y）"""
    for y in range(guess + 4, guess - 12, -1):
        b = block_at(x, y, z)
        if b and any(k in b for k in ROADISH):
            return y
    return None


if __name__ == "__main__":
    t = json.load(open(TRAFFIC, encoding="utf-8"))
    routes = [r for r in t["routes"] if len(r["points"]) >= 2]
    random.seed(7)
    picked = random.sample(routes, min(SAMPLE, len(routes)))
    low = []
    ok = 0
    for r in picked:
        for p in r["points"]:
            x, y, z = int(p[0]), p[1], int(p[2])
            ry = top_road_y(x, z, int(y))
            if ry is None:
                continue
            diff = y - ry          # 负 = 车比路面低 → 陷地里
            if diff < -0.5:
                low.append((r["id"], x, z, y, ry, diff))
            else:
                ok += 1
    print("抽样路段:", len(picked), " 采样点:", ok + len(low))
    print("y 低于实际路面的点:", len(low), " / ", ok + len(low))
    for item in low[:12]:
        print("   %s (%d,%d) 网y=%s 实际路面y=%s 差=%d" % item)
