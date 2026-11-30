# -*- coding: utf-8 -*-
"""MC 1.20.1 的 EditBox 在 Windows 下拿不到中文输入法的字符（IME 走 GLFW charTyped 时逐字变成 '?'），
   所以界面里手打的中文进不了 BE。补救：加一个「粘贴」按钮，直接从系统剪贴板读字符串塞进输入框
   —— 粘贴不走 charTyped，中文原样保留。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

if '从剪贴板粘贴' not in s:
    anchor = '''        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())'''
    add = '''        // 中文输入法在 MC 的 EditBox 里打不出字（IME 逐字变 '?'），但粘贴不受影响。
        addRenderableWidget(Button.builder(Component.literal("粘贴"), b -> {
            try {
                Object o = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                        .getData(java.awt.datatransfer.DataFlavor.stringFlavor);
                if (o != null) input.setValue(String.valueOf(o));
            } catch (Throwable ignored) {
            }
        }).bounds(pvX() + 226, barY, 72, 18).build());

''' + anchor
    assert anchor in s, 'apply button anchor'
    s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('粘贴按钮 ok:', '从剪贴板粘贴' in s)
