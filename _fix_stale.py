# -*- coding: utf-8 -*-
"""打烂再放的牌子还显示上次改的文字：
   1) 渲染器按 BlockPos 缓存贴图，方块的 BE 换了、位置没变 -> 命中旧缓存
   2) fillContent 没清手动编辑，旧数据可能跟着重算流程留下来
"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# 1) 渲染签名带上 BE 身份：换了 BE 必然重画
p = ROOT + r'\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()
old = '''                + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode();'''
new = '''                + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode()
                // 打烂再放的牌子，BlockPos 没变但 BE 是新的；把 BE 身份也放进签名，
                // 否则会命中上一块牌留下的贴图缓存（表现为"还是上次改的内容"）
                + "|i" + System.identityHashCode(be);'''
assert old in s, 'sig'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SIG 加 BE 身份 ok')

# 2) 放置时清空手动编辑
p = ROOT + r'\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()
old2 = '''    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {'''
new2 = '''    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {
        // 刚放下的牌子一律回到自动内容：清掉手动编辑和自定义文字，
        // 否则在同一个位置重放会继承上一块牌改过的内容。
        sbe.setManualEdit(false);
        sbe.clearCustomText();
'''
assert old2 in s, 'fillContent'
s = s.replace(old2, new2, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('fillContent 清手动编辑 ok')
