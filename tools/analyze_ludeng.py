# -*- coding: utf-8 -*-
import sys, os
from PIL import Image
p = sys.argv[1]
xs=[];ys=[];zs=[]
mats=[]; objs=[]; groups=[]
cur=None
bounds={}
for line in open(p, encoding='utf-8', errors='replace'):
    ls=line.strip()
    if ls.startswith('v '):
        a=ls.split(); xs.append(float(a[1])); ys.append(float(a[2])); zs.append(float(a[3]))
    elif ls.startswith('usemtl'):
        cur=ls.split()[1]; mats.append(cur)
    elif ls.startswith('o ') or ls.startswith('g '):
        groups.append(ls)
print('v', len(xs), 'X[%.2f,%.2f] Y[%.2f,%.2f] Z[%.2f,%.2f]' % (min(xs),max(xs),min(ys),max(ys),min(zs),max(zs)))
print('materials:', sorted(set(mats)))
print('groups(o/g):', groups[:20], 'total', len(groups))

# per material bounds
mb={}
vi=0
cur=None
verts=[]
for line in open(p, encoding='utf-8', errors='replace'):
    ls=line.strip()
    if ls.startswith('v '):
        a=ls.split(); verts.append((float(a[1]),float(a[2]),float(a[3])))
    elif ls.startswith('usemtl'):
        cur=ls.split()[1]
        mb.setdefault(cur, [1e9,-1e9,1e9,-1e9,1e9,-1e9,0])
    elif ls.startswith('f '):
        if cur:
            b=mb[cur]
            for t in ls.split()[1:]:
                i=int(t.split('/')[0])-1
                x,y,z=verts[i]
                b[0]=min(b[0],x); b[1]=max(b[1],x); b[2]=min(b[2],y); b[3]=max(b[3],y); b[4]=min(b[4],z); b[5]=max(b[5],z)
            b[6]+=1
for k,b in mb.items():
    print('  mat %-40s faces=%4d X[%.2f,%.2f] Y[%.2f,%.2f] Z[%.2f,%.2f]' % (k, b[6], b[0],b[1],b[2],b[3],b[4],b[5]))

# 找出上部（Y > 0.8*maxY）的顶点范围（灯头）
ymax=max(ys)
top=[(x,y,z) for x,y,z in zip(xs,ys,zs) if y>ymax*0.75]
print('top (>75%% Y) count', len(top), 'X[%.2f,%.2f] Y[%.2f,%.2f] Z[%.2f,%.2f]' % (min(p[0] for p in top),max(p[0] for p in top),min(p[1] for p in top),max(p[1] for p in top),min(p[2] for p in top),max(p[2] for p in top)))
# 贴图
d=os.path.dirname(p)
for f in os.listdir(d):
    if f.lower().endswith('.png'):
        im=Image.open(os.path.join(d,f)).convert('RGBA')
        px=list(im.getdata())
        print('  png', f, im.size, 'colors', len(set(px)))
print(open(os.path.join(d,'ludeng1.mtl'), encoding='utf-8', errors='replace').read()[:900])
