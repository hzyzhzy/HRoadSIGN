# -*- coding: utf-8 -*-
"""真因（子代理用存档 NBT 实证）：MC 1.20.1 的 EditBox 拿不到中文输入法的字符，
   逐字变成 '?'，所以服务端存进去的就是 "????" —— 跟渲染/字体/缓存全都无关。
补救：
  1) 界面加「粘贴」按钮，走 Minecraft.keyboardHandler.getClipboard()（不经过 GLFW char 回调）
  2) 服务端收到「全是问号」的文本时给玩家一个提示，别再静默存进去
"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) 粘贴按钮
p = ROOT + r'\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

if 'getClipboard' not in s:
    anchor = '''        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())'''
    add = '''        // 中文输入法在 MC 的 EditBox 里打不出字（IME 逐字变 '?'，实测存进 NBT 就是 "????"）。
        // 粘贴走的是剪贴板字符串，不经过 GLFW 的 char 回调，中文原样保留。
        addRenderableWidget(Button.builder(Component.literal("粘贴"), b -> {
            try {
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
                if (clip != null && !clip.isEmpty()) {
                    input.setValue(clip);
                    input.setFocused(true);
                    setFocused(input);
                }
            } catch (Throwable ignored) {
            }
        }).bounds(pvX() + 226, barY, 72, 18).build());

''' + anchor
    assert anchor in s, 'apply anchor'
    s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('粘贴按钮:', 'getClipboard' in s)

# ---------------------------------------------------------------- 2) 服务端提示
p = ROOT + r'\net\PosterNet.java'
s = io.open(p, encoding='utf-8').read()

old = '''                if (m.slot.isEmpty()) {'''
new = '''                // 全是问号 = 中文输入法没把字送进游戏（MC 1.20.1 的 EditBox 老问题），给个提示
                if (!m.text.isEmpty() && m.text.matches("\\\\?+")) {
                    sp.displayClientMessage(net.minecraft.network.chat.Component.literal(
                            "§e中文没能输入进游戏（输入法问题）：请点界面上的「粘贴」按钮，"
                                    + "或用 /lupai sign text " + m.slot + " <文字>"), false);
                }
                if (m.slot.isEmpty()) {'''
assert old in s, 'handle anchor'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('服务端提示:', 'matches' in s)
