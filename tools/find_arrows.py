# -*- coding: utf-8 -*-
"""在矩形区域里找车道箭头方块，确认它们的确切方块名 / 属性 / 所在 y。

用法: python tools/find_arrows.py <saves目录> <x1> <z1> <x2> <z2> [yMin] [yMax]
"""
import os
import struct
import sys
import zlib

SAVES = sys.argv[1]
REGION = os.path.join(SAVES, "region")
_CACHE = {}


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
    _CACHE[key] = root
    return root


def state_at(x, y, z):
    root = root_at(x >> 4, z >> 4)
    if root is None:
        return None
    for s in (root.get("sections") or []):
        if s.get("Y") != (y >> 4):
            continue
        bs = s.get("block_states")
        if not bs:
            return None
        pal = bs.get("palette") or []
        if not pal:
            return None
        data = bs.get("data")
        if not data:
            return pal[0]
        bits = max(4, (len(pal) - 1).bit_length())
        idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
        per = 64 // bits
        v = data[idx // per] & 0xFFFFFFFFFFFFFFFF
        off = (idx % per) * bits
        pi = (v >> off) & ((1 << bits) - 1)
        return pal[pi] if pi < len(pal) else None
    return None


if __name__ == "__main__":
    x1, z1, x2, z2 = int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5])
    y0 = int(sys.argv[6]) if len(sys.argv) > 6 else 60
    y1 = int(sys.argv[7]) if len(sys.argv) > 7 else 80
    found = {}
    first = []
    for x in range(min(x1, x2), max(x1, x2) + 1):
        for z in range(min(z1, z2), max(z1, z2) + 1):
            for y in range(y0, y1 + 1):
                st = state_at(x, y, z)
                if not st:
                    continue
                nm = st.get("Name", "")
                if "arrow" in nm or "road_marking" in nm:
                    key = (nm, y)
                    found[key] = found.get(key, 0) + 1
                    if len(first) < 8:
                        first.append((x, y, z, nm, st.get("Properties")))
    print("=== 按 (方块名, y) 统计 ===")
    for (nm, y), c in sorted(found.items(), key=lambda kv: -kv[1])[:20]:
        print("  y=%-3d %-46s %d 个" % (y, nm, c))
    print("=== 前几个样例（含属性）===")
    for f in first:
        print("  (%d,%d,%d) %s %s" % f)
