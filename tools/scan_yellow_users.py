# -*- coding: utf-8 -*-
import os
R = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco'
U0, U1 = 22 / 64.0, 31 / 64.0
V0, V1 = 1 - 59 / 64.0, 1 - 45 / 64.0
for root, _, files in os.walk(R):
    for f in files:
        if not f.endswith('.obj'): continue
        p = os.path.join(root, f)
        VT = []
        for line in open(p, encoding='utf-8', errors='replace'):
            ls = line.strip()
            if ls.startswith('vt '):
                a = ls.split(); VT.append((float(a[1]), float(a[2])))
        hits = 0; faces = 0
        for line in open(p, encoding='utf-8', errors='replace'):
            if line.startswith('f '):
                faces += 1
                ids = [t.split('/') for t in line.split()[1:]]
                us = [VT[int(q[1]) - 1][0] for q in ids if len(q) > 1 and q[1] and int(q[1]) - 1 < len(VT)]
                vs = [VT[int(q[1]) - 1][1] for q in ids if len(q) > 1 and q[1] and int(q[1]) - 1 < len(VT)]
                if us and not (max(us) < U0 or min(us) > U1 or max(vs) < V0 or min(vs) > V1):
                    hits += 1
        if hits:
            print('%-70s faces %d hits %d' % (p.replace(R, ''), faces, hits))
