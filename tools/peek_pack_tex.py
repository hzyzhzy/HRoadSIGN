# -*- coding: utf-8 -*-
import os, sys
from PIL import Image
root = sys.argv[1]
for n in ['texture3.png','texture1.png','langanb/langan.png','langan/langan2.png','langan/langan3.png','langan/langan5.png','langan/langan6.png','langan/langan10.png','langan/langan11.png','langan/langan7.png','langan/langan10_s.png','langan/langan11_s.png','langan/langan7_e.png','langanb/langan_s.png']:
    p = os.path.join(root, n.replace('/', '\\'))
    p2 = os.path.join(root, n)
    if not os.path.exists(p2): p2 = p
    im = Image.open(p2).convert('RGBA')
    px = list(im.getdata())
    alphas = sorted(set(p[3] for p in px))
    from collections import Counter
    c = Counter((r//32*32, g//32*32, b//32*32, a//64*64) for r,g,b,a in px)
    print('%-20s %s cols=%d alphas=%s top=%s' % (n, im.size, len(set(px)), alphas[:6], c.most_common(3)))

