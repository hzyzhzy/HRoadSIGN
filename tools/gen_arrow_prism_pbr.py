# -*- coding: utf-8 -*-
"""生成诱导标正面反光材料的贴图（可复现，幂等）：
  arrow_*_n.png —— 微棱镜反光格法线（2px 一个微棱锥，棋盘交替倾斜方向；幅度小到 ±0.08 ≈ ±4.6°）；
                    LabPBR 法线：R=X、G=Y（DirectX / 贴图空间 Y 向下）、B=Z；A=255。
  arrow_*_s.png —— LabPBR 高光贴图：R=225（光滑度，roughness≈0.12）、G=120（介质 F0≈0.47）、
                   B=0（无孔隙）、A=255（不发光）。
不画到颜色贴图上：_n / _s 是独立贴图，由 Oculus/Iris 的 PBR 管线读取。
"""
import os
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'
NAMES = ['arrow_left_green', 'arrow_right_green', 'arrow_left_gold', 'arrow_right_gold']
CELL = 2
STRENGTH = 0.32   # ±0.08 → 最大约 4.6°；2px 小格（64/2 = 32×32 格）不产生大块明暗


def make_normal():
    W = 64
    y, x = np.mgrid[0:W, 0:W].astype(np.float32)
    # 对称四棱锥：格内中心为 ±0.25，相邻格棋盘翻转（微棱镜反光方向交替）
    cx = ((x % CELL) + 0.5) / CELL - 0.5
    cy = ((y % CELL) + 0.5) / CELL - 0.5
    sgn = np.where(((x // CELL + y // CELL) % 2) == 0, 1.0, -1.0).astype(np.float32)
    nx = cx * STRENGTH * sgn
    ny = cy * STRENGTH * sgn
    nz = np.sqrt(np.clip(1.0 - nx * nx - ny * ny, 0.05, 1.0))
    out = np.zeros((W, W, 4), np.uint8)
    out[..., 0] = np.clip((nx * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 1] = np.clip((ny * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 2] = np.clip((nz * 0.5 + 0.5) * 255, 0, 255).astype(np.uint8)
    out[..., 3] = 255
    return out


def main():
    nrm = make_normal()
    # 统计
    nx = nrm[..., 0] / 255.0 * 2 - 1; ny = nrm[..., 1] / 255.0 * 2 - 1; nz = nrm[..., 2] / 255.0 * 2 - 1
    L = np.sqrt(nx * nx + ny * ny + nz * nz)
    ang = np.degrees(np.arccos(np.clip(nz / L, -1, 1)))
    print('normal: nx %.3f..%.3f ny %.3f..%.3f |n| %.4f..%.4f tilt mean %.2f max %.2f deg' % (
        nx.min(), nx.max(), ny.min(), ny.max(), L.min(), L.max(), ang.mean(), ang.max()))
    for n in NAMES:
        Image.fromarray(nrm, 'RGBA').save(os.path.join(T, n + '_n.png'))
        s = np.zeros((64, 64, 4), np.uint8)
        s[..., 0] = 225   # smoothness
        s[..., 1] = 120   # F0 ≈ 0.47（反光膜介质）
        s[..., 2] = 0     # porosity
        s[..., 3] = 255   # 不发光
        Image.fromarray(s, 'RGBA').save(os.path.join(T, n + '_s.png'))
        print('saved', n + '_n.png', n + '_s.png')


if __name__ == '__main__':
    main()
