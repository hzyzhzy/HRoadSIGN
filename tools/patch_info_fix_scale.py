# -*- coding: utf-8 -*-
"""修屏幕缩放（随长度）与扶手错位。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

old = '''                if (nm.startsWith("screen_")) {                 // 屏幕组合：保持大小，居中随长度移动
                    drawElem(p, buf, e, -dx * 0.5f, 1f, light);
                    continue;
                }'''
new = '''                if (nm.startsWith("screen_")) {                 // 屏幕组合：随长度缩放宽度（居中）
                    drawElem(p, buf, e, 0f, f, light);
                    continue;
                }'''
if old in s:
    s = s.replace(old, new, 1)
    print('screen: 改为按 f 缩放')
else:
    print('screen 锚点未匹配（可能已改）')

i = s.find('                if (nm.startsWith("railing_")) {')
j = s.find('                // 其余（近侧主杆 / 近侧抱箍）：不动', i)
if i > 0 and j > i:
    s = s[:i] + s[j:]
    print('railing: 去掉复制分支（默认按 f 缩放）')
else:
    print('railing 锚点未匹配（可能已改）')

io.open(P, 'w', encoding='utf-8').write(s)
