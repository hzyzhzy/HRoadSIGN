# -*- coding: utf-8 -*-
import os
import numpy as np
from PIL import Image
T = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\textures\decor'
for n in ['langan.png', 'langan_s.png', 'langan_n.png']:
    im = Image.open(os.path.join(T, n)).convert('RGBA')
    a = np.asarray(im).astype(int)
    print('==', n, im.size)
    # 绿色像素
    g = (a[..., 1] > a[..., 0] + 20) & (a[..., 3] > 20)
    if g.any():
        px = a[g]
        print('   绿色像素数', int(g.sum()), 'R max', px[:, 0].max(), 'G max', px[:, 1].max(), 'B max', px[:, 2].max())
        # 最亮的绿色
        idx = np.argsort(-px[:, 1])[:6]
        print('   最亮绿色:', [tuple(int(x) for x in px[i]) for i in idx])
    # 黄色像素
    y = (a[..., 0] > 80) & (a[..., 1] > 60) & (a[..., 2] < 80) & (a[..., 3] > 20)
    if y.any():
        px = a[y]
        print('   黄色像素数', int(y.sum()), 'avg', px[:, :3].mean(axis=0).round(1))
    print('   整体最大 R/G/B:', a[..., 0].max(), a[..., 1].max(), a[..., 2].max(), ' 均值', a[..., :3].reshape(-1,3).mean(axis=0).round(1))
