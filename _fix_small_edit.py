# -*- coding: utf-8 -*-
"""小牌编辑界面：预览用小牌贴图（不是大牌），槽位换成「正面 / 背面 路名」两个输入框。"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) smallTexture 支持自定义
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

old = '''        final String fCn = cn;
        final String fEn = en;
        String key = "small|L5|" + theme + "\\u0001" + fCn + "\\u0001" + fEn + "\\u0001" + eastWest;
        return SignCache.getOrCreate(key, () -> smallPainter.generate(tpl, fCn, fEn, fCn, fEn));'''
new = '''        // 手动编辑：正面 / 背面分别可覆盖（格式同大牌，支持「中文|English」）
        String backCn = cn, backEn = en;
        if (be.isManualEdit()) {
            var ct = be.getCustomText();
            String[] f = splitCnEn(ct.get("small_front"), cn, en);
            cn = f[0];
            en = f[1];
            String[] b = splitCnEn(ct.get("small_back"), cn, en);
            backCn = b[0];
            backEn = b[1];
        }

        final String fCn = cn;
        final String fEn = en;
        final String bCn = backCn;
        final String bEn = backEn;
        String key = "small|L6|" + theme + "\\u0001" + fCn + "\\u0001" + fEn + "\\u0001" + bCn
                + "\\u0001" + bEn + "\\u0001" + eastWest;
        return SignCache.getOrCreate(key, () -> smallPainter.generate(tpl, fCn, fEn, bCn, bEn));'''
assert old in s, 'smallTexture pattern'
s = s.replace(old, new, 1)

anchor = '''    /** 手动编辑的文字覆盖自动内容（按槽位对齐；自动那边没有的槽位补在后面） */'''
add = '''    /** 把「中文|English」拆成 {中文, 英文}；没有竖线就只换中文，英文沿用 fallback */
    private static String[] splitCnEn(String raw, String fallbackCn, String fallbackEn) {
        if (raw == null || raw.isEmpty()) return new String[]{fallbackCn, fallbackEn};
        int bar = raw.indexOf('|');
        if (bar < 0) return new String[]{raw.trim(), fallbackEn};
        return new String[]{raw.substring(0, bar).trim(), raw.substring(bar + 1).trim()};
    }

''' + anchor
assert anchor in s
s = s.replace(anchor, add, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('smallTexture 自定义 ok')

# ---------------------------------------------------------------- 2) 编辑界面区分大小牌
p = ROOT + r'\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 画布尺寸 / 是否小牌
old2 = '''    private static final double CANVAS_W = 2268.0;
    private static final double CANVAS_H = 1513.0;'''
new2 = '''    /** 大牌画布 */
    private static final double CANVAS_W = 2268.0;
    private static final double CANVAS_H = 1513.0;
    /** 小牌模板（正方形 UV） */
    private static final double SMALL_W = 2048.0;
    private static final double SMALL_H = 2048.0;'''
assert old2 in s
s = s.replace(old2, new2, 1)

# 判定 + 画布尺寸方法
old3 = '''    private SignBlockEntity be() {'''
new3 = '''    /** 这块牌是不是小牌 */
    private boolean isSmall() {
        var level = Minecraft.getInstance().level;
        if (level == null) return false;
        return level.getBlockState(pos).getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && sb.kind() == com.hzy.lupai.block.SignBlock.Kind.SMALL;
    }

    private double canvasW() {
        return isSmall() ? SMALL_W : CANVAS_W;
    }

    private double canvasH() {
        return isSmall() ? SMALL_H : CANVAS_H;
    }

    private SignBlockEntity be() {'''
assert old3 in s
s = s.replace(old3, new3, 1)

# 预览尺寸按画布
s = s.replace('previewH = (int) (maxW * CANVAS_H / CANVAS_W);',
              'previewH = (int) (maxW * canvasH() / canvasW());', 1)
s = s.replace('previewW = (int) (previewH * CANVAS_W / CANVAS_H);',
              'previewW = (int) (previewH * canvasW() / canvasH());', 1)

# viewport / screenRect 用画布尺寸
s = s.replace('double vw = CANVAS_W / zoom;\n        double vh = CANVAS_H / zoom;',
              'double cw = canvasW(), ch = canvasH();\n        double vw = cw / zoom;\n        double vh = ch / zoom;', 1)
s = s.replace('double u0 = clamp(cx - vw / 2, 0, CANVAS_W - vw);',
              'double u0 = clamp(cx - vw / 2, 0, cw - vw);', 1)
s = s.replace('double v0 = clamp(cy - vh / 2, 0, CANVAS_H - vh);',
              'double v0 = clamp(cy - vh / 2, 0, ch - vh);', 1)

# 贴图：按类型选，且 uv 源尺寸用画布尺寸
s = s.replace('BufferedImage img = SignDataProvider.bigTexture(sbe, sbe.getTheme());',
              'BufferedImage img = isSmall()\n                ? SignDataProvider.smallTexture(sbe, sbe.getTheme())\n                : SignDataProvider.bigTexture(sbe, sbe.getTheme());', 1)
s = s.replace('(int) CANVAS_W, (int) CANVAS_H);',
              '(int) canvasW(), (int) canvasH());', 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('编辑界面按类型切画布 ok')
