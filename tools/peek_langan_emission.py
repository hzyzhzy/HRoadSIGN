# -*- coding: utf-8 -*-
import os
import numpy as np
from PIL import Image
T = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\textures\decor'
a = np.asarray(Image.open(os.path.join(T, 'langan.png')).convert('RGBA')).astype(int)
s = np.asarray(Image.open(os.path.join(T, 'langan_s.png')).convert('RGBA')).astype(int)
H, W = a.shape[:2]
green = (a[..., 1] > a[..., 0] + 20) & (a[..., 3] > 20)
yellow = (a[..., 0] > 80) & (a[..., 1] > 60) & (a[..., 2] < 80) & (a[..., 3] > 20)
em = s[..., 3] > 0
print('green px', int(green.sum()), 'yellow px', int(yellow.sum()), 'emissive-alpha px', int(em.sum()))
print('emission 落在 green:', int((em & green).sum()), ' 落在 yellow:', int((em & yellow).sum()), ' 其它:', int((em & ~green & ~yellow).sum()))
ys, xs = np.where(em)
print('emission 区域 bbox x', xs.min(), xs.max(), 'y', ys.min(), ys.max())
ys, xs = np.where(yellow)
print('yellow 区域 bbox x', xs.min(), xs.max(), 'y', ys.min(), ys.max(), ' 像素数', len(xs))
# emission 值的分布
vals, cnt = np.unique(s[..., 3][em], return_counts=True)
print('emission alpha values:', list(zip(vals.tolist(), cnt.tolist()))[:14])
# 打印小地图（emission）
for y in range(0, H, 2):
    row = ''
    for x in range(0, W, 1):
        if em[y, x]: row += 'E'
        elif green[y, x]: row += 'g'
        elif yellow[y, x]: row += 'Y'
        else: row += '.'
    print('%2d %s' % (y, row))
