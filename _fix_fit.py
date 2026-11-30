# -*- coding: utf-8 -*-
"""大牌路名太长时：squash 有下限(0.35)之后会溢出槽位，需要在触底时按比例缩字号兜底。
   规则（用户定的）：优先压字宽、字号不动；压到极限仍放不下才缩字号。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\LargeSignPainter.java'
s = io.open(p, encoding='utf-8').read()

# 工具方法
anchor = '''    private double squash(String text, double sizePx, double maxW, double tracking) {'''
helper = '''    /**
     * 先压字宽、压到下限还放不下才缩字号。
     * 返回 {最终字号, 横向压缩比}。
     */
    private double[] fit(String text, double sizePx, double maxW, double tracking) {
        double sx = squash(text, sizePx, maxW, tracking);
        if (sx > 0.36) return new double[]{sizePx, sx};
        // 0.35 是下限，此时宽度 = inkWidth * 0.35；还超就按比例缩小字号
        double w = inkWidth(text, sizePx, tracking) * 0.35;
        if (w <= maxW) return new double[]{sizePx, 0.35};
        double size = sizePx * (maxW / w);
        return new double[]{Math.max(sizePx * 0.45, size), 0.35};
    }

''' + anchor
assert anchor in s
s = s.replace(anchor, helper, 1)

# 顶部排版：top_name 中文行
old = '''            double sx = squash(topCn, cnSize, ns.W * 0.98, 0.07);
            double wName = wName0 * sx;
            double startX = centerX - wName / 2.0;

            double cH = inkHeight(topCn, cnSize, 0.07);'''
new = '''            double[] fitCn = fit(topCn, cnSize, ns.W * 0.98, 0.07);
            double drawCnSize = fitCn[0];
            double sx = fitCn[1];
            double wName = inkWidth(topCn, drawCnSize, 0.07) * sx;
            if (wName > ns.W * 0.98) wName = ns.W * 0.98;
            double startX = centerX - wName / 2.0;

            double cH = inkHeight(topCn, drawCnSize, 0.07);'''
assert old in s, 'top name fit'
s = s.replace(old, new, 1)

# 顶部排版：画中文用的字号
old2 = '''            drawLine(g, topCn, startX, y, cnSize, ns.color, 0.07, false, sx);'''
new2 = '''            drawLine(g, topCn, startX, y, drawCnSize, ns.color, 0.07, false, sx);'''
assert old2 in s
s = s.replace(old2, new2, 1)

# drawBlock：通用中英两行
old3 = '''        double cs = s.cnPt * PT;                       // 字号固定
        double sx = squash(cn, cs, maxW, trackingCn);   // 超宽就压窄字形
        double cH = inkHeight(cn, cs, trackingCn);'''
new3 = '''        double cs = s.cnPt * PT;
        double[] fitCn = fit(cn, cs, maxW, trackingCn);  // 先压宽，压不动才缩字号
        cs = fitCn[0];
        double sx = fitCn[1];
        double cH = inkHeight(cn, cs, trackingCn);'''
assert old3 in s, 'drawBlock fit'
s = s.replace(old3, new3, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('fit 兜底 ok:', 'double[] fit(' in s)
