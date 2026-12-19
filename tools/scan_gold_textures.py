# -*- coding: utf-8 -*-
import os
import numpy as np
from PIL import Image
R = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco'
for root, _, files in os.walk(R):
    for f in files:
        if not f.lower().endswith('.png'): continue
        p = os.path.join(root, f)
        try:
            im = Image.open(p).convert('RGBA')
        except Exception:
            continue
        if max(im.size) > 512: continue
        a = np.asarray(im).astype(int)
        gold = (a[..., 0] > 110) & (a[..., 1] > 80) & (a[..., 2] < 90) & (a[..., 3] > 50)
        if gold.sum() > 5:
            ys, xs = np.where(gold)
            print('%-60s %s gold=%d bbox x%d..%d y%d..%d' % (p.replace(R, ''), im.size, int(gold.sum()), xs.min(), xs.max(), ys.min(), ys.max()))
