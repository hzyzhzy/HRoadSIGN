# -*- coding: utf-8 -*-
"""PosterSelectScreen：加「左/右牌面」切换按钮；pick 发送 SetPoster 时带上 side。"""
import io, sys

P = r'src\main\java\com\hzy\lupai\client\PosterSelectScreen.java'
s = io.open(P, encoding='utf-8').read()
if 'sideButton' in s:
    print('已改过'); sys.exit(0)

# 1) 字段
old = '''    private EditBox pathBox;
    private String status = "";'''
new = '''    private EditBox pathBox;
    private String status = "";

    /** 选的是哪一块牌面：0=左侧，1=右侧（海报牌双面） */
    private int side = 0;
    private Button sideButton;'''
assert old in s, '字段锚点未匹配'
s = s.replace(old, new, 1)

# 2) init 里加切换按钮（放在「取消」右边）
old = '''        this.addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(l + panelW() / 2 - 40, t + panelH() - 26, 80, 20).build());'''
new = '''        this.addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(l + panelW() / 2 - 100, t + panelH() - 26, 80, 20).build());

        // 海报牌双面：两张图分别选。点这个按钮在「左牌面 / 右牌面」之间切换
        this.sideButton = Button.builder(sideLabel(), b -> {
            this.side = this.side == 0 ? 1 : 0;
            this.sideButton.setMessage(sideLabel());
        }).bounds(l + panelW() / 2 - 10, t + panelH() - 26, 110, 20).build();
        this.addRenderableWidget(this.sideButton);'''
assert old in s, 'init 锚点未匹配'
s = s.replace(old, new, 1)

# 3) sideLabel 方法（插在 init 后）
old = '''    // ------------------------------------------------------------------ 目录

    private void goParent() {'''
new = '''    private Component sideLabel() {
        return Component.literal(side == 0 ? "牌面：左侧" : "牌面：右侧");
    }

    // ------------------------------------------------------------------ 目录

    private void goParent() {'''
assert old in s, 'sideLabel 锚点未匹配'
s = s.replace(old, new, 1)

# 4) pick 发送时带 side
old = '''            com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                    new com.hzy.lupai.net.PosterNet.SetPoster(pos, name));'''
new = '''            com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                    new com.hzy.lupai.net.PosterNet.SetPoster(pos, name, side));'''
assert old in s, 'pick 锚点未匹配'
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('PosterSelectScreen 已改：左右切换 + side 发送')
