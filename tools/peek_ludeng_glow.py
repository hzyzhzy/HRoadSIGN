# -*- coding: utf-8 -*-
import sys, os
from PIL import Image
p = sys.argv[1]
d = os.path.dirname(p)
V=[]; VT=[]
cur=None
uvb={}
for line in open(p, encoding='utf-8', errors='replace'):
    ls=line.strip()
    if ls.startswith('v '):
        a=ls.split(); V.append((float(a[1]),float(a[2]),float(a[3])))
    elif ls.startswith('vt '):
        a=ls.split(); VT.append((float(a[1]),float(a[2])))
    elif ls.startswith('usemtl'):
        cur=ls.split()[1]
    elif ls.startswith('f '):
        if cur and cur.startswith('glow'):
            b=uvb.setdefault(cur,[9,-9,9,-9])
            for t in ls.split()[1:]:
                parts=t.split('/')
                if len(parts)>1 and parts[1]:
                    u,v=VT[int(parts[1])-1]
                    b[0]=min(b[0],u); b[1]=max(b[1],u); b[2]=min(b[2],v); b[3]=max(b[3],v)
print('glow uv ranges', uvb)
im=Image.open(os.path.join(d,'ludeng1.png')).convert('RGBA')
from collections import Counter
c=Counter(im.getdata()); print('ludeng1.png colors', c.most_common(5))
# where are glow uvs in texture color?
for k,(u0,u1,v0,v1) in uvb.items():
    print(k,'uv rect pixels: x %d..%d y %d..%d' % (int(u0*32),int(u1*32),int((1-v1)*32),int((1-v0)*32)))
print('mtl rest:'); print(open(os.path.join(d,'ludeng1.mtl'),encoding='utf-8',errors='replace').read()[700:1400])
