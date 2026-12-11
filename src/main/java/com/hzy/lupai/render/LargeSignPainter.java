package com.hzy.lupai.render;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * 大牌（门架式路口指路牌）贴图绘制。
 * <p>
 * 移植自 render_pil.py：底图不动，只在固定槽位里擦字 + 画字。
 * 底图尺寸 2268×1512（与 新模板.pptx 画布一致）。
 */
public final class LargeSignPainter {

    public static final int BASE_W = 2268;
    public static final int BASE_H = 1512;

    /** 牌面用色 */
    public static final Color WHITE = Color.WHITE;
    public static final Color BLUE = new Color(27, 78, 169);
    /** pt -> px */
    public static final float PT = 4f / 3f;

    /** 一个文字槽位 */
    public static final class Slot {
        public final int L, T, W, H;
        public final double cnPt, enPt, sizePt;
        public final Color color;
        public final boolean centerX;

        Slot(int l, int t, int w, int h, double cnPt, double enPt, double sizePt,
             Color color, boolean centerX) {
            this.L = l;
            this.T = t;
            this.W = w;
            this.H = h;
            this.cnPt = cnPt;
            this.enPt = enPt;
            this.sizePt = sizePt;
            this.color = color;
            this.centerX = centerX;
        }
    }

    public static final Map<String, Slot> SLOTS = new HashMap<>();

    /** 字号统一定义：所有路名、所有距离都用同一套，别让某个槽位单独漂移 */
    public static final double NAME_CN_PT = 125;
    public static final double NAME_EN_PT = 76;
    public static final double DIST_PT = 110;

    /**
     * 方位标记的固定版式：{汉字左边界, 字母左边界, 底边 y, 字母纵向微调}。
     * <p>
     * 四个方向各调各的，不参与动态居中 —— 每个字的字形高低本来就不一样，
     * 自动对齐反而会一低一高，必须逐方向手工校。
     */
    private static final Map<String, double[]> DIR_LAYOUT = new HashMap<>();

    static {
        // {汉字左边界, 字母左边界, 底边 y, 字母纵向微调（负=上移）}
        // 圆底字母（E/S）有 overshoot，底边对齐后视觉反而更低，所以各自上移一点
        DIR_LAYOUT.put("北", new double[]{71, 196, 152, -9});
        DIR_LAYOUT.put("东", new double[]{74, 198, 152, -9});
        DIR_LAYOUT.put("南", new double[]{72, 195, 152, -6});
        DIR_LAYOUT.put("西", new double[]{63, 185, 152, -9});
    }

    static {
        // 与 render_pil.py 的 SLOTS 完全一致
        // 左上角方位（如「西 W」）：汉字+字母整组相对下面的箭头居中（箭头中心 x≈150）
        SLOTS.put("north", new Slot(20, 40, 260, 120, 0, 0, 70, BLUE, true));
        // 顶部主路名区域：用户圈定的红框 —— x 419~1845、y 43~532，中心 (1132, 287)。
        // 中文+英文这一整块在这个框里横竖都居中，距离紧挨着路名右边。
        SLOTS.put("top_name", new Slot(419, 43, 1426, 489, NAME_CN_PT, NAME_EN_PT, 0, WHITE, true));
        SLOTS.put("top_dist", new Slot(1720, 235, 480, 180, 0, 0, DIST_PT, WHITE, true));
        // 左侧直接取右侧的镜像：right_name 右边距 2268-1350-850=68，
        // 镜像后左边距同样是 68，两侧完全对称，也不会贴边。
        SLOTS.put("left_name", new Slot(68, 500, 850, 360, NAME_CN_PT, NAME_EN_PT, 0, WHITE, true));
        SLOTS.put("left_dist", new Slot(68, 880, 700, 180, 0, 0, DIST_PT, WHITE, true));
        // 右侧路名区：加宽到 850 放得下 5 个字（125pt 不压缩），整体往右靠避免压到中央箭头
        SLOTS.put("right_name", new Slot(1350, 500, 850, 360, NAME_CN_PT, NAME_EN_PT, 0, WHITE, true));
        SLOTS.put("right_dist", new Slot(1500, 880, 700, 180, 0, 0, DIST_PT, WHITE, true));
        SLOTS.put("cross", new Slot(840, 838, 600, 150, 0, 0, 88, WHITE, true));
        // 底部白条：字号跟上面的距离保持一致（DIST_PT），超宽时压窄整行、左边界不动
        SLOTS.put("bottom", new Slot(290, 1250, 1920, 210, 0, 0, DIST_PT, BLUE, false));
    }

