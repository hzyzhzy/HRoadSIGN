# -*- coding: utf-8 -*-
import sys

sys.argv = ['x', r'C:\minecraftje\.minecraft\versions\HZYMTR\saves\SKIsXZvIFwA=', '', '', '']
src = open(r'C:\Users\hzy\mcstudio\HZY Road Signs\tools\howtogo2traffic.py', encoding='utf-8').read()
src = src.split('# ---------------------------------------------------------------- main')[0]
g = {}
exec(src, g)


def block_at(x, y, z):
    root = g['load_chunk'](x >> 4, z >> 4)
    if root is None:
        return None
    sy = y >> 4
    for s in (root.get('sections') or []):
        if s.get('Y') != sy:
            continue
        bs = s.get('block_states')
        if not bs:
            return 'minecraft:air'
        pal = bs.get('palette') or []
        if not pal:
            return 'minecraft:air'
        data = bs.get('data')
        if not data:
            return pal[0].get('Name', '?')
        bits = max(4, (len(pal) - 1).bit_length())
        idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
        per = 64 // bits
        v = data[idx // per] & 0xFFFFFFFFFFFFFFFF
        off = (idx % per) * bits
        pi = (v >> off) & ((1 << bits) - 1)
        return pal[pi].get('Name', '?') if pi < len(pal) else '?'
    return 'minecraft:air'


def surface(x, z):
    root = g['load_chunk'](x >> 4, z >> 4)
    if root is None:
        return None
    h = g['surface_y'](x >> 4, z >> 4)
    if h is None:
        return None
    return h[(z & 15) * 16 + (x & 15)]


def scan(x, z, nx, nz, span=26):
    """沿法线扫，每格用自己列的表面高度再往下 1 格找沥青本体"""
    out = []
    for i in range(-span, span + 1):
        bx, bz = x + nx * i, z + nz * i
        sy = surface(bx, bz)
        if sy is None:
            out.append((i, '?'))
            continue
        out.append((i, block_at(bx, sy - 1, bz)))
    return out


def widths_of(row):
    segs, cur = [], 0
    for _, n in row:
        if n and ('asphalt' in n or 'road_marking' in n):
            cur += 1
        else:
            if cur:
                segs.append(cur)
            cur = 0
    if cur:
        segs.append(cur)
    return segs


print('=== 截面扫描（# 沥青, | 标线, . 其他）===')
# segment 3: (-514,-1026)->(-514,-1142) 沿 -Z，法线 X
for z in (-1040, -1080, -1120):
    row = scan(-514, z, 1, 0)
    txt = ''.join('#' if (n and 'asphalt' in n) else ('|' if (n and 'road_marking' in n) else '.')
                  for _, n in row)
    print('z=%d [%s] 宽度=%s' % (z, txt, widths_of(row)))
    sample = [(i, n) for i, n in row if n and ('asphalt' in n or 'road_marking' in n)]
    if sample:
        print('     方块样例:', sample[:6])

# segment 7: (-516,1104)->(-516,897) 沿 -Z，法线 X
print()
for z in (1000, 950):
    row = scan(-516, z, 1, 0)
    txt = ''.join('#' if (n and 'asphalt' in n) else ('|' if (n and 'road_marking' in n) else '.')
                  for _, n in row)
    print('z=%d [%s] 宽度=%s' % (z, txt, widths_of(row)))
