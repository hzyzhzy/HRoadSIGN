# -*- coding: utf-8 -*-
"""诊断：立交点垂直方向到底有几层路面，用来决定 howtogo 的 layer 该怎么映射到世界高度。

用法: python tools/diag_layers.py <saves目录> <x> <z> [更多 x z ...]
"""
import os
import struct
import sys
import zlib

SAVES = sys.argv[1]
REGION = os.path.join(SAVES, "region")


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


def load_chunk(cx, cz):
    rx, rz = cx >> 5, cz >> 5
    path = os.path.join(REGION, "r.%d.%d.mca" % (rx, rz))
    if not os.path.exists(path):
        return None
    with open(path, "rb") as f:
        data = f.read()
    idx = ((cx & 31) + (cz & 31) * 32) * 4
    off = struct.unpack_from(">I", data, idx)[0]
    if off == 0:
        return None
    off = (off >> 8) * 4096
    ln = struct.unpack_from(">I", data, off)[0]
    comp = data[off + 5:off + 4 + ln]
    try:
        raw = zlib.decompress(comp)
    except zlib.error:
        return None
    p = 3
    _, p = read_nbt(raw, p, 10)
    return _, p


def chunk_root(cx, cz):
    rx, rz = cx >> 5, cz >> 5
    path = os.path.join(REGION, "r.%d.%d.mca" % (rx, rz))
    if not os.path.exists(path):
        return None
    with open(path, "rb") as f:
        data = f.read()
    idx = ((cx & 31) + (cz & 31) * 32) * 4
    off = struct.unpack_from(">I", data, idx)[0]
    if off == 0:
        return None
    off = (off >> 8) * 4096
    ln = struct.unpack_from(">I", data, off)[0]
    comp = data[off + 5:off + 4 + ln]
    try:
        raw = zlib.decompress(comp)
    except zlib.error:
        return None
    val, _ = read_nbt(raw, 3, 10)
    return val


def block_at(root, x, y, z):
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


ROADISH = ("asphalt", "road_marking", "concrete", "cement")


def scan(x, z):
    root = chunk_root(x >> 4, z >> 4)
    if root is None:
        return None
    hits = []
    for y in range(320, -65, -1):
        b = block_at(root, x, y, z)
        if any(k in b for k in ROADISH):
            hits.append((y, b))
    return hits


if __name__ == "__main__":
    args = sys.argv[2:]
    for i in range(0, len(args) - 1, 2):
        x, z = int(args[i]), int(args[i + 1])
        h = scan(x, z)
        if h is None:
            print("x=%d z=%d -> 区块未加载" % (x, z))
            continue
        print("x=%d z=%d -> 路面/铺装层 %d 个" % (x, z, len(h)))
        for y, b in h[:10]:
            print("    y=%-4d %s" % (y, b))
