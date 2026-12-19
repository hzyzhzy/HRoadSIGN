# -*- coding: utf-8 -*-
"""彩蛋：让路名文字「压在角色图上」，而不是被角色图挤到右边。

背景：洛天依那张是横构图（373x252，宽>高），按比例算出来的角色区宽度有 1.15H，
      把路名起点推得很右，字区被压缩。

用户提的更简单：图不用再裁，文字直接压上去。

修法：对被宽度上限截断的图（dw < rawW），把布局锚点 dx0 固定成 W * EGG_TEXT_X，
      于是 tx = dx0 + dw + gap 变成固定值 —— 文字位置不再受图片宽度影响，
      而图片仍然可以画到 0.85H 那么宽，右边那部分就被文字压住。
      ⚠ 初音的 rawW(0.76H) 没到上限，不走这个分支，行为完全不变。
"""
import io
import sys

P = r'src\main\java\com\hzy\lupai\render\RoadNamePainter.java'
s = io.open(P, encoding='utf-8').read()

old = '''                    g.drawImage(dirImg, ix, iy, iw, ih, null);
                    dx0 = dx;
                    // 下面的通用 drawImage 不要再画一遍
                    dirImg = null;'''

new = '''                    g.drawImage(dirImg, ix, iy, iw, ih, null);
                    // ★ 文字压在图上：布局锚点固定，不再受图片实际宽度影响。
                    //   tx = dx0 + dw + gap 会因此变成定值，字区宽窄恒定。
                    //   ⚠ 只有「被宽度上限截断」的图会走到这里（洛天依这类横构图）；
                    //     初音 rawW 没到上限，走原路径，一个像素都没动。
                    dx0 = Math.round(W * EGG_TEXT_X) - dw - gap;
                    if (dx0 < 0) dx0 = 0;
                    // 下面的通用 drawImage 不要再画一遍
                    dirImg = null;'''

if old not in s:
    print('锚点未找到')
    sys.exit(1)
s = s.replace(old, new, 1)

# 常量：文字起始位置（占牌宽比例）
anchor = 'private static final float EGG_MAX_W_RATIO'
i = s.find(anchor)
j = s.find('\n', i) + 1
s = s[:j] + '''    /** 路名文字的固定起始位置（占牌宽）。被截断的彩蛋图会把字压到这里，不再被图挤走 */
    private static final float EGG_TEXT_X = 0.30f;
''' + s[j:]

io.open(P, 'w', encoding='utf-8').write(s)
print('已改：文字固定压在 W*0.30 处')
