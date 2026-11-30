# -*- coding: utf-8 -*-
"""两个真 bug：
1) 小牌每字按自身 ink 高度缩放 -> 「一」这种扁字被放大成粗横条（"有个字很大"）
2) 切正反面调了 rebuildWidgets() -> 输入框被重建，用户打的字直接没了（看起来像"不能保存"）
"""
import io

# ---------------------------------------------------------------- 1) 统一字号缩放
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\SmallSignPainter.java'
s = io.open(p, encoding='utf-8').read()

old = '''    private Shape glyphShape(char ch, double inkH) {
        GlyphVector gv = cnFont.createGlyphVector(frc, String.valueOf(ch));
        Shape outline = gv.getOutline();
        Rectangle2D b = outline.getBounds2D();
        if (b.getHeight() <= 0) return null;
        double sc = inkH / b.getHeight();'''
new = '''    private Shape glyphShape(char ch, double inkH) {
        GlyphVector gv = cnFont.createGlyphVector(frc, String.valueOf(ch));
        Shape outline = gv.getOutline();
        Rectangle2D b = outline.getBounds2D();
        if (b.getHeight() <= 0) return null;
        // ⚠ 不能按每个字自己的 ink 高度缩放：那样「一」「二」这类扁字会被放大成
        // 一条粗横杠，同一行里字就不一样大了。统一按字体的 em 尺寸算缩放，
        // 0.94 是「路」这种满格的字形相对 em 的 ink 比例（和原来的观感一致）。
        double sc = inkH / (cnFont.getSize2D() * 0.94);'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('glyphShape 统一缩放 ok')

# ---------------------------------------------------------------- 2) 切面不重建控件
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

old2 = '''        if (isSmall()) {
            addRenderableWidget(Button.builder(
                            Component.literal(smallSide == 0 ? "编辑：正面" : "编辑：背面"),
                            b -> {
                                smallSide = 1 - smallSide;
                                // 真正把模型转过去：正面 0°、背面 180°
                                smallZoomTo = 1.25f;
                                smallYawTo = smallSide == 0 ? 0f : 180f;
                                SignBlockEntity s2 = be();
                                String cur = s2 == null ? null
                                        : s2.getCustomText().get(smallSide == 0 ? "small_front" : "small_back");
                                if (input != null) input.setValue(cur == null ? "" : cur);
                                rebuildWidgets();
                            })
                    .bounds(pvX() + previewW - 170, barY, 86, 20).build());
        }'''
new2 = '''        if (isSmall()) {
            sideButton = Button.builder(
                            Component.literal(smallSide == 0 ? "编辑：正面" : "编辑：背面"),
                            b -> {
                                smallSide = 1 - smallSide;
                                // 真正把模型转过去：正面 0°、背面 180°
                                smallZoomTo = 1.25f;
                                smallYawTo = smallSide == 0 ? 0f : 180f;
                                // ⚠ 这里绝不能 rebuildWidgets()：那会把输入框整个重建，
                                //    用户刚打的字立刻消失（之前"不能保存"就是这么来的）。
                                if (sideButton != null) {
                                    sideButton.setMessage(Component.literal(
                                            smallSide == 0 ? "编辑：正面" : "编辑：背面"));
                                }
                                SignBlockEntity s2 = be();
                                String cur = s2 == null ? null : s2.getCustomText()
                                        .get(smallSide == 0 ? "small_front" : "small_back");
                                if (input != null) input.setValue(cur == null ? "" : cur);
                            })
                    .bounds(pvX() + previewW - 170, barY, 86, 20).build();
            addRenderableWidget(sideButton);
        }'''
assert old2 in s, 'side button'
s = s.replace(old2, new2, 1)

s = s.replace('''    /** 小牌 3D 预览：推近程度、模型绕 Y 轴的角度（切面时转 180°） */''',
              '''    /** 小牌的「编辑：正面 / 背面」切换按钮（要改文字，所以留个引用） */
    private Button sideButton;

    /** 小牌 3D 预览：推近程度、模型绕 Y 轴的角度（切面时转 180°） */''', 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('切面不重建控件 ok:', 'sideButton' in s)
