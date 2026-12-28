from pathlib import Path
import sys
import numpy as np
from PIL import Image

src=Path(sys.argv[1])
root=Path(__file__).resolve().parents[1]/'src/main/resources/assets/lupai/textures'
for i,name in enumerate(['sign/lamp_aged','sign/metal','decor/lamp_satin']):
    rng=np.random.default_rng(8419+i)
    orig=np.array(Image.open(src/(Path(name).name+'.png')).convert('RGBA'))
    h,w=orig.shape[:2]
    def noise(x,y):
        field=rng.normal(size=(y,x)).astype('f')
        return np.array(Image.fromarray(np.tile(field,(3,3))).resize((w*3,h*3),Image.Resampling.BICUBIC))[h:2*h,w:2*w]
    drift=noise(21,5); streak=noise(w//2,8); dust=noise(w,h); zinc=noise(w//4,h//5)
    rgb=orig[:,:,:3].astype('f'); tone=drift*2.6+streak*1.75+dust*1.35
    if i==0:
        # White enamel with short oxide runs at small chips, not a repeating painted-on joint.
        chip=np.clip((noise(115,174)-2.25)*1.6,0,1)
        trail=sum(np.roll(chip,n,axis=0)*np.exp(-n/5) for n in range(1,18))
        rgb=rgb*.38+np.array([229,230,228])*.62-chip[:,:,None]*[58,81,97]-trail[:,:,None]*[6,13,20]
        height=streak*.55+dust*.42-chip*9; gloss=121+tone*1.1-chip*54-trail*15; f0=11
    elif i==1:
        tone+=zinc*3.1
        height=zinc*1.7+dust*.65+streak*.6; gloss=142+zinc*9+drift*6+dust*3; f0=230
    else:
        tone*=.8; height=streak*.85+dust*.5; gloss=np.where(rgb[:,:,0]>185,139,112)+streak*5+drift*3+dust*2; f0=12
    base=orig.copy();base[:,:,:3]=np.clip(np.rint(rgb+tone[:,:,None]),0,255)
    normal=np.full_like(orig,255);spec=np.full_like(orig,255)
    for channel,axis in enumerate((1,0)):
        slope=(np.roll(height,1,axis)-np.roll(height,-1,axis))*(2.4 if axis==1 else -2.4)
        normal[:,:,channel]=np.clip(np.rint(127.5+slope),0,255)
    spec[:,:,0]=np.clip(np.rint(gloss),0,255);spec[:,:,1]=f0;spec[:,:,2]=0
    for suffix,pix in [('',base),('_n',normal),('_s',spec)]:
        Image.fromarray(pix).save(root/(name+suffix+'.png'),optimize=True)
    print(name,w,h,'gloss',spec[:,:,0].min(),spec[:,:,0].max())