    /** 加载系统 CJK 字体做缺字回退；都找不到就退回逻辑字体 */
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

    private final Font font;
    /** sign.ttf 缺字时的回退字体（Dialog 是逻辑字体，缺字会落到系统 CJK 字体上） */
    private final Font fallbackFont;
    private final FontRenderContext frc = new FontRenderContext(null, true, true);
    /** 临时诊断节流（bottom 槽位日志），定位完删掉 */
    private static long LAST_DIAG = 0L;

    public LargeSignPainter(Font font) {
        this.font = font;
        this.fallbackFont = loadCjkFallback(64f);
    }

    // ---------------------------------------------------------------- 度量

    /** 一段文字在给定字号下的 ink 轮廓；xScale/yScale 做非等比压缩（字号不变） */
    private Shape shape(String text, double sizePx, double tracking, double xScale, double yScale) {
        if (text == null || text.isEmpty()) return null;
        Font f = font.deriveFont((float) sizePx);
        GlyphVector gv = f.createGlyphVector(frc, text);
        int n = gv.getNumGlyphs();
        if (n == 0) return null;
        // 逐字拼装（AWT 的 layoutGlyphVector 不方便插字距，这里手工摆）
        java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
        double cx = 0;
        double sx = xScale <= 0 ? 1.0 : xScale;
        double sy = yScale <= 0 ? 1.0 : yScale;
        for (int i = 0; i < n; i++) {
            // sign.ttf 覆盖不全（自定义路名里出现生僻字/常用字都可能缺），
            // 缺字时改用系统逻辑字体，别让它画成 ???? 看起来像没保存
            char ch = text.charAt(i);
            // 逐级挑字体：主字体 → 系统 CJK → 都画不了就退回主字体（至少能看到 notdef，不会整块空白）
            Font uf;
            if (f.canDisplay(ch)) {
                uf = f;
            } else if (fallbackFont.canDisplay(ch)) {
                uf = fallbackFont.deriveFont((float) sizePx);
            } else {
                uf = f;
            }
            GlyphVector one = uf.createGlyphVector(frc, new char[]{ch});
            Shape s = one.getGlyphOutline(0);
            AffineTransform at = AffineTransform.getTranslateInstance(cx, 0);
            at.concatenate(AffineTransform.getScaleInstance(sx, sy));
            path.append(at.createTransformedShape(s), false);
            cx += (one.getGlyphMetrics(0).getAdvanceX() + tracking * sizePx) * sx;
        }
        return path;
    }

    private Shape shape(String text, double sizePx, double tracking, double xScale) {
        return shape(text, sizePx, tracking, xScale, 1.0);
    }

    private Shape shape(String text, double sizePx, double tracking) {
        return shape(text, sizePx, tracking, 1.0, 1.0);
    }

    /** 文字 ink 高度（压宽度不影响高度） */
    private double inkHeight(String text, double sizePx, double tracking) {
        Shape s = shape(text, sizePx, tracking);
        if (s == null) return 0;
        Rectangle2D b = s.getBounds2D();
        return b.getHeight();
    }

    /** 文字自然宽度 */
    private double inkWidth(String text, double sizePx, double tracking) {
        Shape s = shape(text, sizePx, tracking);
        if (s == null) return 0;
        return s.getBounds2D().getWidth();
    }

