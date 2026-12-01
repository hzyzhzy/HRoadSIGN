# -*- coding: utf-8 -*-
import sys, os, struct, zlib
sys.argv = ['x', r'C:\minecraftje\.minecraft\versions\HZYMTR\saves\SKIsXZvIFwA=', '', '', '']
src = open(r'C:\Users\hzy\mcstudio\HZY Road Signs\tools\howtogo2traffic.py', encoding='utf-8').read()
src = src.split('# ---------------------------------------------------------------- main')[0]
g = {}
exec(src, g)

for (x, z) in [(-513, -1025), (-513, -1141)]:
    cx, cz = x >> 4, z >> 4
    root = g['load_chunk'](cx, cz)
    print('chunk', cx, cz, 'found' if root else 'MISSING')
    if not root:
        continue
    print('  keys:', [k for k in root.keys()][:14])
    print('  yPos:', root.get('yPos'), ' DataVersion:', root.get('DataVersion'))
    hm = root.get('Heightmaps')
    print('  Heightmaps keys:', list(hm.keys()) if isinstance(hm, dict) else hm)
    if isinstance(hm, dict):
        mb = hm.get('MOTION_BLOCKING')
        if mb:
            print('   MOTION_BLOCKING len:', len(mb), 'first3:', mb[:3])
            bits = (len(mb) * 64) // 256
            print('   推得位宽:', bits)
            vals = g['unpack_bits'](mb, bits, 256)
            print('   原始 min/max:', min(vals), max(vals))
            print('   有效值(>0)数量:', sum(1 for v in vals if v > 0))
