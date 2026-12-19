# -*- coding: utf-8 -*-
"""生成「出口编号小牌」的预制底图 exit_badge.png（不含编号）。

格式来源：高速公路指示牌21.pptx 第 1 页（绿底白字「出口」+ 白色椭圆 + 编号）
+ 用户 2026-12-15 的修正：
  - 边框不是整圈白边：**最外缘是绿色，内侧一条白色细线**（量自安全区示意图）
  - 「出口」两字用交通 A 型字体（= 模组内置 sign.ttf）
  - 椭圆几何、安全区按 pptx / 安全区图
输出 1024x512：外圈绿 0.0092W → 白线 0.0123W → 绿底；椭圆 x 0.366~0.957 y 0.119~0.881；
「出口」中心 (0.20, 0.50)，字高 0.274H。
"""
import io
import os
from PIL import Image, ImageDraw, ImageFont

W, H = 1024, 512
OUT = r'src\main\resources\assets\lupai\textures\sign\exit_badge.png'
SIGN_TTF = r'src\main\resources\assets\lupai\font\sign.ttf'   # 交通 A 型字体
GREEN = (0, 125, 52)
WHITE = (255, 255, 255)

img = Image.new('RGBA', (W, H), (0, 0, 0, 0))
d = ImageDraw.Draw(img)

# 圆角矩形：最外圈绿底（从 inset 0.017 开始）
ix = round(0.017 * W)
iy = round(0.0168 * H)
x0, y0, x1, y1 = ix, iy, W - ix, H - iy
radius = round(0.045 * min(W, H))
d.rounded_rectangle([x0, y0, x1, y1], radius=radius, fill=GREEN + (255,))

# 内侧白色细线：离线 0.0092W，线宽 0.0123W（外面那圈仍是绿色）
band = round(0.0092 * W)
lw = max(2, round(0.0123 * W))
d.rounded_rectangle([x0 + band, y0 + band, x1 - band, y1 - band],
                    radius=max(1, radius - band), outline=WHITE + (255,), width=lw)

# 右侧白色椭圆（pptx）
ex0, ey0, ex1, ey1 = round(0.3659 * W), round(0.1189 * H), round(0.9571 * W), round(0.8811 * H)
d.ellipse([ex0, ey0, ex1, ey1], fill=WHITE + (255,))

# 左侧「出口」白字：交通 A 型字体，中心 (0.20, 0.50)，字高 0.274H
target_h = 0.274 * H
probe = ImageFont.truetype(SIGN_TTF, 200)
bb = d.textbbox((0, 0), "出口", font=probe)
h0 = bb[3] - bb[1]
size = max(8, round(200 * target_h / max(1, h0)))
font = ImageFont.truetype(SIGN_TTF, size)
bb = d.textbbox((0, 0), "出口", font=font)
tw, th = bb[2] - bb[0], bb[3] - bb[1]
tx = round(0.20 * W - tw / 2) - bb[0]
ty = round(0.50 * H - th / 2) - bb[1]
d.text((tx, ty), "出口", font=font, fill=WHITE + (255,))

img.save(OUT, 'PNG')
print('已生成', OUT, img.size, ' 出口字体=', os.path.basename(SIGN_TTF), 'size=', size)
