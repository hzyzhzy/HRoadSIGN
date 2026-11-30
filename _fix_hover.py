# -*- coding: utf-8 -*-
"""悬停提示原来画在框外正上方，放大后会压在牌面文字上 —— 改成框内左上角 + 半透明底条。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

old = '''            if (hover) {
                g.drawString(this.font, en.getValue(), r[0], Math.max(4, r[1] - 10), 0xFFFF80);
            }'''
new = '''            if (hover) {
                // 画在框内左上角（带底条），别压在牌面文字上
                String lb = en.getValue();
                int lw = this.font.width(lb) + 8;
                g.fill(sx, sy, sx + lw, sy + 13, 0xC0000000);
                g.fill(sx, sy + 12, sx + lw, sy + 13, 0xFFFFD24B);
                g.drawString(this.font, lb, sx + 4, sy + 3, 0xFFFFE08A);
            }'''
assert old in s
s = s.replace(old, new, 1)

# 标题栏右侧再显示一次当前悬停/选中的槽位，视线不用来回找
old2 = '''        g.drawString(this.font, "编辑路牌文字", x - 4, barTop + 7, 0xFFFFFF);'''
new2 = '''        g.drawString(this.font, "编辑路牌文字", x - 4, barTop + 7, 0xFFFFFF);
        String right = selected != null ? LABELS.get(selected) : "";
        if (right.isEmpty()) {
            double[] vp2 = viewport();
            for (Map.Entry<String, String> en2 : LABELS.entrySet()) {
                LargeSignPainter.Slot sl2 = slotOf(en2.getKey());
                if (sl2 == null) continue;
                int[] r2 = screenRect(sl2, vp2);
                if (mouseX >= r2[0] - 3 && mouseX < r2[0] + r2[2] + 3
                        && mouseY >= r2[1] - 3 && mouseY < r2[1] + r2[3] + 3) {
                    right = en2.getValue();
                    break;
                }
            }
        }
        if (!right.isEmpty()) {
            int rw = this.font.width(right);
            g.drawString(this.font, right, x + previewW - rw + 4, barTop + 7, 0xBFC8D8FF);
        }'''
assert old2 in s
s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('hover label fixed')
