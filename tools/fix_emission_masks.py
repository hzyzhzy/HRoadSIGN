# -*- coding: utf-8 -*-
"""修 PBR _s 贴图的自发光通道（LabPBR 中 _s 的 alpha = emission）：
Oculus 把 _s 的 alpha 当自发光强度；资源包给的 _s 几乎整张 alpha>0 → 整个护栏都在发光。
改成：只有黄色小灯（langan.png 里的黄色像素）alpha=255，其余全部 alpha=0（不发光）。
"""
import os
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'


def fix(base_name, s_name, keep_yellow):
    base = np.asarray(Image.open(os.path.join(T, base_name)).convert('RGBA')).astype(int)
    s = np.asarray(Image.open(os.path.join(T, s_name)).convert('RGBA')).copy()
    h, w = s.shape[:2]
    alpha = np.zeros((h, w), dtype=np.uint8)
    if keep_yellow:
        yel = (base[..., 0] > 80) & (base[..., 1] > 60) & (base[..., 2] < 80) & (base[..., 3] > 20)
        alpha[yel] = 255
    s[..., 3] = alpha
    Image.fromarray(s, 'RGBA').save(os.path.join(T, s_name))
    print('%-16s 保留黄色发光像素: %d' % (s_name, int((alpha > 0).sum())))


# ⚠ langan_s.png 由 LabPBR 重做版维护（金属 A=255、黄灯 A=254），不要在这里改它的 alpha
fix('langan10.png', 'langan10_s.png', False)  # 桥梁护栏1：无黄灯 → 全不发光
fix('langan11.png', 'langan11_s.png', False)  # 桥梁护栏2：无黄灯 → 全不发光
fix('lupai1.png', 'lupai1_s.png', False)      # 诱导标：不是灯 → 全不发光
fix('lupai2.png', 'lupai2_s.png', False)
print('emission masks fixed')
