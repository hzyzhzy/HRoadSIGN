# -*- coding: utf-8 -*-
"""牌面上不再画任何文字标签（中文名会和中英路名重合）：名称统一显示到标题栏。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

old = '''            if (hover) {
                // 只画这一个标签：框内左上角 + 底条，不与牌面文字抢位置
                String lb = en.getValue();
                int lw = this.font.width(lb) + 8;
                g.fill(sx, sy, sx + lw, sy + 13, 0xC0000000);
                g.fill(sx, sy + 12, sx + lw, sy + 13, 0xFFFFD24B);
                g.drawString(this.font, lb, sx + 4, sy + 3, 0xFFFFE08A);
            }
'''
new = '''            // 牌面上一个字都不画：槽位名统一走标题栏右侧，避免和牌面里的中英文互相压
'''
assert old in s
s = s.replace(old, new, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('牌面标签已移除:', '第 lb = en.getValue()' not in s and 'int lw = this.font.width(lb)' not in s)
