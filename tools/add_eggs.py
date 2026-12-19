# -*- coding: utf-8 -*-
"""给 RoadNamePainter 加「初音未来 / 洛天依」两组彩蛋。

用脚本文件而不是命令行内联，是因为 PowerShell 的 here-string 会把
中文引号/转义序列搞坏（已经踩了好几次）。
"""
import io
import sys

P = r'src\main\java\com\hzy\lupai\render\RoadNamePainter.java'
s = io.open(P, encoding='utf-8').read()

if 'EGG_MIKU' in s:
    print('已经加过了，跳过')
    sys.exit(0)

# ---------- 1) 词表 + 图片字段 ----------
anchor = '    private static BufferedImage EGG_MISAKA_IMG, EGG_HONOKA_IMG;'
if anchor not in s:
    print('锚点未找到: EGG 图片字段')
    sys.exit(1)

add = '''    /** 初音未来的别名 */
    private static final String[] EGG_MIKU = {
            "初音未来", "初音未來", "初音", "小初音", "世界第一公主",
            "miku", "hatsune", "hatsunemiku", "hatsune miku", "ミク"
    };
    /** 洛天依的别名 */
    private static final String[] EGG_TIANYI = {
            "洛天依", "天依", "小洛", "洛殿",
            "luotianyi", "luo tianyi", "tianyi", "luo_tianyi"
    };

'''
s = s.replace(anchor,
              add + '    private static BufferedImage EGG_MISAKA_IMG, EGG_HONOKA_IMG, EGG_MIKU_IMG, EGG_TIANYI_IMG;',
              1)

# ---------- 2) eggImage 派发 ----------
old = '        if (containsAny(hay, EGG_HONOKA)) return loadEgg(1);'
if old not in s:
    print('锚点未找到: eggImage 派发')
    sys.exit(1)
s = s.replace(old,
              old + '''
        if (containsAny(hay, EGG_MIKU)) return loadEgg(2);
        if (containsAny(hay, EGG_TIANYI)) return loadEgg(3);''', 1)

# ---------- 3) loadEgg 分支 ----------
mark = '        if (EGG_HONOKA_IMG == null) EGG_HONOKA_IMG = readRes('
if mark not in s:
    print('锚点未找到: loadEgg')
    sys.exit(1)
s = s.replace(mark, '''        if (which == 2) {
            if (EGG_MIKU_IMG == null) EGG_MIKU_IMG = readRes("egg_miku");
            return EGG_MIKU_IMG;
        }
        if (which == 3) {
            if (EGG_TIANYI_IMG == null) EGG_TIANYI_IMG = readRes("egg_tianyi");
            return EGG_TIANYI_IMG;
        }
''' + mark, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('已加：初音未来 / 洛天依 两组彩蛋')
