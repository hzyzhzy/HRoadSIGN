# -*- coding: utf-8 -*-
"""生成 langan_e.png：透明底，仅金色小灯像素不透明发光（其余 alpha=0，叠加时不会盖黑本体）。"""
import os
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'
base = np.asarray(Image.open(os.path.join(T, 'langan.png')).convert('RGBA')).astype(int)
h, w = base.shape[:2]
yel = (base[..., 0] > 100) & (base[..., 1] > 80) & (base[..., 2] < 80) & (base[..., 3] > 20)
out = np.zeros((h, w, 4), dtype=np.uint8)
# 发光像素：用暖黄色填充（保留 checker 明暗感）
bright = base[yel]
out[yel, 0] = np.clip(bright[:, 0] * 1.6 + 30, 0, 255).astype(np.uint8)
out[yel, 1] = np.clip(bright[:, 1] * 1.55 + 25, 0, 255).astype(np.uint8)
out[yel, 2] = 20
out[yel, 3] = 255          # 只有灯像素不透明；其余保持 (0,0,0,0) 透明
Image.fromarray(out, 'RGBA').save(os.path.join(T, 'langan_e.png'))
print('langan_e.png: 发光像素', int(yel.sum()))

# ---- chevron 法线：按图案（非灰色区域）做浅浮雕 ----
def make_signal_normal(name):
    im = Image.open(os.path.join(T, name + '.png')).convert('RGBA')
    a = np.asarray(im).astype(int)
    grey = np.abs(a[..., 0] - a[..., 1]) < 14
    pat = (~grey) & (a[..., 3] > 20)      # 彩色图案区域（条纹/箭头）
    mask = pat.copy()
    hh, ww = mask.shape
    # 图案向内收缩的浅浮雕高度
    def erode(m):
        e = m.copy()
        e &= np.roll(m, 1, 0); e &= np.roll(m, -1, 0); e &= np.roll(m, 1, 1); e &= np.roll(m, -1, 1)
        return e
    hgt = np.zeros((hh, ww), np.float32)
    e = mask.copy()
    for k in range(0, 4):
        hgt += e.astype(np.float32) * (0.6 ** k)
        e = erode(e)
    # 面板底色略平：在图案边界产生柔和小坡度
    sm = hgt.copy()
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            if dy == 0 and dx == 0: continue
            sm += np.roll(np.roll(hgt, dy, 0), dx, 1)
    sm /= 10.0
    gx = (np.roll(sm, -1, 1) - np.roll(sm, 1, 1)) * 0.5
    gy = (np.roll(sm, -1, 0) - np.roll(sm, 1, 0)) * 0.5
    strength = 2.2
    nx = -gx * strength; ny = gy * strength; nz = np.ones_like(nx)
    ln = np.sqrt(nx * nx + ny * ny + nz * nz)
    nx /= ln; ny /= ln; nz /= ln
    out = np.zeros((hh, ww, 4), dtype=np.uint8)
    out[..., 0] = np.clip((nx * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 1] = np.clip((ny * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 3] = 255
    Image.fromarray(out, 'RGBA').save(os.path.join(T, name + '_n.png'))
    print(name, '_n: 图案像素', int(mask.sum()))

make_signal_normal('lupai1')
make_signal_normal('lupai2')
print('done')
