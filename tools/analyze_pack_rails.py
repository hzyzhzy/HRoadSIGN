# -*- coding: utf-8 -*-
import os, sys
from PIL import Image
root = sys.argv[1]
items = [
 ('contour_post','model4'),('fishbone1','model5'),('fishbone2','model51'),
 ('guard_double','langanb/langan'),('guard_triple','langanb/langan9'),
 ('highway_divider','langanb/langan4'),
 ('divider1','langan/langan2'),('divider2','langan/langan5'),('divider3','langan/langan6'),
 ('conc_side','langan/langan3'),('conc_center','langan/langan8'),
 ('bridge1','langan/langan10'),('bridge2','langan/langan11'),('miku','langan/langan7'),
]
for name, rel in items:
    obj = os.path.join(root, rel + '.obj')
    xs=[];ys=[];zs=[]; mats=set(); vt=0; vn=0; faces=0
    for line in open(obj, encoding='utf-8', errors='replace'):
        if line.startswith('v '):
            a=line.split(); xs.append(float(a[1])); ys.append(float(a[2])); zs.append(float(a[3]))
        elif line.startswith('vt '): vt+=1
        elif line.startswith('vn '): vn+=1
        elif line.startswith('usemtl'): mats.add(line.split()[1])
        elif line.startswith('f '): faces+=1
    mtl = os.path.join(os.path.dirname(obj), os.path.basename(rel)+'.mtl')
    tex = ''
    if os.path.exists(mtl):
        for l in open(mtl, encoding='utf-8', errors='replace'):
            ls=l.strip()
            if ls.startswith('map_Kd'): tex = ls.split()[1]
            if ls.startswith('map_d'): tex += '  diss:'+ls.split()[1]
    print('%-16s v=%-5d vt=%-5d vn=%-4d f=%-5d X[%.2f,%.2f] Y[%.2f,%.2f] Z[%.2f,%.2f] mats=%s tex=%s' % (
        name, len(xs), vt, vn, faces, min(xs),max(xs), min(ys),max(ys), min(zs),max(zs), len(mats), tex))
    t0 = tex.split()[0] if tex else ''
    if t0:
        for cand in (os.path.join(os.path.dirname(obj), t0), os.path.join(root, t0)):
            if os.path.exists(cand):
                im=Image.open(cand); print('    tex %-18s %s %s %d bytes' % (t0, im.size, im.mode, os.path.getsize(cand)))
                break
        else:
            print('    tex NOT FOUND', t0, ' candidates dir=', os.path.dirname(obj))
