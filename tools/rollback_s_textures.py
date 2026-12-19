# -*- coding: utf-8 -*-
"""回退：恢复 _s 贴图为源包 RGB + 仅黄灯发光(254)，其余 255。"""
import os, shutil
import numpy as np
from PIL import Image

SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'
T = r'src\main\resources\assets\lupai\textures\decor'

SRCS = {
    'langan10_s.png': SRC + r'\langan\langan10_s.png',
    'langan11_s.png': SRC + r'\langan\langan11_s.png',
    'lupai1_s.png': SRC + r'\lupai\lupai1_s.png',
    'lupai2_s.png': SRC + r'\lupai\lupai2_s.png',
}
# ⚠ langan_s.png 已按 LabPBR 重做（金属 190/230/0，仅黄灯 A=254），不要回退成源包的灰色描边图
for dst, src in SRCS.items():
    im = Image.open(src).convert('RGBA')
    a = np.asarray(im).astype(np.uint8).copy()
    a[..., 3] = 255      # 默认不发光
    Image.fromarray(a, 'RGBA').save(os.path.join(T, dst))
    print('restored', dst)
