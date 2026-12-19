# -*- coding: utf-8 -*-
"""重做法线图 _n.png：不再按亮度做浮雕（会在色块边界造出不自然的界线）。

改成按「物体实际的形状」：只用贴图的 alpha 轮廓（镂空/切口边缘）做倒角法线 ——
从透明边界往里做逐级收缩，得到圆润的倒角高度，再求梯度成法线；
完全不透明（没有切口）的贴图就是平法线 (128,128,255)。
"""
import os
import numpy as np
from PIL import Image

TEX = r'src\main\resources\assets\lupai\textures\decor'
NAMES = ['texture3', 'texture1', 'langan', 'langan2', 'langan3',
         'langan5', 'langan6', 'langan10', 'langan11', 'langan7', 'ludeng1', 'lupai1', 'lupai2']


def erode(m):
    e = m.copy()
    e &= np.roll(m, 1, 0)
    e &= np.roll(m, -1, 0)
    e &= np.roll(m, 1, 1)
    e &= np.roll(m, -1, 1)
    return e


def make(name):
    im = Image.open(os.path.join(TEX, name + '.png')).convert('RGBA')
    a = np.asarray(im).astype(np.float32)
    h, w = a.shape[:2]
    alpha = a[..., 3] / 255.0
    mask = alpha > 0.3
    out = np.zeros((h, w, 4), dtype=np.uint8)
    out[..., 0] = 128
    out[..., 1] = 128
    out[..., 2] = 255
    out[..., 3] = 255
    if mask.any() and not mask.all():
        # 倒角高度：边缘向内逐级降低
        hgt = np.zeros((h, w), np.float32)
        e = mask.copy()
        for k in range(0, 5):
            hgt += e.astype(np.float32) * (0.75 ** k)
            e = erode(e)
        # 轻微平滑（3x3 均值），让倒角圆润
        sm = hgt.copy()
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                if dy == 0 and dx == 0:
                    continue
                sm += np.roll(np.roll(hgt, dy, 0), dx, 1)
        sm /= 10.0
        gx = (np.roll(sm, -1, 1) - np.roll(sm, 1, 1)) * 0.5
        gy = (np.roll(sm, -1, 0) - np.roll(sm, 1, 0)) * 0.5
        strength = 1.6
        nx = -gx * strength
        ny = gy * strength
        nz = np.ones_like(nx)
        ln = np.sqrt(nx * nx + ny * ny + nz * nz)
        nx /= ln
        ny /= ln
        nz /= ln
        out[..., 0] = np.clip((nx * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
        out[..., 1] = np.clip((ny * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
        out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
        kind = 'bevel'
    else:
        kind = 'flat'
    Image.fromarray(out, 'RGBA').save(os.path.join(TEX, name + '_n.png'))
    print('%-12s %s (%s)' % (name, kind, 'alpha轮廓倒角' if kind == 'bevel' else '平法线'))


for n in NAMES:
    make(n)
print('normals regenerated')
