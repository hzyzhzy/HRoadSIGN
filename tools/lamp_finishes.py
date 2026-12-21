"""旧路灯与交通杆用的无缝涂层。旧灯头保留独立的平面采样区。"""
from pathlib import Path
import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter

TEX=Path(__file__).resolve().parents[1]/'src/main/resources/assets/lupai/textures'

def bake(source,dest,aged):
    rng=np.random.default_rng(370 if aged else 369)
    img=Image.open(TEX/source).convert('RGB').resize((256,256),Image.Resampling.BICUBIC if aged else Image.Resampling.NEAREST)
    a=np.asarray(img,dtype=float); h,w=a.shape[:2]
    def blur(v,sigma): return gaussian_filter(v,sigma,mode='wrap')
    def noise(sigma):
        v=blur(rng.normal(size=(h,w)),sigma)
        return (v-v.mean())/v.std()
    def save(name,pixels):
        im=Image.fromarray(np.rint(pixels).clip(0,255).astype(np.uint8))
        im.save(TEX/(dest+name+'.png'))
    grain=noise((6.8,.78)); fleck=noise(.86)
    if aged:
        wear=blur(np.clip((238-a.mean(2))/40+(a[:,:,0]-a[:,:,2])/44,0,1),1.1)
        bump=.012*grain+.019*fleck-.15*wear
        smooth=131-34*wear+3*grain+3*fleck
        f0=13-3*wear
    else:
        seam=blur((a.mean(2)<165).astype(float),1.25)
        bump=.021*grain+.009*fleck-.16*seam
        smooth=148-32*seam+3*grain+2*fleck
        f0=15-4*seam
    dy,dx=[(np.roll(bump,-1,axis)-np.roll(bump,1,axis))*.5 for axis in (0,1)]
    length=np.sqrt(1+dx**2+dy**2); one=np.full((h,w),255.)
    normals=np.stack([127.5-127.5*dx/length,127.5+127.5*dy/length,one,one],-1)
    spec=np.stack([smooth,f0,one*0,one],-1)
    rgb=a+(grain+fleck*.45)[...,None]*1.2
    if not aged:
        # 两款老灯的 glow/glow.001 共用 u=0..0.074, v=0.925..1，留出两像素保护边。
        normals[-22:,:22]=[128,128,255,255]; spec[-22:,:22]=[0,0,0,255]; rgb[-22:,:22]=a[-22:,:22]
    save('',rgb); save('_n',normals); save('_s',spec)

if __name__=='__main__':
    bake('decor/ludeng1.png','decor/lamp_satin',False)
    bake('sign/metal_aged.png','sign/lamp_aged',True)
