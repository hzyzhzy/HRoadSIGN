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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 小牌（两块牌式路名牌）贴图绘制。
 * <p>
 * 移植自 gen_lupai.py：
 * <ul>
 *   <li>模板贴图里牌面是「上下翻转」的，本类先在翻正后的坐标系里擦字、写字，再翻回去；</li>
 *   <li>只改写路名与白条英文，方向字 / 箭头 / 边框 / 立柱全部沿用模板像素；</li>
 *   <li>字号按 ink 高标定：中文 ink 高 100，英文按 60 号字；字中心间距按字数查表。</li>
 * </ul>
 */
public final class SmallSignPainter {

    // ---- 标定参数（原包实测）----
    public static final int CN_SIZE = 106;
    public static final int CN_INK_H = 100;
    public static final int EN_SIZE = 60;
    public static final int TEXT_CX = 453;
    public static final int SAFE_X0 = 120;
    public static final int SAFE_X1 = 792;
    private static final Map<Integer, Integer> PITCH = new HashMap<>();

    static {
        PITCH.put(3, 166);
        PITCH.put(4, 137);
    }

    /** 缺字回退（Dialog → 系统 CJK） */
    private final Font fallbackFont;
    /** 加载系统 CJK 字体做缺字回退；都找不到就退回逻辑字体 */
    private static java.awt.Font loadCjkFallback(float size) {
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
                    return java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, f).deriveFont(size);
                }
            } catch (Throwable ignored) {
            }
        }
        return new java.awt.Font("Dialog", java.awt.Font.PLAIN, (int) size);
    }

    private final Font cnFont;
    private final Font enFont;
    private final FontRenderContext frc = new FontRenderContext(null, true, true);

    public SmallSignPainter(Font cnFont, Font enFont) {
        this.cnFont = cnFont.deriveFont((float) CN_SIZE);
        this.enFont = enFont.deriveFont((float) EN_SIZE);
        this.fallbackFont = loadCjkFallback(CN_SIZE);
    }

    // ------------------------------------------------------------ 字形工具

    /** 单字按 ink 高精确缩放的轮廓 */
    private Shape glyphShape(char ch, double inkH) {
        Font f;
        if (cnFont.canDisplay(ch)) {
            f = cnFont;
        } else if (fallbackFont.canDisplay(ch)) {
            f = fallbackFont;
        } else {
            f = cnFont;      // 都画不了也别返回空 shape，至少画 notdef
        }
        GlyphVector gv = f.createGlyphVector(frc, String.valueOf(ch));
        Shape outline = gv.getOutline();
        Rectangle2D b = outline.getBounds2D();
        if (b.getHeight() <= 0) return null;
        // ⚠ 不能按每个字自己的 ink 高度缩放：那样「一」「二」这类扁字会被放大成
        // 一条粗横杠，同一行里字就不一样大了。统一按字体的 em 尺寸算缩放，
        // 0.94 是「路」这种满格的字形相对 em 的 ink 比例（和原来的观感一致）。
        double sc = inkH / (cnFont.getSize2D() * 0.94);
        // 按 ink *底部*（≈基线）对齐：不同字的 ink 高度不一样，按顶部对齐会让底部参差，
        // 一行字看起来就不在一条线上。
        AffineTransform at = AffineTransform.getTranslateInstance(-b.getX() * sc, -b.getMaxY() * sc);
        at.scale(sc, sc);
        return at.createTransformedShape(outline);
    }

    /** 一行英文的 ink 轮廓（不缩放，按标定字号） */
    private Shape lineShape(String text) {
        GlyphVector gv = enFont.createGlyphVector(frc, text);
        return gv.getOutline();
    }

    /** 单字 advance 宽度 */
    private double advance(char ch) {
        return cnFont.createGlyphVector(frc, String.valueOf(ch)).getGlyphPosition(1).getX();
    }

    private double advanceOf(String text) {
        GlyphVector gv = enFont.createGlyphVector(frc, text);
        int n = gv.getNumGlyphs();
        return gv.getGlyphPosition(n).getX();
    }

    /** 字数 -> 字中心 x 列表 */
    public static double[] positions(int n) {
        Integer p = PITCH.get(n);
        double pitch;
        if (p != null) {
            pitch = p;
        } else {
            pitch = Math.min(137.0, (SAFE_X1 - SAFE_X0 - CN_INK_H) / Math.max(1, n - 1.0));
        }
        double start = TEXT_CX - pitch * (n - 1) / 2.0;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = start + i * pitch;
        return out;
    }

    // ------------------------------------------------------------ 主流程

    /**
     * 在一块「已翻正」的牌面上擦掉旧字、写上新字。
     *
     * @param src  翻正后的牌面图像（会被原地修改）
     * @param base 牌面底色
     */
    public void repaintPanel(BufferedImage src, Color base, String name, String en) {
        int w = src.getWidth(), h = src.getHeight();

        // 1) 找出白条：白像素多的行段里最下面那段
        int[] whiteRow = new int[h];
        boolean[][] isWhite = new boolean[h][w];
        boolean[][] isDark = new boolean[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
                boolean white = a > 200 && r > 225 && g > 225 && b > 225;
                boolean dark = a > 180 && r < 90 && g < 90 && b < 90;
                isWhite[y][x] = white;
                isDark[y][x] = dark;
                if (white) whiteRow[y]++;
            }
        }
        int sy0 = -1, sy1 = -1;
        int runStart = -1;
        List<int[]> segs = new ArrayList<>();
        for (int y = 0; y < h; y++) {
            if (whiteRow[y] > 250) {
                if (runStart < 0) runStart = y;
            } else {
                if (runStart >= 0) {
                    if (y - runStart >= 25) segs.add(new int[]{runStart, y - 1});
                    runStart = -1;
                }
            }
        }
        if (runStart >= 0 && h - runStart >= 25) segs.add(new int[]{runStart, h - 1});
        if (!segs.isEmpty()) {
            int[] last = segs.get(segs.size() - 1);
            sy0 = last[0];
            sy1 = last[1];
        }

        Graphics2D g = src.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // 2) 白条里的英文黑字 -> 填白
        if (sy0 >= 0) {
            g.setColor(Color.WHITE);
            g.fillRect(SAFE_X0, sy0, SAFE_X1 - SAFE_X0, sy1 - sy0 + 1);
        }

        // 3) 白条上方的白字路名 -> 填底色
        int tTop = Integer.MAX_VALUE, tBot = -1;
        int yLimit = sy0 >= 0 ? sy0 : h;
        for (int y = 0; y < yLimit; y++) {
            for (int x = SAFE_X0; x < Math.min(SAFE_X1, w); x++) {
                if (isWhite[y][x]) {
                    if (y < tTop) tTop = y;
                    if (y > tBot) tBot = y;
                }
            }
        }
        if (tBot >= 0) {
            g.setColor(base);
            g.fillRect(SAFE_X0, Math.max(0, tTop - 10), SAFE_X1 - SAFE_X0,
                    Math.min(h, tBot + 11) - Math.max(0, tTop - 10));
        }

        // 4) 写路名（ink 顶部对齐原字形顶部）
        if (name != null && !name.isEmpty()) {
            double[] cxs = positions(name.length());
            int inkTop = (tBot >= 0) ? tTop : Math.max(0, yLimit - CN_INK_H - 20);
            for (int i = 0; i < name.length(); i++) {
                Shape s = glyphShape(name.charAt(i), CN_INK_H);
                if (s == null) continue;
                g.setColor(Color.WHITE);
                AffineTransform old = g.getTransform();
                // 底部对齐 -> 传的是「原字底部」的 y
                g.translate(cxs[i] - CN_INK_H / 2.0, inkTop + CN_INK_H);
                g.fill(s);
                g.setTransform(old);
            }
        }

        // 5) 写英文（白条内，居中）
        if (sy0 >= 0 && en != null && !en.isEmpty()) {
            Shape s = lineShape(en);
            Rectangle2D b = s.getBounds2D();
            if (b.getHeight() > 0) {
                double sc = Math.min(1.0, (SAFE_X1 - SAFE_X0 - 20) / Math.max(1, b.getWidth()));
                AffineTransform old = g.getTransform();
                g.translate(TEXT_CX - b.getWidth() * sc / 2.0 - b.getX() * sc,
                        sy0 + ((sy1 - sy0 + 1) - b.getHeight() * sc) / 2.0 - b.getY() * sc);
                g.scale(sc, sc);
                g.setColor(Color.BLACK);
                g.fill(s);
                g.setTransform(old);
            }
        }
        g.dispose();
    }

    // ------------------------------------------------------------ 牌面定位

    /** 牌面主色（面积最大的高饱和色） */
    public static Color detectBase(BufferedImage img) {
        Map<Integer, Integer> cnt = new HashMap<>();
        int w = img.getWidth(), h = img.getHeight();
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                int argb = img.getRGB(x, y);
                if (((argb >>> 24) & 0xFF) <= 200) continue;
                int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
                int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
                if (mx - mn < 40) continue;      // 灰/白/黑
                if (mn > 200) continue;          // 近白
                cnt.merge(argb & 0xFFFFFF, 1, Integer::sum);
            }
        }
        int best = 0, bestN = 0;
        for (Map.Entry<Integer, Integer> e : cnt.entrySet()) {
            if (e.getValue() > bestN) {
                bestN = e.getValue();
                best = e.getKey();
            }
        }
        return bestN == 0 ? null : new Color(best);
    }

    /**
     * 找牌面 bbox 列表。与 Python 版一致：同色连通块，面积够大且宽度 > 800。
     *
     * @return int[]{x0,y0,x1,y1} 列表，按 y 升序
     */
    public static List<int[]> findPanels(BufferedImage img, Color base) {
        int w = img.getWidth(), h = img.getHeight();
        int br = base.getRed(), bg = base.getGreen(), bb = base.getBlue();
        boolean[][] m = new boolean[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                if (((argb >>> 24) & 0xFF) <= 200) continue;
                int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
                if (Math.abs(r - br) < 45 && Math.abs(g - bg) < 45 && Math.abs(b - bb) < 45) {
                    m[y][x] = true;
                }
            }
        }
        // 连通域（4 邻域，迭代栈）
        boolean[][] seen = new boolean[h][w];
        List<int[]> out = new ArrayList<>();
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        for (int sy = 0; sy < h; sy++) {
            for (int sx = 0; sx < w; sx++) {
                if (!m[sy][sx] || seen[sy][sx]) continue;
                int x0 = sx, x1 = sx, y0 = sy, y1 = sy;
                java.util.ArrayDeque<int[]> st = new java.util.ArrayDeque<>();
                st.push(new int[]{sx, sy});
                seen[sy][sx] = true;
                while (!st.isEmpty()) {
                    int[] p = st.pop();
                    int px = p[0], py = p[1];
                    if (px < x0) x0 = px;
                    if (px > x1) x1 = px;
                    if (py < y0) y0 = py;
                    if (py > y1) y1 = py;
                    for (int k = 0; k < 4; k++) {
                        int nx = px + dx[k], ny = py + dy[k];
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        if (!m[ny][nx] || seen[ny][nx]) continue;
                        seen[ny][nx] = true;
                        st.push(new int[]{nx, ny});
                    }
                }
                int area = 0;
                for (int yy = y0; yy <= y1; yy++) {
                    for (int xx = x0; xx <= x1; xx++) {
                        if (m[yy][xx] && seen[yy][xx]) area++;
                    }
                }
                if (area > 60000 && (x1 - x0) > 800) out.add(new int[]{x0, y0, x1, y1});
            }
        }
        out.sort((a, b) -> Integer.compare(a[1], b[1]));
        return out;
    }

    /** 上下翻转一块区域 */
    public static BufferedImage flipV(BufferedImage src, int x0, int y0, int x1, int y1) {
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out.setRGB(x, h - 1 - y, src.getRGB(x0 + x, y0 + y));
            }
        }
        return out;
    }

    /**
     * 完整生成一张小牌贴图。
     *
     * @param template 模板贴图（带旧字）
     * @param name     正面路名（朝 facing 那一面）
     * @param en       正面英文
     * @param name2    背面路名（朝向反方向的那块牌）；两块牌内容本来就不同
     * @param en2      背面英文
     */
    /**
     * 模板分析结果缓存（底色 + 面板矩形）。
     * <p>
     * ⚠⚠ <b>这是「第一次放牌很慢」的大头之一。</b>
     *   {@code detectBase} / {@code findPanels} 每次都要把 2048×2048 ≈ <b>419 万像素</b>
     *   逐像素扫一遍（找底色、找牌面矩形），比写盘还慢。
     *   而模板是固定的几张图（small_ew / small_ns / big_base），分析结果永不变化 ——
     *   按<b>图片实例</b>缓存一次即可（IdentityHashMap，同一张模板只算一次）。
     */
    private static final java.util.Map<BufferedImage, Object[]> TEMPLATE_CACHE =
            java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

    public BufferedImage generate(BufferedImage template, String name, String en,
                                  String name2, String en2) {
        Object[] cached = TEMPLATE_CACHE.get(template);
        Color base;
        List<int[]> panels;
        if (cached != null) {
            base = (Color) cached[0];
            @SuppressWarnings("unchecked")
            List<int[]> p2 = (List<int[]>) cached[1];
            panels = p2;
        } else {
            base = detectBase(template);
            if (base == null) throw new IllegalStateException("检测不到牌面底色");
            panels = findPanels(template, base);
            if (panels.isEmpty()) throw new IllegalStateException("定位不到牌面");
            TEMPLATE_CACHE.put(template, new Object[]{base, panels});
        }
        BufferedImage out = new BufferedImage(template.getWidth(), template.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D og = out.createGraphics();
        og.drawImage(template, 0, 0, null);
        og.dispose();

        for (int i = 0; i < panels.size(); i++) {
            int[] b = panels.get(i);
            // 面板按 y 升序：第一块是 +Z 面（朝 facing），第二块是 -Z 面（朝反向）
            String n = (i == 0 || name2 == null) ? name : name2;
            String e = (i == 0 || en2 == null) ? en : en2;
            int cy0 = Math.max(0, b[1] - 80);
            BufferedImage norm = flipV(template, 0, cy0, template.getWidth() - 1, b[3]);
            repaintPanel(norm, base, n, e);
            // 翻回去并贴回
            int nw = norm.getWidth(), nh = norm.getHeight();
            for (int y = 0; y < nh; y++) {
                for (int x = 0; x < nw; x++) {
                    out.setRGB(x, cy0 + (nh - 1 - y), norm.getRGB(x, y));
                }
            }
        }
        return out;
    }

    public BufferedImage generate(BufferedImage template, String name, String en) {
        return generate(template, name, en, name, en);
    }
}
