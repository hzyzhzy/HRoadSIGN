# -*- coding: utf-8 -*-
import os, sys
from collections import Counter
from PIL import Image
R = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'
for rel in ['langan/langan2', 'langan/langan5', 'langan/langan6', 'langan/langan7', 'langan/langan8', 'langan/langan10', 'langan/langan11', 'langan/langan3']:
    obj = os.path.join(R, rel + '.obj')
    V = []; faces = []
    for line in open(obj, encoding='utf-8', errors='replace'):
        if line.startswith('v '):
            a = line.split(); V.append((float(a[1]), float(a[2]), float(a[3])))
    # Z 分布直方图（按 0.1 分箱）
    zc = Counter(round(v[2], 2) for v in V)
    zs = sorted(zc.items())
    # 找出"竖杆"：X 接近 0 的立柱——统计 Z 在这些位置的出现
    zall = sorted(set(round(v[2], 1) for v in V))
    print('%-16s Z 集中值: %s' % (os.path.basename(rel), [(z, c) for z, c in zs if c > len(V) * 0.02][:14]))
    im = Image.open(os.path.join(R, rel + '.png')).convert('RGBA')
    px = [p for p in im.getdata() if p[3] > 20]
    from collections import Counter as C
    print('      tex colors:', C(px).most_common(4))
