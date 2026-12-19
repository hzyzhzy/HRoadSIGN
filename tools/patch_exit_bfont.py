# -*- coding: utf-8 -*-
"""B 型字体（数字）+ 加粗描边；去掉出口小牌的扣件渲染。"""
import io, sys

P = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s = io.open(P, encoding='utf-8').read()

if 'bTypeFont' not in s:
    # 字段
    old = '''    private static Font builtinFont;'''
    new = '''    private static Font builtinFont;
    /** 交通 B 型字体（出口编号小牌的数字用），见 jtbz.ttf */
    private static Font bTypeFont;'''
    assert old in s, 'builtinFont 字段锚点未匹配'
    s = s.replace(old, new, 1)

    # ensureAssets 加载
    old = '''        Font font = loadBuiltinFont();
        builtinFont = font;'''
    new = '''        Font font = loadBuiltinFont();
        builtinFont = font;
        bTypeFont = loadBTypeFont();'''
    assert old in s, 'ensureAssets 锚点未匹配'
    s = s.replace(old, new, 1)

    # 加载方法：加在 FONT_RES 定义之后
    old = '''    /** 内置字体在 jar 里的路径 */
    private static final String FONT_RES = "/assets/lupai/font/sign.ttf";'''
    new = old + '''

    /** 交通 B 型字体在 jar 里的路径（编号数字用） */
    private static final String FONT_B_RES = "/assets/lupai/font/jtbz.ttf";

    /**
     * 加载交通 B 型字体（jtbz.ttf，只有 ASCII/数字）。
     * 和内置 A 型一样先解压到 config/lupai/fonts/ 再用 createFont(int, File)：
     * 避免 Font.createFont(int, InputStream) 的临时文件坑。
     */
    private static Font loadBTypeFont() {
        java.nio.file.Path fontFile = FMLPaths.CONFIGDIR.get()
                .resolve("lupai").resolve("fonts").resolve("jtbz.ttf");
        try {
            boolean ok = java.nio.file.Files.exists(fontFile)
                    && java.nio.file.Files.size(fontFile) > 0;
            if (!ok) {
                java.nio.file.Files.createDirectories(fontFile.getParent());
                try (InputStream in = SignDataProvider.class.getResourceAsStream(FONT_B_RES)) {
                    if (in != null) {
                        java.nio.file.Files.copy(in, fontFile,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        ok = java.nio.file.Files.exists(fontFile)
                                && java.nio.file.Files.size(fontFile) > 0;
                    }
                }
            }
            if (ok) return Font.createFont(Font.TRUETYPE_FONT, fontFile.toFile());
            Lupai.LOG.error("B 型字体缺失（{} 解压失败），编号回退内置字体", FONT_B_RES);
        } catch (Exception e) {
            Lupai.LOG.error("加载 B 型字体失败，编号回退内置字体", e);
        }
        return null;
    }'''
    assert old in s, 'FONT_RES 锚点未匹配'
    s = s.replace(old, new, 1)

    # drawExitNumber：B 型字体 + 描边加粗（整段替换）
    start = s.index('    private static void drawExitNumber(java.awt.Graphics2D g, String code,')
    end = s.index('        g.fill(scaled);\n    }', start) + len('        g.fill(scaled);\n    }')
    new_method = '''    private static void drawExitNumber(java.awt.Graphics2D g, String code,
                                       int sx, int sy, int sw, int sh) {
        // 数字字体：交通 B 型（jtbz.ttf）；没有就回退默认字体
        java.awt.Font f = bTypeFont != null ? bTypeFont : fontFor("");
        if (f == null) return;
        java.awt.font.FontRenderContext frc =
                new java.awt.font.FontRenderContext(null, true, true);
        java.awt.font.GlyphVector gv = f.deriveFont(200f).createGlyphVector(frc, code);
        java.awt.Shape outline = gv.getOutline();
        java.awt.geom.Rectangle2D b = outline.getBounds2D();
        if (b.getWidth() <= 0 || b.getHeight() <= 0) return;
        // B 型字体偏细 → 填 + 描边加粗。
        // 先按「字高 - 描边宽」缩放：填完再描一圈，总高正好 = 安全区高（顶满）。
        float strokeW = Math.max(1f, sh * 0.055f);
        double sY = (sh - strokeW) / b.getHeight();
        double sX = sY;
        double maxW = Math.max(1.0, sw - strokeW);
        if (b.getWidth() * sX > maxW) sX = maxW / b.getWidth();   // 超宽只压字宽
        double drawW = b.getWidth() * sX;
        double drawH = b.getHeight() * sY;
        double dx = sx + (sw - drawW) / 2.0 - b.getX() * sX;
        double dy = sy + (sh - (drawH + strokeW)) / 2.0 - b.getY() * sY;
        java.awt.Shape scaled = java.awt.geom.AffineTransform
                .getTranslateInstance(dx, dy)
                .createTransformedShape(
                        java.awt.geom.AffineTransform.getScaleInstance(sX, sY)
                                .createTransformedShape(outline));
        g.setColor(new java.awt.Color(0x007936));
        g.fill(scaled);
        g.setStroke(new java.awt.BasicStroke(strokeW, java.awt.BasicStroke.CAP_ROUND,
                java.awt.BasicStroke.JOIN_ROUND));
        g.draw(scaled);
    }'''
    s = s[:start] + new_method + s[end:]
    io.open(P, 'w', encoding='utf-8').write(s)
    print('SignDataProvider: 已加 B 型字体 + 描边加粗')
else:
    print('SignDataProvider: 已有 bTypeFont，跳过')

# ================= SignRenderer: 去掉扣件渲染 =================
P2 = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s2 = io.open(P2, encoding='utf-8').read()
if 'exitClampModel != null' in s2:
    start = s2.index('            if (exitClampModel != null) {')
    end = s2.index('            }\n        }\n    }', start) + len('            }\n')
    # 找到该 if 块结束（它在 for 循环体内，后面紧跟 "        }\n    }"）
    # 简单：截到 "            }\n" 之前的多行块——用括号匹配数更稳
    i = s2.index('{', start)
    depth = 0
    j = i
    while j < len(s2):
        if s2[j] == '{':
            depth += 1
        elif s2[j] == '}':
            depth -= 1
            if depth == 0:
                break
        j += 1
    # j 指向 if 块的 "}"；连带后面的换行删掉
    block_end = j + 1
    while block_end < len(s2) and s2[block_end] in ' \t':
        block_end += 1
    if block_end < len(s2) and s2[block_end] == '\n':
        block_end += 1
    s2 = s2[:start] + s2[block_end:]
    io.open(P2, 'w', encoding='utf-8').write(s2)
    print('SignRenderer: 已去掉扣件渲染')
else:
    print('SignRenderer: 没有扣件渲染块（可能已去掉）')
