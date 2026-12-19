# -*- coding: utf-8 -*-
"""LED 点阵文字改用衬线字体（宋体 / STSong），没有则用 Java 逻辑 SERIF。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

if 'serifFont()' not in s:
    old = '''    /** LED 点阵贴图尺寸 / 灯珠间距 */'''
    new = '''    private static Font serifBase;

    /** 信息屏用的衬线字体：优先系统宋体（simsun.ttc / STSONG.TTF），没有就用 Java 逻辑 Serif */
    private static Font serifFont() {
        if (serifBase == null) {
            String[] paths = {
                    "C:\\\\Windows\\\\Fonts\\\\simsun.ttc",
                    "C:\\\\Windows\\\\Fonts\\\\STSONG.TTF",
                    "C:\\\\Windows\\\\Fonts\\\\simsunb.ttf"
            };
            for (String p : paths) {
                try {
                    java.io.File f = new java.io.File(p);
                    if (f.isFile()) {
                        serifBase = Font.createFont(Font.TRUETYPE_FONT, f);
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (serifBase == null) serifBase = new Font(Font.SERIF, Font.BOLD, 32);
            Lupai.LOG.info("[lupai] 信息屏 LED 字体: {}", serifBase.getFontName());
        }
        return serifBase;
    }

    /** LED 点阵贴图尺寸 / 灯珠间距 */'''
    assert old in s, '字段锚点未匹配'
    s = s.replace(old, new, 1)

    old = '''        Font base = SignDataProvider.fontFor("");
        if (base == null) base = new Font(Font.SANS_SERIF, Font.BOLD, 32);'''
    new = '''        // 字体：衬线（宋体），不是之前的交通 A 型无衬线字体
        Font base = serifFont();'''
    assert old in s, 'font 锚点未匹配'
    s = s.replace(old, new, 1)

    io.open(P, 'w', encoding='utf-8').write(s)
    print('渲染器: LED 字体改为衬线')
else:
    print('渲染器: 已有 serifFont')
