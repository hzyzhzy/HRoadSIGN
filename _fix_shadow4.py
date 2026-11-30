# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()

old = '''                shadowPass,
                shadowPass ? (mat -> (mat != null && mat.contains("metal")) ? -0.5 : 0.0) : null);'''
new = '''                shadowPass);'''
assert old in s, 'pattern missing'
s = s.replace(old, new, 1)

# 注释同步改一下
oldc = '''        // 光影的阴影阶段：牌面改成单面渲染（双面片在 shadow map 里两面深度几乎一样，
        // 会自己遮自己，表现为牌面上一层怪影子）；骨架往后推 0.5 格，
        // 免得它的深度和牌面打架、把影子打到牌面正面。地面上的牌子影子照旧有。'''
newc = '''        // 光影的阴影阶段：牌面改成单面渲染。牌面是双面片，两面在 shadow map 里深度几乎一样，
        // 就会自己遮自己（牌面上一层怪影子）。只剔除背面即可，骨架不要动 ——
        // 动骨架会让牌面和骨架的影子错开，地上出现两个影子，更怪。'''
if oldc in s:
    s = s.replace(oldc, newc, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ok:', 'shadowPass);' in s)
