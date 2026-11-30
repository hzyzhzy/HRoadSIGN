# -*- coding: utf-8 -*-
"""底部按钮条布局重排：输入框原来太宽，直接盖住了「编辑：正面」按钮（点了等于点输入框）。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 1) 预览区高度收一点，给底部按钮条留位置
old = '''        if (pvY() + previewH > this.height - 60) {
            previewH = this.height - 60 - pvY();'''
new = '''        // 底部要放 [自动获取][输入框][切面][应用][关闭]，留 64px
        if (pvY() + previewH > this.height - 64) {
            previewH = this.height - 64 - pvY();'''
assert old in s
s = s.replace(old, new, 1)

# 2) 输入框：让出右边两个按钮的位置（原来是 previewW-128-84，会盖住切面按钮）
old2 = '''        input = new EditBox(this.font, pvX() + 128, barY, Math.max(80, previewW - 128 - 84), 20,
                Component.literal("文字"));'''
new2 = '''        // 右侧要放「切面 86」+「应用 90」两个按钮，输入框必须让开，否则会盖住它们
        int rightReserve = 190;
        input = new EditBox(this.font, pvX() + 128, barY,
                Math.max(60, previewW - 128 - rightReserve), 20, Component.literal("文字"));'''
assert old2 in s
s = s.replace(old2, new2, 1)

# 3) 切面按钮位置：贴到「应用」左边
old3 = '''                    .bounds(pvX() + previewW - 170, barY, 86, 20).build();
            addRenderableWidget(sideButton);'''
new3 = '''                    .bounds(pvX() + previewW - 184, barY, 86, 20).build();
            addRenderableWidget(sideButton);'''
assert old3 in s
s = s.replace(old3, new3, 1)

# 4) 应用/关闭
old4 = '''        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())
                .bounds(pvX() + previewW - 80, barY, 80, 20).build());
        addRenderableWidget(Button.builder(Component.literal("关闭"), b -> onClose())
                .bounds(pvX() + previewW - 80, barY + 24, 80, 20).build());'''
new4 = '''        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())
                .bounds(pvX() + previewW - 92, barY, 90, 20).build());
        addRenderableWidget(Button.builder(Component.literal("关闭"), b -> onClose())
                .bounds(pvX() + previewW - 92, barY + 22, 90, 20).build());'''
assert old4 in s
s = s.replace(old4, new4, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('底部布局重排 ok: rightReserve', 'rightReserve' in s)
