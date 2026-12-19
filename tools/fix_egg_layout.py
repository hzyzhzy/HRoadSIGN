# -*- coding: utf-8 -*-
"""把彩蛋角色图的绘制方式改成「不顶边 + 缩小」。
原来的实现是 dh=95% 牌高、dx=0、dy=H-dh —— 左下角直接贴死牌边，
角色顶到边框、看着糊。用户要求：留边、别贴边。
"""
import io
import sys

P = r'src\main\java\com\hzy\lupai\render\RoadNamePainter.java'
s = io.open(P, encoding='utf-8').read()

old = '''            if (egg) {
                // 彩蛋角色图：比方向图大得多，<b>左下角直接贴牌边</b>（不守方向图那套留白）。
                // 高度占 95% 牌高，宽度按原图比例推，不拉伸。
                dh = Math.round(H * 0.95f);
                dw = Math.max(1, Math.round(dh * dirImg.getWidth() / (float) dirImg.getHeight()));
                dx = 0;
                dy = H - dh;
            } else {'''

new = '''            if (egg) {
                // 彩蛋角色图。
                // ⚠ 以前是 dh=95% 牌高、dx=0、dy=H-dh —— 左下角直接<b>贴死牌边</b>，
                //   角色顶到边框、细节也糊。用户要求「不顶边、只看得清上半身」。
                //   现在：高度收到 78%，四周各留 6% 牌高/牌宽 的边；宽度仍按原图比例推，不拉伸。
                dh = Math.round(H * EGG_H_RATIO);
                dw = Math.max(1, Math.round(dh * dirImg.getWidth() / (float) dirImg.getHeight()));
                dx = Math.round(H * EGG_MARGIN_RATIO);
                dy = H - dh - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
            } else {'''

if old not in s:
    print('锚点未找到，当前 egg 分支：')
    i = s.find('if (egg) {')
    print(s[i:i + 520])
    sys.exit(1)

s = s.replace(old, new, 1)

# 常量：放在 BORDER_RATIO 附近
anchor = 'private static final float BORDER_RATIO'
if anchor not in s:
    print('BORDER_RATIO 未找到')
    sys.exit(1)
i = s.find(anchor)
j = s.find('\n', i) + 1
consts = '''
    /** 彩蛋角色图占牌高的比例（留出上下边距，别顶到边框） */
    private static final float EGG_H_RATIO = 0.78f;
    /** 彩蛋角色图离牌边的边距（占牌高的比例） */
    private static final float EGG_MARGIN_RATIO = 0.06f;
'''
s = s[:j] + consts + s[j:]

io.open(P, 'w', encoding='utf-8').write(s)
print('已改：彩蛋图 78% 牌高 + 四周留边')
