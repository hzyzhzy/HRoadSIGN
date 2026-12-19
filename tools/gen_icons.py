# -*- coding: utf-8 -*-
"""重画两个物品图标（原来重合）：
  sign_poster2.png        双面海报路牌：一根杆 + 左右两块牌面（两种不同颜色/图案）
  highway_info_screen.png 高速公路信息屏：双立柱龙门架 + 横杆 + 上方黑色 LED 屏（红点阵）
"""
from PIL import Image, ImageDraw

OUT = r'src\main\resources\assets\lupai\textures\item'

GREEN = (11, 122, 58, 255)
BLUE = (27, 78, 169, 255)
WHITE = (245, 245, 245, 255)
POLE = (74, 79, 87, 255)
POLE_HI = (107, 113, 124, 255)


def poster2():
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    # 主杆
    d.rectangle([15, 2, 16, 31], fill=POLE)
    d.line([15, 2, 15, 31], fill=POLE_HI)
    # 左牌（绿色高速牌）
    d.rectangle([1, 7, 13, 20], fill=GREEN)
    d.rectangle([1, 7, 13, 20], outline=WHITE)
    d.polygon([(3, 17), (6, 12), (8, 15), (10, 11), (12, 17)], fill=(230, 240, 235, 255))
    d.ellipse([9, 9, 11, 11], fill=(255, 224, 120, 255))
    # 右牌（蓝色海报）
    d.rectangle([18, 7, 30, 20], fill=BLUE)
    d.rectangle([18, 7, 30, 20], outline=WHITE)
    d.rectangle([20, 10, 28, 11], fill=(230, 235, 250, 255))
    d.rectangle([20, 13, 26, 14], fill=(200, 212, 240, 255))
    d.rectangle([20, 16, 27, 17], fill=(200, 212, 240, 255))
    im.save(OUT + r'\sign_poster2.png')


def info_screen():
    im = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    # 两根立柱
    for x in (4, 26):
        d.rectangle([x, 12, x + 1, 31], fill=POLE)
        d.line([x, 12, x, 31], fill=POLE_HI)
    # 横杆
    d.rectangle([2, 14, 29, 15], fill=POLE)
    # 桁架斜杆（简单示意）
    for x in range(6, 26, 4):
        d.line([x, 15, x + 2, 18], fill=POLE_HI)
        d.line([x + 2, 18, x + 4, 15], fill=POLE_HI)
    # LED 屏
    d.rectangle([7, 3, 24, 12], fill=(12, 14, 16, 255))
    d.rectangle([7, 3, 24, 12], outline=(60, 66, 72, 255))
    # 红点阵（三行点缀）
    for y, xs in ((5, range(9, 23, 2)), (7, range(10, 22, 2)), (9, range(11, 21, 2))):
        for x in xs:
            d.point((x, y), fill=(255, 70, 60, 255))
            if x < 23:
                d.point((x + 1, y), fill=(255, 70, 60, 255))
    im.save(OUT + r'\highway_info_screen.png')


poster2()
info_screen()
print('两个图标已重画')
