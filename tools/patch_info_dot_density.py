# -*- coding: utf-8 -*-
"""缩小 LED 点阵间距（4 -> 3）并让灯珠更满，字看起来更亮。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

old = '    private static final int DOT = 4;'
new = '    private static final int DOT = 3;   // 点阵间距 4 -> 3（更密、更亮）'
assert old in s, 'DOT 锚点未匹配'
s = s.replace(old, new, 1)

old = '                g.fillOval(c * DOT + 1, r * DOT + 1, DOT - 2, DOT - 2);'
new = '                g.fillOval(c * DOT, r * DOT, DOT - 1, DOT - 1);   // 间隙只留 1px'
assert old in s, 'fillOval 锚点未匹配'
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('LED 点阵间距 4 -> 3')
