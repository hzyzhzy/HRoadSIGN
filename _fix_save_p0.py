# -*- coding: utf-8 -*-
"""按子代理的诊断修 P0/P0/P1：
1) SignRenderer.upload 的 texKey 不含文字内容 -> 编辑后新图被丢弃、永远复用旧纹理（重启才变）
2) 小牌 3D 预览用常量 key -> 永远第一张图
3) 「手动编辑」按钮切换会把已保存文字清空（slot 为空就 clearCustomText）
4) fillContent 无条件重置手动编辑 -> 收紧成「只有方块类型变了才重置」
"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) texKey 带内容 + TEX 上限
p = ROOT + r'\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()

old = '''            String texKey = (big ? "big" : "small") + "|" + theme + "|" + wx + "|" + wz + "|" + facing
                    + "|p" + be.getPosterIndex() + "|" + be.getPosterName();'''
new = '''            // ⚠ texKey 必须把「内容」也带上，否则编辑文字之后新画好的图会被 upload() 的
            // TEX 缓存直接丢掉、继续复用第一次上传的旧纹理 —— 表现就是"改了不生效，
            // 重启游戏又生效了"（TEX 是静态 Map，只有重启才清空）。
            String texKey = sig;'''
assert old in s, 'texKey'
s = s.replace(old, new, 1)

# TEX 容量上限，避免每编辑一次泄漏一张大纹理
old2 = '''    private static final Map<String, ResourceLocation> TEX = new HashMap<>();'''
new2 = '''    private static final Map<String, ResourceLocation> TEX = new HashMap<>();
    /** 动态纹理上限：超了就整体清空（旧图重画一次，好过无上限泄漏显存） */
    private static final int TEX_CAP = 512;'''
assert old2 in s
s = s.replace(old2, new2, 1)

old3 = '''        ResourceLocation cached = TEX.get(key);
        if (cached != null) return cached;'''
new3 = '''        ResourceLocation cached = TEX.get(key);
        if (cached != null) return cached;
        if (TEX.size() > TEX_CAP) TEX.clear();'''
assert old3 in s
s = s.replace(old3, new3, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('texKey 带内容 ok')

# ---------------------------------------------------------------- 2) 小牌预览 key
p = ROOT + r'\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()
old4 = '''        net.minecraft.resources.ResourceLocation panel =
                SignRenderer.uploadPublic("gui_panel_" + pos.asLong(), tex);'''
new4 = '''        // key 必须含内容快照，否则永远是第一次那张图
        net.minecraft.resources.ResourceLocation panel = SignRenderer.uploadPublic(
                "gui_panel_" + pos.asLong() + "_" + uploadedFor, tex);'''
assert old4 in s
s = s.replace(old4, new4, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('小牌预览 key ok')

# ---------------------------------------------------------------- 3) 切手动编辑不再清空文字
p = ROOT + r'\net\PosterNet.java'
s = io.open(p, encoding='utf-8').read()
old5 = '''                sbe.setManualEdit(m.manual);
                if (m.slot.isEmpty()) {
                    sbe.clearCustomText();
                } else {
                    sbe.setCustomText(m.slot, m.text);
                }'''
new5 = '''                sbe.setManualEdit(m.manual);
                if (m.slot.isEmpty()) {
                    // 只有在「关掉手动编辑」时才清空 —— 打开手动编辑这个动作本身
                    // 不能把已经保存的文字擦掉（之前就是这么丢的）
                    if (!m.manual) sbe.clearCustomText();
                } else {
                    sbe.setCustomText(m.slot, m.text);
                }'''
assert old5 in s, 'SetSignText clear'
s = s.replace(old5, new5, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('手动编辑按钮不清空 ok')

# ---------------------------------------------------------------- 4) fillContent 收紧
p = ROOT + r'\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()
old6 = '''    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {
        // 刚放下的牌子一律回到自动内容：清掉手动编辑和自定义文字，
        // 否则在同一个位置重放会继承上一块牌改过的内容。
        sbe.setManualEdit(false);
        sbe.clearCustomText();
'''
new6 = '''    public static void fillContent(Level level, BlockPos pos, SignBlockEntity sbe, BlockState state) {
'''
assert old6 in s
s = s.replace(old6, new6, 1)

old7 = '''        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof SignBlockEntity sbe) {
            fillContent(level, pos, sbe, state);
        }'''
new7 = '''        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof SignBlockEntity sbe) {
            // 只有「换成另一类方块」才算新牌子，清掉手动编辑回到自动内容；
            // 同类型方块的状态变化（改朝向、活塞推动、隔壁更新）不能擦掉用户编辑。
            if (oldState.getBlock() != state.getBlock()) {
                sbe.setManualEdit(false);
                sbe.clearCustomText();
            }
            fillContent(level, pos, sbe, state);
        }'''
assert old7 in s, 'onPlace'
s = s.replace(old7, new7, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('fillContent 收紧 ok')
