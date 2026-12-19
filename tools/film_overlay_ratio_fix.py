# -*- coding: utf-8 -*-
"""透明反光膜：把反光像素占比大幅降低（规律斜纹 (x+y)%6==0，约 1/6），其余像素完全透明+平法线+低反射，
   让下面原牌面的颜色看得清。反光粒仍是 1px 细密微棱镜。"""
import os
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'
W = 256
yy, xx = np.mgrid[0:W, 0:W]
mask = ((xx + yy) % 6 == 0)          # 约 1/6 像素 = 反光粒

# 颜色贴图：只有 mask 像素有颜色（半透明白膜），其余 alpha=0 完全透明
col = np.zeros((W, W, 4), np.uint8)
col[mask, 0] = 255; col[mask, 1] = 255; col[mask, 2] = 255; col[mask, 3] = 120
Image.fromarray(col, 'RGBA').save(os.path.join(T, 'film_overlay.png'))

# 法线：mask 像素微棱镜（按像素交错倾斜 ±0.26）；其余平法线 (128,128,255)
sx = np.where((xx % 2) == 0, 1.0, -1.0)
sy = np.where((yy % 2) == 0, 1.0, -1.0)
nx = np.where(mask, 0.26 * sx, 0.0)
ny = np.where(mask, 0.26 * sy, 0.0)
nz = np.sqrt(np.clip(1 - nx * nx - ny * ny, 0.05, 1))
n = np.zeros((W, W, 4), np.uint8)
n[..., 0] = np.clip((nx * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
n[..., 1] = np.clip((ny * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
n[..., 2] = np.clip((nz * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
n[..., 3] = 255
Image.fromarray(n, 'RGBA').save(os.path.join(T, 'film_overlay_n.png'))

# _s：mask 像素高光滑高反射；其余低光滑低反射（并且颜色贴图 alpha=0 本来就看不见）
s = np.zeros((W, W, 4), np.uint8)
s[..., 0] = 20; s[..., 1] = 25; s[..., 2] = 0; s[..., 3] = 255
s[mask, 0] = 225
s[mask, 1] = 120
Image.fromarray(s, 'RGBA').save(os.path.join(T, 'film_overlay_s.png'))
print('film_overlay: 反光像素 %d / %d (%.1f%%)，其余透明保持原色' % (int(mask.sum()), W * W, 100 * mask.sum() / (W * W)))

