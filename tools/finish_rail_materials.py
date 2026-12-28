"""Run with a directory of original langan textures; UV regions and alpha stay intact."""
from pathlib import Path
import sys
from PIL import Image
import numpy as np
src = Path(sys.argv[1])
out = Path(__file__).resolve().parents[1]/'src/main/resources/assets/lupai/textures/decor'
for ident in (2, 3, 5, 6, 11):
    stem = 'langan'+str(ident)
    size = 128 if ident == 3 else 64
    rng = np.random.default_rng(6170+ident)
    def pixels(suffix):
        return np.array(Image.open(src/(stem+suffix+'.png')).convert('RGBA').resize((size,size),Image.Resampling.NEAREST))
    def noise(w,h):
        arr = rng.standard_normal((h,w)).astype('f')
        return np.asarray(Image.fromarray(arr).resize((size,size),Image.Resampling.BICUBIC))
    def save(a,suffix):
        Image.fromarray(a).save(out/(stem+suffix+'.png'),optimize=True)
    base = pixels(''); normal = pixels('_n'); rgb = base[:,:,:3].astype('f'); y,x = np.indices((size,size))
    neutral = (np.ptp(rgb,axis=2)<35)&(rgb.mean(axis=2)>70)&(base[:,:,3]>0)
    grain = noise(size,size); cloud = noise(9,9); streak = noise(size,5)
    if ident==3:
        pore = (grain < -1.75)*rng.uniform(9,26,grain.shape)
        tone = grain*3.4+cloud*4.2+streak*1.6-pore
        height = grain*1.6-pore*.48+cloud
        tint = np.array([1.5,.4,-1.8])*cloud[:,:,None]
    else:
        # Slightly elongated zinc crystallites, with a finer paint finish on the bridge rail.
        flakes = noise(size//3,size//2)
        tone = (flakes*3.1+grain*1.7+noise(4,size)*1.3+cloud*2.2)*(0.72 if ident==11 else 1)
        height = .8*flakes+.6*grain
        tint = np.array([-.9,.1,1.2])*flakes[:,:,None]
    mask = np.where(neutral,1,.25)*(base[:,:,3]>0)
    result = base.copy(); result[:,:,:3] = np.clip(np.rint(rgb+(tone[:,:,None]+tint)*mask[:,:,None]),0,255)
    assert np.array_equal(result[:,:,3],base[:,:,3])
    gy,gx = np.gradient(height)
    flat = (normal[:,:,2]>248)&neutral
    for idx,g in enumerate((-gx,gy)):
        normal[:,:,idx] = np.clip(np.rint(normal[:,:,idx].astype('f')+np.where(flat,g*2.6,0)),0,255)
    save(result,''); save(normal,'_n')
    spec = np.zeros_like(base); spec[:,:,3]=255
    spec[:,:,0] = np.clip(np.rint(np.where(neutral, (52 if ident==3 else 123)+tone*1.3, 138)),0,255)
    spec[:,:,1] = np.where(neutral & (ident==3), 7, 11)
    spec[base[:,:,3]==0,:3]=0
    save(spec,'_s')
    print(stem, size, 'mean shift',round(float((result[:,:,:3]-rgb)[neutral].mean()),2),'colors',len(Image.fromarray(result).getcolors(size*size)))
