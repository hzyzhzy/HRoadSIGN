# -*- coding: utf-8 -*-
"""sign.ttf 缺字时渲染成 ???? ���自定义文字（"测试大街"）画不出来，看起来就像"没保存"。
   两套 painter 都加缺字回退：缺字用逻辑字体 Dialog（会落到系统 CJK 字体）。"""
import io

# ---------------------------------------------------------------- LargeSignPainter
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\LargeSignPainter.java'
s = io.open(p, encoding='utf-8').read()

old = '''    private final Font font;'''
new = '''    private final Font font;
    /** sign.ttf 缺字时的回退字体（Dialog 是逻辑字体，缺字会落到系统 CJK 字体上） */
    private final Font fallbackFont;'''
assert old in s, 'font field'
s = s.replace(old, new, 1)

old2 = '''    public LargeSignPainter(Font font) {
        this.font = font;'''
new2 = '''    public LargeSignPainter(Font font) {
        this.font = font;
        this.fallbackFont = new Font("Dialog", Font.PLAIN, 64);'''
assert old2 in s, 'ctor'
s = s.replace(old2, new2, 1)

old3 = '''            GlyphVector one = f.createGlyphVector(frc, new char[]{text.charAt(i)});'''
new3 = '''            // sign.ttf 覆盖不全（自定义路名里出现生僻字/常用字都可能缺），
            // 缺字时改用系统逻辑字体，别让它画成 ???? 看起来像没保存
            char ch = text.charAt(i);
            Font uf = f.canDisplay(ch) ? f : fallbackFont.deriveFont((float) sizePx);
            GlyphVector one = uf.createGlyphVector(frc, new char[]{ch});'''
assert old3 in s, 'glyph loop'
s = s.replace(old3, new3, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('LargeSignPainter 缺字回退 ok')

# ---------------------------------------------------------------- SmallSignPainter
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\SmallSignPainter.java'
s = io.open(p, encoding='utf-8').read()

old4 = '''        this.cnFont = cnFont.deriveFont((float) CN_SIZE);
        this.enFont = enFont.deriveFont((float) EN_SIZE);'''
new4 = '''        this.cnFont = cnFont.deriveFont((float) CN_SIZE);
        this.enFont = enFont.deriveFont((float) EN_SIZE);
        this.fallbackFont = new java.awt.Font("Dialog", java.awt.Font.PLAIN, CN_SIZE);'''
assert old4 in s, 'small ctor'
s = s.replace(old4, new4, 1)

# 字段
i = s.index('    private final Font cnFont;')
s = s[:i] + '    /** 缺字回退（Dialog → 系统 CJK） */\n    private final Font fallbackFont;\n' + s[i:]

old5 = '''    private Shape glyphShape(char ch, double inkH) {
        GlyphVector gv = cnFont.createGlyphVector(frc, String.valueOf(ch));'''
new5 = '''    private Shape glyphShape(char ch, double inkH) {
        Font f = cnFont.canDisplay(ch) ? cnFont : fallbackFont;
        GlyphVector gv = f.createGlyphVector(frc, String.valueOf(ch));'''
assert old5 in s, 'small glyph'
s = s.replace(old5, new5, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SmallSignPainter 缺字回退 ok')
