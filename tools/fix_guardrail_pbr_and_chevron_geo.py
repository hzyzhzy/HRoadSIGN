# -*- coding: utf-8 -*-
"""A) 重做 _s 的 PBR 通道（金属光泽）+ 发光；B) 删掉诱导标模型上的黑色 3D 箭头几何。"""
import os, io
import numpy as np
from PIL import Image

T = r'src\main\resources\assets\lupai\textures\decor'
D = r'src\main\resources\assets\lupai\models\decor'


def build_s(base_name, s_name, emissive_yellow):
    base = np.asarray(Image.open(os.path.join(T, base_name)).convert('RGBA')).astype(np.float32)
    h, w = base.shape[:2]
    rgb = base[..., :3]
    R, G, B = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    alpha = base[..., 3] > 20
    # 绿色/黄色/蓝色 等彩色部分：漆面（电介质，低反射、较粗糙）
    colored = ((G > R + 14) | (B > R + 14) | ((R > G + 20) & (G > B + 20)))
    grey = alpha & (~colored)
    out = np.zeros((h, w, 4), dtype=np.float32)
    out[..., 0] = 60      # 默认：粗糙
    out[..., 1] = 40      # F0 ≈ 0.16
    out[..., 2] = 0
    out[..., 3] = 255     # 255 = 不发光
    # 灰色金属部分：高光滑 + 金属（绿通道 230 = Iron）
    out[grey, 0] = 190
    out[grey, 1] = 230
    out[grey, 2] = 0
    # 彩色漆面：稍亮的光滑度
    out[colored & alpha, 0] = 110
    out[colored & alpha, 1] = 60
    if emissive_yellow:
        yel = (R > 100) & (G > 80) & (B < 80) & alpha
        out[yel, 3] = 254
        print('%-16s emissive px %d' % (s_name, int(yel.sum())))
    Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), 'RGBA').save(os.path.join(T, s_name))
    print('rebuilt', s_name, 'metal px', int(grey.sum()), 'colored px', int((colored & alpha).sum()))


build_s('langan.png', 'langan_s.png', True)
build_s('langan10.png', 'langan10_s.png', False)
build_s('langan11.png', 'langan11_s.png', False)
build_s('lupai1.png', 'lupai1_s.png', False)
build_s('lupai2.png', 'lupai2_s.png', False)

# ---------- B) 删除诱导标黑色 3D 箭头几何 ----------
for mid in ['chevron_bent_left', 'chevron_bent_right', 'chevron_straight_right', 'chevron_straight_left',
            'chevron_bent_right_rev', 'chevron_straight_left_s', 'chevron_straight_right_s']:
    p = os.path.join(D, mid + '.obj')
    txname = 'lupai1.png' if not mid.endswith('_s') else 'lupai2.png'
    tex = Image.open(os.path.join(T, txname)).convert('RGBA')
    W, H = tex.size
    lines = io.open(p, encoding='utf-8', errors='replace').read().splitlines()
    VT = []
    for l in lines:
        if l.startswith('vt '):
            a = l.split(); VT.append((float(a[1]), float(a[2])))
    out = []
    removed = 0
    cur = 'none'
    for l in lines:
        if l.startswith('usemtl'):
            cur = l.split()[1]
            out.append(l); continue
        if l.startswith('f '):
            if cur == 'arrow':          # 牌面正面（新画的箭头贴图）保留
                out.append(l); continue
            ids = [t.split('/') for t in l.split()[1:]]
            # 用第一个有 vt 的顶点采样主贴图颜色
            col = None
            for q in ids:
                if len(q) > 1 and q[1]:
                    u, v = VT[int(q[1]) - 1]
                    x = min(W - 1, max(0, int(u * W))); y = min(H - 1, max(0, int(v * H)))
                    col = tex.getpixel((x, y)); break
            if col is not None and col[0] < 12 and col[1] < 12 and col[2] < 12:
                removed += 1
                continue
        out.append(l)
    io.open(p, 'w', encoding='utf-8', newline='\n').write('\n'.join(out) + '\n')
    print('%-26s removed black faces: %d' % (mid, removed))
print('done')
