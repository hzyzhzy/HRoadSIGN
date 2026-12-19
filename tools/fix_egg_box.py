# -*- coding: utf-8 -*-
"""彩蛋角色区改成「固定宽度框 + 图片等比缩放」。

问题：之前 dw 是按图片比例算的（dw = dh * 图宽 / 图高），于是
  - 裁图让图片变宽扁 -> dw 变大 -> 路名起点 tx 右移 -> **字区被压缩**（用户报的现象）
  - 换一张不同比例的图，字区大小也会跟着变

修法：角色区宽度固定为 W * EGG_BOX_W_RATIO，图片在框内等比缩放并水平居中。
      这样无论换什么图，路名区域都不动。
"""
import io
import sys

P = r'src\main\java\com\hzy\lupai\render\RoadNamePainter.java'
s = io.open(P, encoding='utf-8').read()

old = '''            if (egg) {
                // 彩蛋角色图。
                // ⚠ 以前是 dh=95% 牌高、dx=0、dy=H-dh —— 左下角直接<b>贴死牌边</b>，
                //   角色顶到边框、细节也糊。用户要求「不顶边、只看得清上半身」。
                //   现在：高度收到 78%，四周各留 6% 牌高/牌宽 的边；宽度仍按原图比例推，不拉伸。
                dh = Math.round(H * EGG_H_RATIO);
                dw = Math.max(1, Math.round(dh * dirImg.getWidth() / (float) dirImg.getHeight()));
                dx = Math.round(H * EGG_MARGIN_RATIO);
                dy = H - dh - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
            } else {'''

new = '''            if (egg) {
                // 彩蛋角色图。
                // ⚠⚠ 角色区宽度<b>固定</b>成 W * EGG_BOX_W_RATIO，绝不能用图片比例反推。
                //   以前是 dw = dh * 图宽/图高 —— 换一张更宽扁的图（比如把立绘裁成半身）
                //   dw 就变大，路名起点 tx 被往右挤，<b>字区被压缩</b>（用户看到「字变小了」）。
                //   现在：框固定，图片在框内等比缩放 + 水平居中，dw 就是框宽，
                //   所以换任何图，右边路名的排版都不动。
                dh = Math.round(H * EGG_H_RATIO);
                dw = Math.round(W * EGG_BOX_W_RATIO);
                float sc = Math.min(dw / (float) dirImg.getWidth(), dh / (float) dirImg.getHeight());
                int iw = Math.max(1, Math.round(dirImg.getWidth() * sc));
                int ih = Math.max(1, Math.round(dirImg.getHeight() * sc));
                dx = Math.round(H * EGG_MARGIN_RATIO) + (dw - iw) / 2;
                dy = H - ih - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
                g.drawImage(dirImg, dx, dy, iw, ih, null);
                // 布局占位用框宽（不是实际绘制宽度），保证字区不受图片比例影响
                dx0 = Math.round(H * EGG_MARGIN_RATIO);
                int txEgg = dx0 + dw + gap;
                int tx1Egg = Math.round(W * SAFE_RIGHT);
                drawEggText(g, cn, en, txEgg, tx1Egg, pageColor, inkColor);
                return out;
            } else {'''

if old not in s:
    print('锚点未找到')
    sys.exit(1)

s = s.replace(old, new, 1)

# 常量
anchor = 'private static final float EGG_MARGIN_RATIO'
i = s.find(anchor)
j = s.find('\n', i) + 1
s = s[:j] + '''    /** 彩蛋角色区固定占牌宽的比例（决定了右侧路名从哪里开始，换图也不变） */
    private static final float EGG_BOX_W_RATIO = 0.30f;
''' + s[j:]

io.open(P, 'w', encoding='utf-8').write(s)
print('已改：角色区固定宽度 + 图片等比居中')
