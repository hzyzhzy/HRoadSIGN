# -*- coding: utf-8 -*-
"""黄色小灯整块菱形区域（含较暗的金色像素）统一发光：
   - langan_e.png：灯外透明（alpha=0），灯内（alpha=255）使用原色（略提亮）
   - langan_s.png：源包 RGB 原件，alpha 255；灯区域全部 254（100% 发光）"""
import os
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'
SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'

base = np.asarray(Image.open(os.path.join(T, 'langan.png')).convert('RGBA')).astype(int)
H, W = base.shape[:2]
# 菱形灯区域：bbox x 21..31, y 45..59 内所有不透明像素（不再按亮度阈值筛）
box = np.zeros((H, W), bool)
box[44:61, 20:33] = True
lamp = box & (base[..., 3] > 20) & (base[..., 0] > 30) & (base[..., 2] < 120) & (base[..., 0] > base[..., 2] + 25)
print('lamp pixels:', int(lamp.sum()))

# ---- langan_e：只亮灯 ----
e = np.zeros((H, W, 4), np.uint8)
e[lamp, 0] = np.clip(base[lamp, 0] * 1.5 + 30, 0, 255)
e[lamp, 1] = np.clip(base[lamp, 1] * 1.45 + 25, 0, 255)
e[lamp, 2] = 15
e[lamp, 3] = 255
Image.fromarray(e, 'RGBA').save(os.path.join(T, 'langan_e.png'))
print('langan_e: 亮像素', int((e[..., 3] > 0).sum()))

# ---- langan_s：RGB 源包原件；alpha：灯 254，其余 255 ----
s = np.asarray(Image.open(os.path.join(SRC, 'langanb', 'langan_s.png')).convert('RGBA')).astype(np.uint8).copy()
s[..., 3] = 255
s[lamp, 3] = 254
Image.fromarray(s, 'RGBA').save(os.path.join(T, 'langan_s.png'))
print('langan_s: 发光 alpha=254 像素', int((s[..., 3] == 254).sum()))
