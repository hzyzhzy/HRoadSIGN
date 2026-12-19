# -*- coding: utf-8 -*-
"""三种隔离栏倍率微调（对齐 miku 的竖杆重合效果）+ 碰撞盒 DIMS 同步。"""
import io

P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
old = '''            "divider_barrier_1", 1.208f,      // langan2：半长 1.25 → 1.51
            "divider_barrier_2", 1.0486f,     // langan5：半长 1.44 → 1.51
            "divider_barrier_3", 1.1353f,     // langan6：半长 1.33 → 1.51'''
new = '''            "divider_barrier_1", 1.143f,      // langan2：端杆中心 1.366 → 1.561（与 miku 同位置）
            "divider_barrier_2", 1.1353f,     // langan5：端杆中心 1.375 → 1.561
            "divider_barrier_3", 1.1353f,     // langan6：与 miku 相同'''
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('DecorRenderer SCALE updated')

P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
for o, n in [
    ('java.util.Map.entry("divider_barrier_1", new float[]{0.193f, 1.812f, 1.909f})',
     'java.util.Map.entry("divider_barrier_1", new float[]{0.183f, 1.715f, 1.806f})'),
    ('java.util.Map.entry("divider_barrier_2", new float[]{0.126f, 1.573f, 1.342f})',
     'java.util.Map.entry("divider_barrier_2", new float[]{0.136f, 1.703f, 1.453f})'),
]:
    assert o in s, o
    s = s.replace(o, n, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('DecorBlock DIMS updated')
