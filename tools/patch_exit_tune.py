# -*- coding: utf-8 -*-
"""出口小牌修正：金属材质区分 + 描边变细 + 小牌缩到 0.9 倍。"""
import io

# ---------- SignRenderer ----------
P = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(P, encoding='utf-8').read()

# 1) 小牌渲染的材质映射：metal 面用金属贴图，其余（m_exit）用编号贴图
old = '''        exitBadgeModel.render(pose, buf, 1.0f, light, mat -> tex);'''
new = '''        // 正面 m_exit 用编号贴图；背面/四周 m_metal 用金属贴图
        exitBadgeModel.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : tex);'''
assert old in s, 'exitBadgeModel.render 锚点未匹配'
s = s.replace(old, new, 1)

# 2) 小牌宽占牌面宽 0.42 -> 0.378（整体 0.9 倍）
old = '    private static final float EXIT_BADGE_W_RATIO = 0.42f;'
new = '    private static final float EXIT_BADGE_W_RATIO = 0.378f;   // 0.42 × 0.9（用户要求缩到 0.9 倍）'
assert old in s, 'EXIT_BADGE_W_RATIO 锚点未匹配'
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('SignRenderer: 材质区分 + 小牌 0.9 倍')

# ---------- SignDataProvider ----------
P2 = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s2 = io.open(P2, encoding='utf-8').read()
old = '        float strokeW = Math.max(1f, sh * 0.055f);'
new = '        float strokeW = Math.max(1f, sh * 0.028f);   // 用户嫌太粗，0.055 → 0.028'
assert old in s2, 'strokeW 锚点未匹配'
s2 = s2.replace(old, new, 1)
io.open(P2, 'w', encoding='utf-8').write(s2)
print('SignDataProvider: 描边变细 0.055 -> 0.028')
