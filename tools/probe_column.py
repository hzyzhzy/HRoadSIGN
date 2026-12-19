# -*- coding: utf-8 -*-
"""直接读存档 region，打印指定竖直柱子里每层是什么方块。

用途：验证「路网的 segment.y 是不是世界高度」——那个 y 是 MTR 的路径层，
和地形无关（见 howtogo2traffic.py 开头说明）。沥青方块是 yuushya:asphalt。

用法：
    python tools/probe_column.py <saves目录> <x> <z> [yTop] [yBottom]
    python tools/probe_column.py <saves目录> --road <x> <z> [半径]

--road 模式：在 (x,z) 周围半径内扫，找出「该列最高那层沥青」的 y，
            用来确认「这个位置的路面到底在哪一层」。
"""
import json
import math
import os
import struct
import sys
import zlib

REGION = None
_root_cache = {}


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
    raise ValueError("bad tag %d" % t)


def parse_root(data):
    t = data[0]
    if t != 10:
        raise ValueError("root is not compound")
    pos = 1
    nl = struct.unpack_from(">H", data, pos)[0]
    pos += 2 + nl
    return _read_payload(data, pos, 10)[0]


def load_chunk(cx, cz):
    rx, rz = cx >> 5, cz >> 5
    path = os.path.join(REGION, "r.%d.%d.mca" % (rx, rz))
    if not os.path.isfile(path):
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


def _root_of(x, z):
    key = (x >> 4, z >> 4)
    if key not in _root_cache:
        _root_cache[key] = load_chunk(key[0], key[1])
    return _root_cache[key]


def _section_of(root, sy):
    smap = root.get("_smap")
    if smap is None:
        smap = {}
        for s in (root.get("sections") or []):
            yv = s.get("Y")
            if yv is not None:
                smap[yv] = s
        root["_smap"] = smap
    return smap.get(sy)


def block_at(x, y, z):
    root = _root_of(x, z)
    if root is None:
        return None
    s = _section_of(root, y >> 4)
    if s is None:
        return "minecraft:air"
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
    pi = (v >> ((idx % per) * bits)) & ((1 << bits) - 1)
    return pal[pi].get("Name", "?") if pi < len(pal) else "?"


ASPHALT_NS = ("yuushya:", "vettura:", "createdieselgenerators:")


def is_asphalt(name):
    if not name:
        return False
    if not name.startswith(ASPHALT_NS):
        return False
    if "asphalt" not in name:
        return False
    if "slab" in name or "stairs" in name:
        return False
    return True


def column_levels(x, z, top, bottom):
    """该列所有沥青层的 y，从高到低，连续层只记顶面"""
    out = []
    prev = False
    for y in range(top, bottom - 1, -1):
        hit = is_asphalt(block_at(x, y, z))
        if hit and not prev:
            out.append(y)
        prev = hit
    return out


def main():
    global REGION
    saves = sys.argv[1]
    REGION = os.path.join(saves, "region")

    if sys.argv[2] == "--road":
        x, z = int(sys.argv[3]), int(sys.argv[4])
        radius = int(sys.argv[5]) if len(sys.argv) > 5 else 6
        print("在 (%d,%d) 周围 ±%d 扫沥青层（y 从 200 往下到 -20）" % (x, z, radius))
        found = {}
        for dx in range(-radius, radius + 1):
            for dz in range(-radius, radius + 1):
                lv = column_levels(x + dx, z + dz, 200, -20)
                if lv:
                    key = lv[0]
                    found[key] = found.get(key, 0) + 1
        if not found:
            print("  ⚠ 周围没有任何沥青 —— 这里不是道路铺装")
        else:
            for y in sorted(found, reverse=True):
                print("  最高层 y=%-4d 出现 %d 次" % (y, found[y]))
        return

    x, z = int(sys.argv[2]), int(sys.argv[3])
    top = int(sys.argv[4]) if len(sys.argv) > 4 else 150
    bottom = int(sys.argv[5]) if len(sys.argv) > 5 else 40
    print("柱子 (%d,%d)  y=%d .. %d" % (x, z, bottom, top))
    last = None
    for y in range(top, bottom - 1, -1):
        nm = block_at(x, y, z)
        if nm is None:
            print("  (区块没读到)")
            return
        if nm.endswith("air") or nm.endswith("cave_air"):
            continue
        mark = "   ← 沥青" if is_asphalt(nm) else ""
        print("  y=%-4d %s%s" % (y, nm, mark))


if __name__ == "__main__":
    main()
