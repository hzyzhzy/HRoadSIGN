# -*- coding: utf-8 -*-
"""在子代理那版 arrow_* 反光贴图基础上：用规律排布让更多像素保持不反光原色。
   规律：(x + y) % 3 == 0 的像素（约 1/3，均匀斜纹）保留微棱镜法线 + 高光滑/高反射 PBR；
   其余 2/3 像素：平法线 (128,128,255)、低光滑低反射 (R=25,G=30)、不发光 A=255 → 显示贴图原色。
   另外把 lupai1/lupai2 的 _n 改回平法线、_s 还原源包，避免杆子等被反光覆盖。"""
import os, shutil
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'
SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails\lupai'

NAMES = ['arrow_left_green', 'arrow_right_green', 'arrow_left_gold', 'arrow_right_gold']
W = 64
yy, xx = np.mgrid[0:W, 0:W]
mask = ((xx + yy) % 3 == 0)          # 规律斜纹：反光像素
for n in NAMES:
    nrm = np.asarray(Image.open(os.path.join(T, n + '_n.png')).convert('RGBA')).astype(np.float32)
    # 解码已有微棱镜法线；非反光像素改为平法线
    r = nrm[..., 0] / 255.0 * 2 - 1
    g = nrm[..., 1] / 255.0 * 2 - 1
    r2 = np.where(mask, r, 0.0)
    g2 = np.where(mask, g, 0.0)
    nz = np.sqrt(np.clip(1 - r2 * r2 - g2 * g2, 0.05, 1))
    out = np.zeros((W, W, 4), np.uint8)
    out[..., 0] = np.clip((r2 * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 1] = np.clip((g2 * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 3] = 255
    Image.fromarray(out, 'RGBA').save(os.path.join(T, n + '_n.png'))

    s = np.zeros((W, W, 4), np.uint8)
    s[..., 0] = 25; s[..., 1] = 30; s[..., 2] = 0; s[..., 3] = 255
    s[mask, 0] = 225
    s[mask, 1] = 120
    Image.fromarray(s, 'RGBA').save(os.path.join(T, n + '_s.png'))
    print('%-18s 反光像素 %d / %d (%.0f%%)' % (n, int(mask.sum()), W * W, 100 * mask.sum() / (W * W)))

# lupai1/lupai2：恢复为非反光（平法线 + 源包 _s），杆子等不再被反光覆盖
flat = np.zeros((16, 16, 4), np.uint8)
flat[..., 0] = 128; flat[..., 1] = 128; flat[..., 2] = 255; flat[..., 3] = 255
for n in ('lupai1', 'lupai2'):
    Image.fromarray(flat, 'RGBA').save(os.path.join(T, n + '_n.png'))
    shutil.copyfile(os.path.join(SRC, n + '_s.png'), os.path.join(T, n + '_s.png'))
    print(n, '_n 平法线，_s 还原源包')
print('done')
