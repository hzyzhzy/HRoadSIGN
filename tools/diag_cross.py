# -*- coding: utf-8 -*-
"""诊断：打印某条路横截面的每格方块与高度，用来量真实车道宽和车道线位置。

用法: python tools/diag_cross.py <saves目录> <x> <z> <nx> <nz> [span]
  (nx,nz) = 横截面的法线方向（单位向量即可，脚本会归一化）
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
    if len(_CACHE) > 200:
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


def column(x, z, y_guess):
    """返回该列在 y_guess 附近的(方块, 高度) —— 从上往下找第一个非空气"""
    for dy in range(6, -10, -1):
        y = y_guess + dy
        b = block_at(x, y, z)
        if b and b != "minecraft:air":
            return b, y
    return None, None


if __name__ == "__main__":
    x0, z0 = int(sys.argv[2]), int(sys.argv[3])
    nx, nz = float(sys.argv[4]), float(sys.argv[5])
    span = int(sys.argv[6]) if len(sys.argv) > 6 else 24
    L = (nx * nx + nz * nz) ** 0.5
    nx, nz = nx / L, nz / L
    # 先用中心列估个高度
    b0, y0 = column(x0, z0, 64)
    print("中心 (%d,%d) -> %s @ y=%s" % (x0, z0, b0, y0))
    print("偏移 | 方块 | 高度")
    print("-----+------+-----")
    marks = []
    for k in range(-span, span + 1):
        x = int(round(x0 + nx * k))
        z = int(round(z0 + nz * k))
        b, y = column(x, z, y0 if y0 is not None else 64)
        if b and "road_marking" in b:
            marks.append(k)
        print("%4d | %-34s | %s" % (k, b, y))
    print()
    if len(marks) >= 2:
        gaps = [marks[i + 1] - marks[i] for i in range(len(marks) - 1)]
        print("车道线位置:", marks)
        print("相邻间距(=车道宽):", gaps)
