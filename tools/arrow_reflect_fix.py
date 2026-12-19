# -*- coding: utf-8 -*-
"""还原 _s 为源包原件；箭头贴图去掉马赛克（干净底+箭头）；给箭头贴图生成微棱镜反光法线。

⚠ 已被取代：法线/_s 的生成以 tools/gen_arrow_prism_pbr.py 为准（2px 对称微棱锥、±0.08，
   _s: smoothness=225 / F0=120 / A=255）。重跑本脚本 ③④ 会把 _n/_s 退回旧版本。
"""
import os, shutil, math
import numpy as np
from PIL import Image, ImageDraw

SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'
T = r'src\main\resources\assets\lupai\textures\decor'

# ① 还原其它 _s 为源包原件
# ⚠ langan_s.png 不能还原成源包：源包是灰色描边图，不是 LabPBR；还原会让护栏金属丢失金属度/光滑度发黑
for dst, src in {
    'langan10_s.png': SRC + r'\langan\langan10_s.png',
    'langan11_s.png': SRC + r'\langan\langan11_s.png',
    'lupai1_s.png': SRC + r'\lupai\lupai1_s.png',
    'lupai2_s.png': SRC + r'\lupai\lupai2_s.png',
}.items():
    shutil.copyfile(src, os.path.join(T, dst))
    print('restored original', dst)

# ② 干净的箭头贴图（去掉马赛克）
GREEN = (6, 105, 55)
GOLD = (174, 141, 0)


def make_arrow(name, bg, fg):
    im = Image.new('RGBA', (64, 64), bg + (255,))
    d = ImageDraw.Draw(im)
    w = 7
    for x in (4, 21, 38):
        if name.startswith('arrow_right'):
            pts = [(x, 8), (x + 14, 32), (x, 56)]
        else:
            pts = [(x + 14, 8), (x, 32), (x + 14, 56)]
        d.line(pts, fill=fg + (255,), width=w, joint='curve')
    im.save(os.path.join(T, name + '.png'))
    print('clean arrow', name)


make_arrow('arrow_right_green', GREEN, (245, 245, 245))
make_arrow('arrow_left_green', GREEN, (245, 245, 245))
make_arrow('arrow_right_gold', GOLD, (20, 20, 20))
make_arrow('arrow_left_gold', GOLD, (20, 20, 20))


# ③ 反光膜法线：微棱镜小格（每个 4px 小格是一枚小四棱锥/微棱镜）
def micro_prism_normal(name):
    W = 64
    cell = 2
    nx = np.zeros((W, W), np.float32)
    ny = np.zeros((W, W), np.float32)
    for y in range(W):
        for x in range(W):
            cx = (x % cell) / cell - 0.5
            cy = (y % cell) / cell - 0.5
            # 小格朝向：按棋盘交替，让相邻小格反光方向略不同（模拟反光膜）
            sgn = 1.0 if ((x // cell + y // cell) % 2 == 0) else -1.0
            nx[y, x] = cx * 0.24 * sgn
            ny[y, x] = cy * 0.24 * sgn
    nz = np.sqrt(np.clip(1.0 - nx * nx - ny * ny, 0.05, 1.0))
    # DirectX 法线（LabPBR：绿灯向下为 +Y），我们的 ny 用图像 y 向下直接即可
    out = np.zeros((W, W, 4), dtype=np.uint8)
    out[..., 0] = np.clip((nx * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 1] = np.clip((ny * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 3] = 255
    Image.fromarray(out, 'RGBA').save(os.path.join(T, name + '_n.png'))
    print('prism normal', name + '_n.png')


for n in ('arrow_right_green', 'arrow_left_green', 'arrow_right_gold', 'arrow_left_gold'):
    micro_prism_normal(n)

# ④ 反光材料的 _s（PBR）：高光滑 + 高反射（介质 F0 高），不做发光
for name in ('arrow_right_green', 'arrow_left_green', 'arrow_right_gold', 'arrow_left_gold'):
    im = Image.open(os.path.join(T, name + '.png')).convert('RGBA')
    a = np.asarray(im).astype(np.uint8).copy()
    out = np.zeros(a.shape[:2] + (4,), np.uint8)
    out[..., 0] = 210     # R 光滑度（高 → 反光）
    out[..., 1] = 120     # G F0 ≈ 47%（反光膜）
    out[..., 2] = 0
    out[..., 3] = 255     # 不发光
    Image.fromarray(out, 'RGBA').save(os.path.join(T, name + '_s.png'))
    print('reflective _s', name + '_s.png')
print('done')
