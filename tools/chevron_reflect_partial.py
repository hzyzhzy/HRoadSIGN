# -*- coding: utf-8 -*-
"""诱导标反光膜：全表面均匀、有规律地排布（不是随机，也不是大块分区）。
   规律： (x + y) % 3 == 0 的像素 = 反光像素（约 1/3，斜向细纹排布）→
        微棱镜法线（按格子交替的小倾角）+ 高光滑(R=225)/高反射(G=120) PBR
   其余 2/3 像素：保持不反光的原色 → 平法线 (128,128,255)，_s 低光滑(R=25)/低反射(G=30)
   全部 alpha=255（不发光）。"""
import os
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'


def build(name, period=3, phase=0):
    im = Image.open(os.path.join(T, name + '.png')).convert('RGBA')
    a = np.asarray(im).astype(np.float32)
    H, W = a.shape[:2]
    A = a[..., 3]
    yy, xx = np.mgrid[0:H, 0:W]
    mask = ((xx + yy + phase) % period == 0) & (A > 20)   # 规律斜纹：反光像素
    # 微棱镜法线：反光像素按 (x%2, y%2) 交替的小倾角，有规律
    nx = np.zeros((H, W), np.float32); ny = np.zeros((H, W), np.float32)
    sx = np.where((xx % 2) == 0, 1.0, -1.0)
    sy = np.where((yy % 2) == 0, 1.0, -1.0)
    nx[mask] = 0.22 * sx[mask]
    ny[mask] = 0.22 * sy[mask]
    nz = np.sqrt(np.clip(1 - nx * nx - ny * ny, 0.05, 1))
    out = np.zeros((H, W, 4), np.uint8)
    out[..., 0] = np.clip((nx * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 1] = np.clip((ny * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 3] = 255
    Image.fromarray(out, 'RGBA').save(os.path.join(T, name + '_n.png'))

    s = np.zeros((H, W, 4), np.uint8)
    s[..., 0] = 25; s[..., 1] = 30; s[..., 2] = 0; s[..., 3] = 255
    s[mask, 0] = 225
    s[mask, 1] = 120
    Image.fromarray(s, 'RGBA').save(os.path.join(T, name + '_s.png'))
    print('%-7s 反光像素 %d / %d (%.0f%%)，非反光原色 %d（斜纹 (x+y)%%%d==0）' % (
        name, int(mask.sum()), H * W, 100 * mask.sum() / (H * W), int(H * W - mask.sum()), period))


build('lupai1', 3, 0)
build('lupai2', 3, 0)
print('done')
