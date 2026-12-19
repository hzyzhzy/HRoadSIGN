# -*- coding: utf-8 -*-
"""彩蛋角色区加「宽度上限」（只对比例过宽的图生效，初音不受影响）。

背景：
  dw 是按图片比例算的（dw = dh * 图宽/图高）。
  - 初音 1059x1089（比例 0.97）-> dw ≈ 0.76H，字号区正常
  - 洛天依裁半身后 373x252（比例 1.48）-> dw ≈ 1.15H，把路名起点往右挤，
    看起来「人物周围一大片白、字也被压小」

修法：dw = min(按比例算的宽度, H * EGG_MAX_W_RATIO)
      初音的 0.76H 低于上限（0.85H）所以<b>完全不变</b>；
      洛天依被截到 0.85H，图片在框内等比缩放居中。
"""
import io
import sys

P = r'src\main\java\com\hzy\lupai\render\RoadNamePainter.java'
s = io.open(P, encoding='utf-8').read()

old = '''                dh = Math.round(H * EGG_H_RATIO);
                dw = Math.max(1, Math.round(dh * dirImg.getWidth() / (float) dirImg.getHeight()));
                dx = Math.round(H * EGG_MARGIN_RATIO);
                dy = H - dh - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
            } else {'''

new = '''                dh = Math.round(H * EGG_H_RATIO);
                int rawW = Math.max(1, Math.round(dh * dirImg.getWidth() / (float) dirImg.getHeight()));
                // ⚠ 宽度上限：只对「比例过宽」的图生效。
                //   初音 0.97 比例 -> rawW≈0.76H < 上限 0.85H，完全不变；
                //   洛天依裁半身后 1.48 比例 -> rawW≈1.15H 被截到 0.85H，
                //   否则角色区太宽会把路名起点挤右、字看着被压小。
                dw = Math.min(rawW, Math.round(H * EGG_MAX_W_RATIO));
                dx = Math.round(H * EGG_MARGIN_RATIO);
                dy = H - dh - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
                if (dw < rawW) {
                    // 被截过的图要等比缩放并居中，不能拉伸变形
                    float sc = Math.min(dw / (float) dirImg.getWidth(), dh / (float) dirImg.getHeight());
                    int iw = Math.max(1, Math.round(dirImg.getWidth() * sc));
                    int ih = Math.max(1, Math.round(dirImg.getHeight() * sc));
                    int ix = dx + (dw - iw) / 2;
                    int iy = H - ih - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
                    g.drawImage(dirImg, ix, iy, iw, ih, null);
                    dx0 = dx;
                    // 下面的通用 drawImage 不要再画一遍
                    dirImg = null;
                }
            } else {'''

if old not in s:
    print('锚点未找到')
    sys.exit(1)
s = s.replace(old, new, 1)

if 'EGG_MAX_W_RATIO' not in s.split('EGG_MAX_W_RATIO')[0] + 'x':
    pass
anchor = 'private static final float EGG_MARGIN_RATIO'
i = s.find(anchor)
j = s.find('\n', i) + 1
s = s[:j] + '''    /** 角色区宽度上限（占牌高的比例）。只对比例过宽的图生效，别把路名挤掉 */
    private static final float EGG_MAX_W_RATIO = 0.85f;
''' + s[j:]

io.open(P, 'w', encoding='utf-8').write(s)
print('已加宽度上限 0.85H')
