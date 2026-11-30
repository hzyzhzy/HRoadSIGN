# -*- coding: utf-8 -*-
"""小牌路名「字不在一条线」：glyphShape 现在按 em 缩放（字号统一了），但仍是按 ink *顶部*
   对齐，而不同字的 ink 高度不同 -> 底部参差。改成按 ink 底部（≈基线）对齐。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\SmallSignPainter.java'
s = io.open(p, encoding='utf-8').read()

old = '''        double sc = inkH / (cnFont.getSize2D() * 0.94);
        AffineTransform at = AffineTransform.getTranslateInstance(-b.getX() * sc, -b.getY() * sc);'''
new = '''        double sc = inkH / (cnFont.getSize2D() * 0.94);
        // 按 ink *底部*（≈基线）对齐：不同字的 ink 高度不一样，按顶部对齐会让底部参差，
        // 一行字看起来就不在一条线上。
        AffineTransform at = AffineTransform.getTranslateInstance(-b.getX() * sc, -b.getMaxY() * sc);'''
assert old in s, 'glyphShape anchor'
s = s.replace(old, new, 1)

old2 = '''                g.translate(cxs[i] - CN_INK_H / 2.0, inkTop);
                g.fill(s);'''
new2 = '''                // 底部对齐 -> 传的是「原字底部」的 y
                g.translate(cxs[i] - CN_INK_H / 2.0, inkTop + CN_INK_H);
                g.fill(s);'''
assert old2 in s, 'translate anchor'
s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('基线对齐 ok')
