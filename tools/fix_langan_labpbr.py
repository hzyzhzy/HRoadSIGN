# -*- coding: utf-8 -*-
"""修复 langan 护栏 PBR（可重复执行，幂等）：
1) langan_e.png 只保留金色灯像素（其余 transparent alpha=0），叠加层不再盖黑本体；
2) langan_s.png 按 LabPBR 1.3 重做：金属灰高光滑+金属(G=230 铁)，绿色漆面为电介质，仅黄灯发光(A=254)。
只改 langan.png 对应的两张派生贴图，不碰 baseColor / _n / 其它模型。
"""
import os
import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
T = os.path.join(ROOT, r"src\main\resources\assets\lupai\textures\decor")

base = np.asarray(Image.open(os.path.join(T, "langan.png")).convert("RGBA")).astype(np.int32)
h, w = base.shape[:2]
R, G, B, A = base[..., 0], base[..., 1], base[..., 2], base[..., 3]
alpha = A > 20
colored = ((G > R + 14) | (B > R + 14) | ((R > G + 20) & (G > B + 20))) & alpha
yel = (R > 100) & (G > 80) & (B < 80) & alpha
grey = alpha & (~colored | yel)   # 金色灯也先归 grey，随后被 s[yel] 覆盖
print("alpha px", int(alpha.sum()), "metal px", int((grey & ~yel).sum()),
      "plastic px", int((colored & ~yel).sum()), "lamp px", int(yel.sum()))

# ---------- 1) langan_s.png：LabPBR 1.3
s = np.zeros((h, w, 4), dtype=np.uint8)
s[..., 0] = 60
s[..., 1] = 40
s[..., 2] = 0
s[..., 3] = 255
s[grey & ~yel] = (190, 230, 0, 255)   # 金属：光滑 + Iron F0
s[colored & ~yel] = (110, 60, 0, 255) # 绿色漆面：电介质、中等光滑、不发光
s[yel] = (110, 60, 0, 254)            # 仅黄灯：100% 自发光
Image.fromarray(s, "RGBA").save(os.path.join(T, "langan_s.png"))

# ---------- 2) langan_e.png：透明底，仅黄灯像素不透明发光
e = np.zeros((h, w, 4), dtype=np.uint8)
br = base[yel]
e[yel, 0] = np.clip(br[:, 0] * 1.6 + 30, 0, 255).astype(np.uint8)
e[yel, 1] = np.clip(br[:, 1] * 1.55 + 25, 0, 255).astype(np.uint8)
e[yel, 2] = 20
e[yel, 3] = 255
Image.fromarray(e, "RGBA").save(os.path.join(T, "langan_e.png"))
print("saved langan_s.png (%d bytes), langan_e.png (%d bytes)" % (
    os.path.getsize(os.path.join(T, "langan_s.png")), os.path.getsize(os.path.join(T, "langan_e.png"))))
