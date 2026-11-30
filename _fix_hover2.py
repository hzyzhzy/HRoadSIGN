# -*- coding: utf-8 -*-
"""悬停提示重合：重叠的槽位（top_name / top_dist）会同时命中，各画一个标签叠在一起。
改成先选唯一一个悬停槽位，再统一绘制；hover 判定也走倾斜逆变换，和点击保持一致。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

start = s.index('        for (Map.Entry<String, String> en : LABELS.entrySet()) {\n            LargeSignPainter.Slot sl = slotOf(en.getKey());')
end = s.index('        ps.popPose();')
old = s[start:end]
assert 'hover' in old, old[:200]

new = '''        // 先选出「唯一一个」悬停槽位：重叠的矩形（top_name 盖住 top_dist）原来会
        // 同时命中、各画一个标签，两条提示就叠在一起了。这里取面积最小的那个（最精确）。
        double[] mapped = untransform(mouseX, mouseY);
        double ux = mapped[0], uy = mapped[1];
        boolean inPv = ux >= pvX() && ux < pvX() + previewW
                && uy >= pvY() && uy < pvY() + previewH;
        String hoverKey = null;
        long hoverArea = Long.MAX_VALUE;
        if (inPv) {
            for (Map.Entry<String, String> en : LABELS.entrySet()) {
                LargeSignPainter.Slot sl = slotOf(en.getKey());
                if (sl == null) continue;
                int[] r = screenRect(sl, vp);
                if (ux >= r[0] - 3 && ux < r[0] + r[2] + 3
                        && uy >= r[1] - 3 && uy < r[1] + r[3] + 3) {
                    long area = (long) r[2] * r[3];
                    if (area < hoverArea) {
                        hoverArea = area;
                        hoverKey = en.getKey();
                    }
                }
            }
        }

        for (Map.Entry<String, String> en : LABELS.entrySet()) {
            LargeSignPainter.Slot sl = slotOf(en.getKey());
            if (sl == null) continue;
            int[] r = screenRect(sl, vp);
            int sx = r[0] - x, sy = r[1] - y, sw = r[2], sh = r[3];
            if (sx + sw < 0 || sx > previewW || sy + sh < 0 || sy > previewH) continue;

            boolean hover = en.getKey().equals(hoverKey);
            boolean sel = en.getKey().equals(selected);
            int color = sel ? 0xFFFF8000 : (hover ? 0xFFFFFF00 : 0x40FFFFFF);
            if (sel || hover) g.fill(sx, sy, sx + sw, sy + sh, 0x30FFFFFF);
            g.fill(sx, sy, sx + sw, sy + 1, color);
            g.fill(sx, sy + sh - 1, sx + sw, sy + sh, color);
            g.fill(sx, sy, sx + 1, sy + sh, color);
            g.fill(sx + sw - 1, sy, sx + sw, sy + sh, color);

            if (hover) {
                // 只画这一个标签：框内左上角 + 底条，不与牌面文字抢位置
                String lb = en.getValue();
                int lw = this.font.width(lb) + 8;
                g.fill(sx, sy, sx + lw, sy + 13, 0xC0000000);
                g.fill(sx, sy + 12, sx + lw, sy + 13, 0xFFFFD24B);
                g.drawString(this.font, lb, sx + 4, sy + 3, 0xFFFFE08A);
            }
        }
'''
s = s[:start] + new + s[end:]

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('hover unique ok:', 'hoverKey' in s)
