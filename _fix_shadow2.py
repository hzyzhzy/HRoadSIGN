# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()

start = s.index('        // m_metal 用金属灰贴图')
end = s.index('        model.render(pose, buf, 1.0f, light,')
middle = s[start:end]
assert 'inShadowPass' in middle, middle

replacement = ('        // m_metal 用金属灰贴图（大小牌都一样，小牌的柱/抱箍/底座已拆成 m_metal）；\n'
               '        // m_panel 用动态绘制的牌面。\n'
               '        // light 用真实世界光照（不要 FULL_BRIGHT，否则阴天/夜里也发亮）\n')
s = s[:start] + replacement + s[end:]
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('inShadowPass 出现次数:', s.count('if (inShadowPass()) return;'))
