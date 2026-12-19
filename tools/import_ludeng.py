# -*- coding: utf-8 -*-
"""拷入路灯 ludeng1.obj / 贴图，并生成法线图；同时补齐法线生成函数。"""
import os, shutil
import numpy as np
from PIL import Image

SRC = r'C:\minecraftje\.minecraft\versions\HZYMTR\config\paxi\resourcepacks\[NTE]交通与道路0.4.0\assets\mtrsteamloco\eyecandies\ludeng'
DST_MODELS = r'src\main\resources\assets\lupai\models\decor'
DST_TEX = r'src\main\resources\assets\lupai\textures\decor'

shutil.copyfile(os.path.join(SRC, 'ludeng1.obj'), os.path.join(DST_MODELS, 'street_lamp.obj'))
shutil.copyfile(os.path.join(SRC, 'ludeng1.png'), os.path.join(DST_TEX, 'ludeng1.png'))


def make_normal(tex_name):
    im = Image.open(os.path.join(DST_TEX, tex_name)).convert('RGBA')
    a = np.asarray(im).astype(np.float32) / 255.0
    lum = 0.299 * a[..., 0] + 0.587 * a[..., 1] + 0.114 * a[..., 2]
    lum = lum * (a[..., 3] > 0.05)
    h, w = lum.shape
    gx = (np.roll(lum, -1, axis=1) - np.roll(lum, 1, axis=1)) * 1.5 \
        + (np.roll(np.roll(lum, -1, 0), -1, 1) - np.roll(np.roll(lum, 1, 0), 1, 1)) * 0.5 \
        + (np.roll(np.roll(lum, 1, 0), -1, 1) - np.roll(np.roll(lum, -1, 0), 1, 1)) * 0.5
    gy = (np.roll(lum, -1, axis=0) - np.roll(lum, 1, axis=0)) * 1.5 \
        + (np.roll(np.roll(lum, -1, 0), -1, 1) - np.roll(np.roll(lum, 1, 0), 1, 1)) * 0.5 \
        + (np.roll(np.roll(lum, -1, 0), 1, 1) - np.roll(np.roll(lum, 1, 0), -1, 1)) * 0.5
    strength = 3.0
    nx = -gx * strength
    ny = gy * strength
    nz = np.ones_like(nx)
    ln = np.sqrt(nx * nx + ny * ny + nz * nz)
    nx /= ln; ny /= ln; nz /= ln
    out = np.zeros((h, w, 4), dtype=np.uint8)
    out[..., 0] = np.clip((nx * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 1] = np.clip((ny * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255.0, 0, 255).astype(np.uint8)
    out[..., 3] = 255
    Image.fromarray(out, 'RGBA').save(os.path.join(DST_TEX, tex_name[:-4] + '_n.png'))
    print('normal', tex_name)


make_normal('ludeng1.png')
print('street_lamp 拷入完成')