    /**
     * 横向压缩系数：放不下时**只压字宽，不缩字号**（用户要求：宁可字形变窄，不要字变小）。
     * 返回 1.0 表示不用压。
     */
    /**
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

    private double squash(String text, double sizePx, double maxW, double tracking) {
        double w = inkWidth(text, sizePx, tracking);
        if (w <= maxW || w <= 0) return 1.0;
        // ⚠ 必须留下限：输入一整句话时 maxW/w 可能是 0.02，
        // 字被压成一根细线 —— 屏幕上看起来就是「这个槽位是空的」。
        return Math.max(0.35, maxW / w);
    }

    /**
     * 在槽位里画中英两行（整体垂直居中）。
     *
     * @return 中文那一行的 ink 边界；画距离时要把距离贴到名字右边，就靠它定位
     */
    public Rectangle2D drawBlock(Graphics2D g, String cn, String en, Slot s, Color color,
                                 double trackingCn, double trackingEn) {
        return drawBlock(g, cn, en, s, color, trackingCn, trackingEn, s.W * 0.94);
    }

    /**
     * 在槽位里画中英两行（整体垂直居中）。放不下时压字宽、不缩字号。
     *
     * @param maxW 中文行允许的最大宽度（外部可传更小的值，比如要给右边距离让位）
     * @return 中文那一行的 ink 边界；画距离时要把距离贴到名字右边，就靠它定位
     */
    public Rectangle2D drawBlock(Graphics2D g, String cn, String en, Slot s, Color color,
                                 double trackingCn, double trackingEn, double maxW) {
        // ⚠ 单行槽位（cross 菱形 / bottom 白条 / *_dist）没有中文字号 cnPt，进这里一定画成
        //   0×0 空轮廓 —— 直接拒绝，交给 paint() 的单行分支（用 sizePt）。
        if (cn == null || cn.isEmpty() || s.cnPt <= 0) return null;
        double cs = s.cnPt * PT;
        double[] fitCn = fit(cn, cs, maxW, trackingCn);  // 先压宽，压不动才缩字号
        cs = fitCn[0];
        double sx = fitCn[1];
        double cH = inkHeight(cn, cs, trackingCn);
        String e = en == null ? "" : en;
        double es = 0, esx = 1.0, eH = 0, gap = 0;
        if (!e.isEmpty()) {
            es = s.enPt * PT;
            esx = squash(e, es, maxW, trackingEn);
            eH = inkHeight(e, es, trackingEn);
            gap = 0.22 * cs;
        }
        double totalH = cH + (e.isEmpty() ? 0 : gap + eH);
        double y = s.T + (s.H - totalH) / 2.0;

        double cx = s.L + s.W / 2.0;
        Shape cnShape = shape(cn, cs, trackingCn, sx);
        Rectangle2D cb = cnShape == null ? new Rectangle2D.Double(0, 0, 0, 0) : cnShape.getBounds2D();
        drawLine(g, cn, s.centerX ? cx : s.L, y, cs, color, trackingCn, s.centerX, sx);
        if (!e.isEmpty()) {
            drawLine(g, e, cx, y + cH + gap, es, color, trackingEn, true, esx);
        }
        double inkLeft = s.centerX ? (cx - cb.getWidth() / 2.0) : s.L;
        return new Rectangle2D.Double(inkLeft, y, cb.getWidth(), cb.getHeight());
    }

    /** 画一行（ink 顶部对齐 yTop）；center=true 时 x0 是中心 */
    public void drawLine(Graphics2D g, String text, double x0, double yTop, double sizePx,
                         Color color, double tracking, boolean center) {
        drawLine(g, text, x0, yTop, sizePx, color, tracking, center, 1.0);
    }

    /** 画一行，带横向压缩系数 */
    public void drawLine(Graphics2D g, String text, double x0, double yTop, double sizePx,
                         Color color, double tracking, boolean center, double xScale) {
        drawLine(g, text, x0, yTop, sizePx, color, tracking, center, xScale, 1.0);
    }

    /** 画一行，横向/纵向各自缩放（纵向拉伸用来让字母变高而不变粗） */
    public void drawLine(Graphics2D g, String text, double x0, double yTop, double sizePx,
                         Color color, double tracking, boolean center,
                         double xScale, double yScale) {
        if (text == null || text.isEmpty()) return;
        Shape s = shape(text, sizePx, tracking, xScale, yScale);
        if (s == null) return;
        Rectangle2D b = s.getBounds2D();
        double x = center ? (x0 - b.getWidth() / 2.0 - b.getX()) : (x0 - b.getX());
        double y = yTop - b.getY();
        AffineTransform old = g.getTransform();
        g.translate(x, y);
        g.setColor(color);
        g.fill(s);
        g.setTransform(old);
    }

