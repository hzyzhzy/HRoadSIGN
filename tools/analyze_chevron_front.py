# -*- coding: utf-8 -*-
"""诊断 chevron_*.obj 的正面牌面几何：按材质/平面/面积列出，采样 UV 颜色。
用法：python tools/analyze_chevron_front.py
"""
import os, glob, math
from collections import defaultdict
import numpy as np
from PIL import Image

D = r'src\main\resources\assets\lupai\models\decor'
T = r'src\main\resources\assets\lupai\textures\decor'

def load_obj(path):
    V=[]; VT=[]; VN=[]; faces=[]; cur='default'
    for line in open(path, encoding='utf-8', errors='replace'):
        s=line.strip()
        if not s or s.startswith('#'): continue
        t=s.split()
        if t[0]=='v': V.append(tuple(float(x) for x in t[1:4]))
        elif t[0]=='vt': VT.append(tuple(float(x) for x in t[1:3]))
        elif t[0]=='vn': VN.append(tuple(float(x) for x in t[1:4]))
        elif t[0]=='usemtl': cur=t[1] if len(t)>1 else ''
        elif t[0]=='f':
            ids=[]
            for tok in t[1:]:
                p=tok.split('/')
                vi=int(p[0])-1 if p[0] else -1
                ti=int(p[1])-1 if len(p)>1 and p[1] else -1
                ni=int(p[2])-1 if len(p)>2 and p[2] else -1
                ids.append((vi,ti,ni))
            faces.append((cur, ids))
    return V,VT,VN,faces

def poly_area(pts):
    # 3D 多边形面积（Newell）
    n=np.zeros(3); m=len(pts)
    for i in range(m):
        a=np.array(pts[i]); b=np.array(pts[(i+1)%m])
        n += np.cross(a,b)
    return float(np.linalg.norm(n)/2.0)

def poly_normal(pts):
    n=np.zeros(3); m=len(pts)
    for i in range(m):
        a=np.array(pts[i]); b=np.array(pts[(i+1)%m])
        n += np.cross(a,b)
    L=np.linalg.norm(n)
    return tuple(n/L) if L>1e-12 else (0,0,0)

def tex_of(mid, mat):
    if mat=='arrow':
        return 'arrow_'+('left' if 'left' in mid else 'right')+'_'+('gold' if mid.endswith('_s') else 'green')+'.png'
    return ('lupai2.png' if mid.endswith('_s') else 'lupai1.png')

def sample(tex, u, v):
    W,H=tex.size
    x=min(W-1,max(0,int(u*W)))  # 与 GL 最近邻/线性近似一致（u=1→右边界）
    y=min(H-1,max(0,int(v*H)))
    return tex.getpixel((x,y))

for path in sorted(glob.glob(os.path.join(D,'chevron_*.obj'))):
    mid=os.path.basename(path)[:-4]
    V,VT,VN,faces=load_obj(path)
    xs=[p[0] for p in V]; ys=[p[1] for p in V]; zs=[p[2] for p in V]
    print('='*100)
    print('%s  V=%d VT=%d VN=%d faces=%d  bounds X[%.3f,%.3f] Y[%.3f,%.3f] Z[%.3f,%.3f]' % (
        mid, len(V),len(VT),len(VN),len(faces), min(xs),max(xs),min(ys),max(ys),min(zs),max(zs)))
    # 材质组统计
    bymat=defaultdict(lambda: [0,0.0])
    mats_order=[]
    for mat,ids in faces:
        pts=[V[vi] for vi,_,_ in ids]
        a=poly_area(pts)
        if mat not in bymat: mats_order.append(mat)
        bymat[mat][0]+=1; bymat[mat][1]+=a
    print('  材质组: ' + '  '.join('%s(%d面,%.3f)'%(m,bymat[m][0],bymat[m][1]) for m in mats_order))
    # 找牌面平面：Z 最大的若干面；统计 z>zmax-0.05 的面
    zmax=max(zs)
    front=[]
    for fi,(mat,ids) in enumerate(faces):
        pts=[V[vi] for vi,_,_ in ids]
        px=[p[0] for p in pts]; py=[p[1] for p in pts]; pz=[p[2] for p in pts]
        # 面法线
        n=poly_normal(pts)
        a=poly_area(pts)
        if a<1e-8: continue
        if max(pz) > zmax-0.08 and abs(n[2])>0.5:
            front.append((fi,mat,pts,ids,a,n,px,py,pz))
    print('  正面候选面 (z>%.3f 且|nz|>0.5): %d 个' % (zmax-0.08,len(front)))
    front.sort(key=lambda r:-r[4])
    for fi,mat,pts,ids,a,n,px,py,pz in front[:24]:
        tex=Image.open(os.path.join(T,tex_of(mid,mat))).convert('RGBA')
        uvs=[VT[ti] if ti>=0 else (0,0) for _,ti,_ in ids]
        cols=[sample(tex,u,v) for u,v in uvs]
        uc=[(c[0],c[1],c[2]) for c in cols]
        print('    f%03d %-8s area=%.4f n=(%.2f,%.2f,%.2f) X[%.3f,%.3f] Y[%.3f,%.3f] Z[%.3f,%.3f] uv=%s col=%s' % (
            fi,mat,a,n[0],n[1],n[2],min(px),max(px),min(py),max(py),min(pz),max(pz),
            '['+', '.join('(%.2f,%.2f)'%u for u in uvs)+']', uc[:3]))
    # 全部正面的总面积 / 按材质
    fm=defaultdict(lambda:[0,0.0])
    for fi,mat,pts,ids,a,n,px,py,pz in front:
        fm[mat][0]+=1; fm[mat][1]+=a
    print('  正面候选汇总: ' + '  '.join('%s: %d面, 面积%.4f'%(m,fm[m][0],fm[m][1]) for m in fm))
