# -*- coding: utf-8 -*-
"""界面现代化：高斯模糊背景 + 更大的倾斜 + 面板/按钮风格。"""
import io

# ---------------------------------------------------------------- 1) 倾斜加倍
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

s = s.replace('private static final float TILT_MAX = 5.0f;',
              'private static final float TILT_MAX = 10.0f;', 1)

# 2) 背景改模糊
old = '''    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);

        SignBlockEntity sbe = be();'''
new = '''    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // 毛玻璃背景：把游戏画面模糊掉当底，再压一层很淡的暗色
        GuiBlur.apply();
        g.fill(0, 0, this.width, this.height, 0x66000000);

        SignBlockEntity sbe = be();'''
assert old in s
s = s.replace(old, new, 1)

# 3) 面板：渐变 + 细边 + 标题条
old2 = '''        ps.pushPose();
        ps.translate(x + previewW / 2.0, y + previewH / 2.0, 0);
        ps.mulPoseMatrix(tilt);
        ps.translate(-previewW / 2.0, -previewH / 2.0, 0);

        // 牌面衬底（做出一点厚度感）
        g.fill(-5, -5, previewW + 5, previewH + 5, 0xFF141414);'''
new2 = '''        // 牌面外的一圈「卡座」：外发光 + 逐层加深，做出一点厚度/悬浮感
        g.fillGradient(x - 12, y - 12, x + previewW + 12, y + previewH + 12,
                0x33FFFFFF, 0x11FFFFFF);
        g.fill(x - 8, y - 8, x + previewW + 8, y + previewH + 8, 0xAA0A0A0A);

        ps.pushPose();
        ps.translate(x + previewW / 2.0, y + previewH / 2.0, 0);
        ps.mulPoseMatrix(tilt);
        ps.translate(-previewW / 2.0, -previewH / 2.0, 0);

        // 牌面衬底（做出一点厚度感）
        g.fill(-5, -5, previewW + 5, previewH + 5, 0xFF1A1D22);'''
assert old2 in s
s = s.replace(old2, new2, 1)

# 4) 顶部标题条 + 底部操作条的观感
old3 = '''        String tip = selected == null ? "点牌面上的文字框选中槽位"
                : "已选中：" + LABELS.get(selected) + "   （点空白处取消）";
        g.drawString(this.font, tip, x, y - 14, 0xFFFFFF);
        if (sbe != null && sbe.isManualEdit()) {
            g.drawString(this.font, "手动编辑中 —— 牌面不再随路网更新", x + 210, y - 14, 0xFFAA00);
        }'''
new3 = '''        // 标题栏
        int barTop = y - 34;
        g.fillGradient(x - 12, barTop, x + previewW + 12, barTop + 22, 0xCC000000, 0x33000000);
        g.fill(x - 12, barTop + 22, x + previewW + 12, barTop + 23, 0x66FFFFFF);
        g.drawString(this.font, "编辑路牌文字", x - 4, barTop + 7, 0xFFFFFF);

        String tip = selected == null ? "点牌面上的文字框选中槽位"
                : "已选中：" + LABELS.get(selected) + "   （点空白处取消）";
        g.drawString(this.font, tip, x - 4, y - 10, 0xBFD7FF);
        if (sbe != null && sbe.isManualEdit()) {
            g.drawString(this.font, "· 手动编辑中，牌面不再随路网更新",
                    x + 200, y - 10, 0xFFC24B);
        }'''
assert old3 in s
s = s.replace(old3, new3, 1)

# 5) 底部操作条衬底
old4 = '''        super.render(g, mouseX, mouseY, partial);
    }

    /**
     * 把屏幕点按当前的倾斜矩阵逆变换回「未倾斜的 2D 坐标」。'''
new4 = '''        // 底部操作条衬底
        int barY = y + previewH + 8;
        g.fillGradient(x - 12, barY - 6, x + previewW + 12, barY + 52, 0x22000000, 0xAA000000);

        super.render(g, mouseX, mouseY, partial);
    }

    /**
     * 把屏幕点按当前的倾斜矩阵逆变换回「未倾斜的 2D 坐标」。'''
assert old4 in s
s = s.replace(old4, new4, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SignEditScreen modernised')

# ---------------------------------------------------------------- 6) 海报界面也加模糊
p2 = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\PosterSelectScreen.java'
t = io.open(p2, encoding='utf-8').read()

old5 = '''    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partial);'''
new5 = '''    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        GuiBlur.apply();
        g.fill(0, 0, this.width, this.height, 0x66000000);
        super.render(g, mouseX, mouseY, partial);'''
assert old5 in t
t = t.replace(old5, new5, 1)

old6 = '''        g.fill(l - 4, t - 22, l + gridW() + 4, t + gridH() + 34, 0xC0101010);'''
new6 = '''        // 面板：外发光 + 渐变底 + 细边
        g.fillGradient(l - 10, t - 28, l + gridW() + 10, t + gridH() + 42, 0x33FFFFFF, 0x0AFFFFFF);
        g.fillGradient(l - 6, t - 24, l + gridW() + 6, t + gridH() + 38, 0xE0101014, 0xE01A1D22);
        g.fill(l - 6, t - 24, l + gridW() + 6, t - 23, 0x66FFFFFF);
        g.fill(l - 6, t + gridH() + 37, l + gridW() + 6, t + gridH() + 38, 0x33FFFFFF);'''
assert old6 in t
t = t.replace(old6, new6, 1)

io.open(p2, 'w', encoding='utf-8', newline='\n').write(t)
print('PosterSelectScreen modernised')