    // ---------------------------------------------------------------- 主流程

    /** 单个槽位绘制请求 */
    public static final class Text {
        public final String slot;
        public final String cn;
        public final String en;

        public Text(String slot, String cn, String en) {
            this.slot = slot;
            this.cn = cn;
            this.en = en;
        }
    }

    /**
     * 在底图上绘制完整一块大牌。
     *
     * @param base  无字底图（2268×1512）
     * @param texts 要填的槽位文字
     */
    public BufferedImage paint(BufferedImage base, java.util.List<Text> texts) {
        BufferedImage out = new BufferedImage(base.getWidth(), base.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(base, 0, 0, null);

        // ---- 临时诊断：底部白条有文字却画不出来时看这行日志（定位完就删）----
        if (System.currentTimeMillis() - LAST_DIAG > 3000L) {
            for (Text t : texts) {
                if (!"bottom".equals(t.slot)) continue;
                LAST_DIAG = System.currentTimeMillis();
                Slot s = SLOTS.get("bottom");
                double sz = (s.sizePt > 0 ? s.sizePt : s.cnPt) * PT;
                Shape dbg = shape(t.cn, sz, 0.02);
                com.hzy.lupai.Lupai.LOG.info(
                        "[lupai] bottom诊断: cn='{}' en={} shape={} inkH={} inkW={} T={} H={} size={} sx={}",
                        t.cn, t.en, dbg == null ? "null" : "ok",
                        dbg == null ? -1 : (int) dbg.getBounds2D().getHeight(),
                        dbg == null ? -1 : (int) dbg.getBounds2D().getWidth(),
                        s.T, s.H, (int) sz, String.format("%.2f", squash(t.cn, sz, s.W * 0.96, 0.02)));
                break;
            }
        }

        // ---- 顶部区域整体排版：主路名 + 距离当成一组，把可用宽度撑满 ----
        String topCn = null, topEn = null, topDist = null;
        for (Text t : texts) {
            if ("top_name".equals(t.slot)) {
                topCn = t.cn;
                topEn = t.en;
            } else if ("top_dist".equals(t.slot)) {
                topDist = t.cn;
            }
        }
        if (topCn != null && !topCn.isEmpty()) {
            Slot ns = SLOTS.get("top_name");
            Slot ds = SLOTS.get("top_dist");

            double baseCn = ns.cnPt * PT;        // 统一 125pt
            double baseDist = ds.sizePt * PT;
            String en = topEn == null ? "" : topEn;

            double cnSize = baseCn;
            double distSize = baseDist;
            double wName0 = inkWidth(topCn, cnSize, 0.07);
            double wDist = topDist == null ? 0 : inkWidth(topDist, distSize, 0.02);
            double gapW = topDist == null ? 0 : distSize * 0.30;

            // 名字本身在红框里横向居中；放不下只压字宽
            double centerX = ns.L + ns.W / 2.0;
            double[] fitCn = fit(topCn, cnSize, ns.W * 0.98, 0.07);
            double drawCnSize = fitCn[0];
            double sx = fitCn[1];
            double wName = inkWidth(topCn, drawCnSize, 0.07) * sx;
            if (wName > ns.W * 0.98) wName = ns.W * 0.98;
            double startX = centerX - wName / 2.0;

            double cH = inkHeight(topCn, drawCnSize, 0.07);
            double eSize = ns.enPt * PT;                          // 统一 76pt
            double esx = en.isEmpty() ? 1.0 : squash(en, eSize, Math.max(ns.W * 0.98, wName), 0.02);
            double eH = en.isEmpty() ? 0 : inkHeight(en, eSize, 0.02);
            double gapEn = en.isEmpty() ? 0 : 0.22 * cnSize;
            double totalH = cH + (en.isEmpty() ? 0 : gapEn + eH);
            double y = ns.T + (ns.H - totalH) / 2.0;               // 中英文整块竖向居中

            // 名字左对齐到居中位置，英文居中对齐名字本身
            drawLine(g, topCn, startX, y, drawCnSize, ns.color, 0.07, false, sx);
            if (!en.isEmpty()) {
                drawLine(g, en, startX + wName / 2.0, y + cH + gapEn,
                        eSize, ns.color, 0.02, true, esx);
            }
            if (topDist != null) {
                double dH = inkHeight(topDist, distSize, 0.02);
                // 纵向压得比路名中线低一点才平衡；最下面那行（bottom）不动
                double dY = y + (cH - dH) / 2.0 + cH * 0.26;
                double distX = startX + wName + gapW;             // 紧挨着路名右边
                double maxRight = BASE_W - 60;
                if (distX + wDist > maxRight) {                   // 别把距离推出画布
                    distX = maxRight - wDist;
                    if (distX < startX + wName) distX = startX + wName;
                }
                drawLine(g, topDist, distX, dY, distSize, ds.color, 0.02, false);
            }
        }

        for (Text t : texts) {
            if ("top_name".equals(t.slot) || "top_dist".equals(t.slot)) continue;
            Slot s = SLOTS.get(t.slot);
            if (s == null) continue;
            if ("north".equals(t.slot)) {
                // 方位字：四个方向用固定版式，汉字和字母各自定死坐标，
                // 这样每个方向都能单独调到视觉完全对称（动态居中做不到）。
                String txt = t.cn == null ? "" : t.cn;
                int sp = txt.indexOf(' ');
                String cnPart = sp > 0 ? txt.substring(0, sp) : txt;
                String abPart = sp > 0 ? txt.substring(sp + 1) : "";
                if (cnPart.isEmpty()) continue;
                double[] lay = DIR_LAYOUT.getOrDefault(cnPart, new double[]{71, 195, 152, 0});
                double cnSize = s.sizePt * PT;
                // 字母用同一字号、只纵向拉伸（放大字号会把笔画一起加粗，看着比汉字重）
                double abSize = cnSize * 1.25;
                double abSy = 1.0;
                double bottomY = lay[2];
                double abDy = lay.length > 3 ? lay[3] : 0;
                if (!abPart.isEmpty()) {
                    double yAb = bottomY - inkHeight(abPart, abSize, 0.02) * abSy + abDy;
                    drawLine(g, abPart, lay[1], yAb, abSize, s.color, 0.02, false, 1.0, abSy);
                }
                double yCn = bottomY - inkHeight(cnPart, cnSize, 0.02);
                drawLine(g, cnPart, lay[0], yCn, cnSize, s.color, 0.02, false);
                continue;
            }
            // ⚠ 必须同时看槽位有没有中文行字号：只有 sizePt 的单行槽位（cross / bottom / *_dist）
            //   被上游塞了 en 时，drawBlock 会用 cnPt=0 的字号画成空轮廓（不报错、不崩溃），
            //   表现就是「这个槽位不显示了」。
            if (t.en != null && s.cnPt > 0) {
                drawBlock(g, t.cn, t.en, s, s.color, 0.07, 0.02);
            } else {
                // 单行（距离 / 中央标签）—— 超宽压窄字形，左对齐的不动左边界
                // ⚠ sizePt 为 0 的双行槽位（*_name）在 en 为空时会掉到这里，字号不能取 0，
                //    否则画出来是空白（用户看到的就是"这个槽位什么都显示不出来"）。
                double size = (s.sizePt > 0 ? s.sizePt : s.cnPt) * PT;
                double sx = squash(t.cn, size, s.W * 0.96, 0.02);
                double cx = s.centerX ? (s.L + s.W / 2.0) : s.L;
                double y = s.T + (s.H - inkHeight(t.cn, size, 0.02)) / 2.0;
                drawLine(g, t.cn, cx, y, size, s.color, 0.02, s.centerX, sx);
            }
        }
        g.dispose();
        return out;
    }
}
