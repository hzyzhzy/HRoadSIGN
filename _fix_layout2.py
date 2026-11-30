# -*- coding: utf-8 -*-
"""底部操作条改成两行，彻底解决「按钮互相盖住、点了等于点输入框」的问题。
   原来一行塞 [自动获取 120][输入框][切面 86][应用 90]，previewW 只有 330，必然重叠。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

start = s.index('        int barY = pvY() + previewH + 8;')
end = s.index('        uploadPreview(sbe);')
old = s[start:end]
assert 'modeButton' in old and 'onClose' in old, old[:300]

new = '''        // 操作区两行：
        //   第一行 [自动获取] [编辑：正面/背面]
        //   第二行 [输入框 ............] [应用]
        // 关闭挪到标题栏右侧。一行塞四个一定挤爆（previewW 只有 330 左右）。
        int barY = pvY() + previewH + 6;

        modeButton = Button.builder(modeText(sbe), b -> {
            SignBlockEntity s0 = be();
            if (s0 == null) return;
            send("", "", !s0.isManualEdit());
            uploadedFor = Integer.MIN_VALUE;
            modeButton.setMessage(modeText(be()));
        }).bounds(pvX(), barY, 112, 18).build();
        addRenderableWidget(modeButton);

        if (isSmall()) {
            sideButton = Button.builder(
                            Component.literal(smallSide == 0 ? "编辑：正面" : "编辑：背面"),
                            b -> {
                                smallSide = 1 - smallSide;
                                smallZoomTo = 1.25f;
                                smallYawTo = smallSide == 0 ? 0f : 180f;
                                if (sideButton != null) {
                                    sideButton.setMessage(Component.literal(
                                            smallSide == 0 ? "编辑：正面" : "编辑：背面"));
                                }
                                SignBlockEntity s2 = be();
                                String cur = s2 == null ? null : s2.getCustomText()
                                        .get(smallSide == 0 ? "small_front" : "small_back");
                                if (input != null) input.setValue(cur == null ? "" : cur);
                            })
                    .bounds(pvX() + 118, barY, 104, 18).build();
            addRenderableWidget(sideButton);
        }

        input = new EditBox(this.font, pvX(), barY + 22,
                Math.max(80, previewW - 78), 18, Component.literal("文字"));
        input.setMaxLength(120);
        input.setHint(Component.literal("点牌面文字框 → 随便输（中英都行）→ 回车"));
        addRenderableWidget(input);

        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())
                .bounds(pvX() + previewW - 74, barY + 22, 74, 18).build());

        // 关闭放标题栏右边，不再跟操作区抢位置
        addRenderableWidget(Button.builder(Component.literal("关闭"), b -> onClose())
                .bounds(pvX() + previewW - 52, pvY() - 30, 52, 16).build());

'''
s = s[:start] + new + s[end:]

# 预览区高度：两行按钮要占 100px
s = s.replace('if (pvY() + previewH > this.height - 64) {\n            previewH = this.height - 64 - pvY();',
              'if (pvY() + previewH > this.height - 104) {\n            previewH = this.height - 104 - pvY();', 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('两行操作区 ok:', 'barY + 22' in s)
