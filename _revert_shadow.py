# -*- coding: utf-8 -*-
"""撤销所有 shadow-pass 特殊处理，回到「有奇怪阴影」但渲染正常的版本。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()

# 1) 渲染调用恢复三参数
start = s.index('        // 光影的阴影阶段：牌面改成单面渲染')
end = s.index('        model.render(pose, buf, 1.0f, light,')
middle = s[start:end]
assert 'shadowPass' in middle, middle[:200]

new_block = ('        // m_metal 用金属灰贴图（大小牌都一样，小牌的柱/抱箍/底座已拆成 m_metal）；\n'
             '        // m_panel 用动态绘制的牌面。\n'
             '        // light 用真实世界光照（不要 FULL_BRIGHT，否则阴天/夜里也发亮）\n')
s = s[:start] + new_block + s[end:]

old_call = '''        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : panelLoc,
                shadowPass);'''
new_call = '''        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : panelLoc);'''
assert old_call in s
s = s.replace(old_call, new_call, 1)

# 2) 删掉 inShadowPass 方法 + 字段
i = s.find('    /**\n     * 当前是否在光影的阴影渲染阶段')
if i < 0:
    i = s.find('    private static Object IRIS_API;')
    if i > 0:
        i = s.rfind('    /**', 0, i)
assert i > 0
j = s.index('    @Override\n    public boolean shouldRenderOffScreen')
s = s[:i] + s[j:]

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SignRenderer: inShadowPass 残留 =', s.count('inShadowPass'), ', shadowPass 残留 =', s.count('shadowPass'))
