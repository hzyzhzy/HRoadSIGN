# -*- coding: utf-8 -*-
"""把 NTE 交通与道路资源包里的护栏/隔离带/轮廓桩/鱼骨线导入我们模组。

- OBJ → assets/lupai/models/decor/<id>.obj
- 主贴图 → assets/lupai/textures/decor/<name>.png
- 原包已有 PBR（_s）与自发光（_e）→ 原样拷入 textures/decor/
- 法线图 _n.png：这里按亮度做浮雕式法线（LabPBR 格式：切线空间，R=X G=Y B=Z，A=255）
"""
import os, shutil, sys
import numpy as np
from PIL import Image

SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\rails'
DST_MODELS = r'src\main\resources\assets\lupai\models\decor'
DST_TEX = r'src\main\resources\assets\lupai\textures\decor'
os.makedirs(DST_MODELS, exist_ok=True)
os.makedirs(DST_TEX, exist_ok=True)

# id, obj relative, texture name (in textures/decor after copy), 中文名
MODELS = [
    ('delineator_post',          'model4',              'texture3.png',  '道路轮廓桩'),
    ('fishbone_line_a',          'model5',              'texture1.png',  '道路划线鱼骨线(长)'),
    ('fishbone_line_b',          'model51',             'texture1.png',  '道路划线鱼骨线(短)'),
    ('guardrail_double_wave',    'langanb/langan',      'langan.png',    '道路双波护栏'),
    ('guardrail_triple_wave',    'langanb/langan9',     'langan.png',    '道路三波护栏'),
    ('highway_median',           'langanb/langan4',     'langan.png',    '道路高速隔离带1'),
    ('divider_barrier_1',        'langan/langan2',      'langan2.png',   '道路隔离栏1'),
    ('divider_barrier_2',        'langan/langan5',      'langan5.png',   '道路隔离栏2'),
    ('divider_barrier_3',        'langan/langan6',      'langan6.png',   '道路隔离栏3'),
    ('guardrail_concrete_side',  'langan/langan3',      'langan3.png',   '道路混凝土护栏(侧边式)'),
    ('guardrail_concrete_center','langan/langan8',      'langan3.png',   '道路混凝土护栏(中央式)'),
    ('guardrail_bridge_1',       'langan/langan10',     'langan10.png',  '道路桥梁护栏1'),
    ('guardrail_bridge_2',       'langan/langan11',     'langan11.png',  '道路桥梁护栏2'),
    ('divider_barrier_miku',     'langan/langan7',      'langan7.png',   '道路隔离栏(初音式)'),
]

TEXTURES = [
    ('texture3.png', 'texture3.png'),
    ('texture1.png', 'texture1.png'),
    ('langanb/langan.png', 'langan.png'),
    # ⚠ langan_s.png 不从这里拷源包原件：源包是灰色描边图、不是 LabPBR；用 tools/fix_langan_labpbr.py 生成
    ('langan/langan2.png', 'langan2.png'),
    ('langan/langan3.png', 'langan3.png'),
    ('langan/langan5.png', 'langan5.png'),
    ('langan/langan6.png', 'langan6.png'),
    ('langan/langan10.png', 'langan10.png'),
    ('langan/langan10_s.png', 'langan10_s.png'),
    ('langan/langan11.png', 'langan11.png'),
    ('langan/langan11_s.png', 'langan11_s.png'),
    ('langan/langan7.png', 'langan7.png'),
    ('langan/langan7_e.png', 'langan7_e.png'),
]

for rel, name in TEXTURES:
    shutil.copyfile(os.path.join(SRC, rel), os.path.join(DST_TEX, name))
    print('copied tex', name)

for mid, rel, tex, zh in MODELS:
    shutil.copyfile(os.path.join(SRC, rel + '.obj'), os.path.join(DST_MODELS, mid + '.obj'))
    print('copied obj', mid)


def make_normal(tex_name):
    im = Image.open(os.path.join(DST_TEX, tex_name)).convert('RGBA')
    a = np.asarray(im).astype(np.float32) / 255.0
    lum = 0.299 * a[..., 0] + 0.587 * a[..., 1] + 0.114 * a[..., 2]
    # 透明处当 0
    lum = lum * (a[..., 3] > 0.05)
    h, w = lum.shape
    # sobel（环绕边界，贴图是平铺的）
    def shift(m, dy, dx):
        return np.roll(np.roll(m, dy, axis=0), dx, axis=1)
    gx = (shift(lum, 0, 1) - shift(lum, 0, -1)) * 1.0 \
        + (shift(lum, 1, 1) - shift(lum, 1, -1)) * 0.5 \
        + (shift(lum, -1, 1) - shift(lum, -1, -1)) * 0.5
    gy = (shift(lum, 1, 0) - shift(lum, -1, 0)) * 1.0 \
        + (shift(lum, 1, 1) - shift(lum, -1, 1)) * 0.5 \
        + (shift(lum, 1, -1) - shift(lum, -1, -1)) * 0.5
    strength = 3.0
    nx = -gx * strength
    ny = gy * strength          # 图像 y 向下，法线 Y 向上 → 取反
    nz = np.ones_like(nx)
    ln = np.sqrt(nx * nx + ny * ny + nz * nz)
    nx /= ln; ny /= ln; nz /= ln
    out = np.zeros((h, w, 4), dtype=np.uint8)
    out[..., 0] = np.clip((nx * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 1] = np.clip((ny * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 3] = 255
    outname = tex_name[:-4] + '_n.png'
    Image.fromarray(out, 'RGBA').save(os.path.join(DST_TEX, outname))
    print('normal', outname)


for tex in ['texture3.png', 'texture1.png', 'langan.png', 'langan2.png', 'langan3.png',
            'langan5.png', 'langan6.png', 'langan10.png', 'langan11.png', 'langan7.png']:
    make_normal(tex)

print('done')
