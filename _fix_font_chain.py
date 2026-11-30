# -*- coding: utf-8 -*-
"""牌面上「空着」而不是「???」：fallback 用 Dialog 逻辑字体，如果这个 JVM 里 Dialog 也不含中文，
   getGlyphOutline(0) 会返回空 shape -> 什么都不画（比问号更糟）。
   改成：优先用系统黑体/雅黑的字体文件；回退链上任何一环都不支持该字时，退回原字体（至少画得出 notdef）。"""
import io

LOADER = '''    /** 加载系统 CJK 字体做缺字回退；都找不到就退回逻辑字体 */
    private static Font loadCjkFallback(float size) {
        String[] cands = {
                "C:/Windows/Fonts/simhei.ttf",     // 黑体（单文件，最稳）
                "C:/Windows/Fonts/msyh.ttc",       // 微软雅黑
                "C:/Windows/Fonts/simsun.ttc",     // 宋体
                "C:/Windows/Fonts/simkai.ttf"      // 楷体
        };
        for (String p : cands) {
            try {
                java.io.File f = new java.io.File(p);
                if (f.isFile()) {
                    return Font.createFont(Font.TRUETYPE_FONT, f).deriveFont(size);
                }
            } catch (Throwable ignored) {
            }
        }
        return new Font("Dialog", Font.PLAIN, (int) size);
    }

'''

# ---------------------------------------------------------------- LargeSignPainter
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\LargeSignPainter.java'
s = io.open(p, encoding='utf-8').read()

s = s.replace('''        this.fallbackFont = new Font("Dialog", Font.PLAIN, 64);''',
              '''        this.fallbackFont = loadCjkFallback(64f);''', 1)

# 插到类里（构造函数前）
anchor = '''    private final Font font;'''
assert anchor in s
s = s.replace(anchor, LOADER + anchor, 1)

old = '''            char ch = text.charAt(i);
            Font uf = f.canDisplay(ch) ? f : fallbackFont.deriveFont((float) sizePx);
            GlyphVector one = uf.createGlyphVector(frc, new char[]{ch});'''
new = '''            char ch = text.charAt(i);
            // 逐级挑字体：主字体 → 系统 CJK → 都画不了就退回主字体（至少能看到 notdef，不会整块空白）
            Font uf;
            if (f.canDisplay(ch)) {
                uf = f;
            } else if (fallbackFont.canDisplay(ch)) {
                uf = fallbackFont.deriveFont((float) sizePx);
            } else {
                uf = f;
            }
            GlyphVector one = uf.createGlyphVector(frc, new char[]{ch});'''
assert old in s, 'large glyph'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('LargeSignPainter 回退链 ok')

# ---------------------------------------------------------------- SmallSignPainter
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\SmallSignPainter.java'
s = io.open(p, encoding='utf-8').read()

s = s.replace('''        this.fallbackFont = new java.awt.Font("Dialog", java.awt.Font.PLAIN, CN_SIZE);''',
              '''        this.fallbackFont = loadCjkFallback(CN_SIZE);''', 1)

anchor2 = '''    private final Font cnFont;'''
assert anchor2 in s
s = s.replace(anchor2, LOADER.replace('Font.createFont', 'java.awt.Font.createFont')
              .replace('return new Font("Dialog", Font.PLAIN, (int) size);',
                       'return new java.awt.Font("Dialog", java.awt.Font.PLAIN, (int) size);')
              .replace('private static Font loadCjkFallback', 'private static java.awt.Font loadCjkFallback')
              .replace('Font.TRUETYPE_FONT', 'java.awt.Font.TRUETYPE_FONT')
              + anchor2, 1)

old2 = '''    private Shape glyphShape(char ch, double inkH) {
        Font f = cnFont.canDisplay(ch) ? cnFont : fallbackFont;'''
new2 = '''    private Shape glyphShape(char ch, double inkH) {
        Font f;
        if (cnFont.canDisplay(ch)) {
            f = cnFont;
        } else if (fallbackFont.canDisplay(ch)) {
            f = fallbackFont;
        } else {
            f = cnFont;      // 都画不了也别返回空 shape，至少画 notdef
        }'''
assert old2 in s, 'small glyph'
s = s.replace(old2, new2, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SmallSignPainter 回退链 ok')
