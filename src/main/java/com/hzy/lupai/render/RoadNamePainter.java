package com.hzy.lupai.render;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Locale;

/**
 * 灯杆路名牌的牌面绘制，宽高比 <b>2.7 : 1</b>（游戏里 2.7 格 × 1 格）。
 * <p>
 * 版面照高速公路指示牌：整块蓝底，左侧一块方向图，右侧两行白色路名（中文 + 拼音英文）。
 * <p>
 * <b>方向块直接用从 PPT 导出的成品图</b>（{@code textures/sign/dir_n|s|e|w.png}）：
 * 四张图本身已经把「箭头 + 汉字 + 字母」的相对位置排好了，整块贴上去永远不会有错位问题。
 * <p>
 * <b>路名排版</b>：字号<b>永不缩减</b>；中文放得下先拉字距（上限 0.35 字号），放不下才压字宽
 * （下限 0.38）；英文<b>不拉字距</b>、只压缩；两行都在安全区内水平居中。
 */
public final class RoadNamePainter {

    /** 输出图尺寸，严格 2.7 : 1 */
    public static final int W = 1350;
    public static final int H = 500;

    /** 牌面蓝，取自 PPT 的 #1B4EA9 */
    private static final Color BLUE = new Color(0x1B, 0x4E, 0xA9);

    /** 方向图竖直范围（PPT slide1 实测 y 18.0%~81.8%） */
    private static final float DIR_Y0 = 0.180f, DIR_Y1 = 0.818f;

    /** 边框与留白 */
    private static final float BORDER_RATIO = 0.040f;   // 线宽 / 牌高

    /** 彩蛋角色图占牌高的比例（留出上下边距，别顶到边框） */
    private static final float EGG_H_RATIO = 0.78f;
    /** 彩蛋角色图离牌边的边距（占牌高的比例） */
    private static final float EGG_MARGIN_RATIO = 0.06f;
    /** 角色区宽度上限（占牌高的比例）。只对比例过宽的图生效，别把路名挤掉 */
    private static final float EGG_MAX_W_RATIO = 0.95f;
    /** 路名文字的固定起始位置（占牌宽）。被截断的彩蛋图会把字压到这里，不再被图挤走 */
    private static final float EGG_TEXT_X = 0.28f;
    private static final float RADIUS_RATIO = 0.0267f;  // 圆角半径 / 牌高
    /** 方向图左右两侧的留白（相同值 → 到边框、到路名区的距离一致） */
    private static final float SIDE_GAP = 0.030f;

    /** 路名安全区右边界（躲开白边框内缘） */
    private static final float SAFE_RIGHT = 0.968f;

    /** 字距上限（相对字号）、字宽压缩下限（只压字宽、不缩字号） */
    private static final float MAX_TRACKING = 0.35f;
    private static final float MIN_XSCALE = 0.38f;

    private static final BufferedImage[] DIR_IMG = new BufferedImage[4];

    // ---------------------------------------------------------------- 彩蛋
    /** 御坂美琴的全部常见名字/别称（中文、罗马字、日文假名、粉丝称呼） */
    private static final String[] EGG_MISAKA = {
            "御坂美琴", "御坂", "炮姐", "砲姐", "超电磁炮", "超電磁砲", "美琴", "小琴琴",
            "电击公主", "電擊公主", "常盘台", "常盤台", "姐姐大人",
            "misaka", "mikoto", "railgun", "bilibili", "biribiri",
            "みさか", "みこと", "ビリビリ", "レールガン"
    };
    /** 高坂穗乃果的全部常见名字/别称 */
    private static final String[] EGG_HONOKA = {
            "高坂穗乃果", "高坂穂乃果", "穗乃果", "穂乃果", "果皇", "小果",
            // ⚠ 「高穗」是「高坂穗乃果」的简称/谐音，本服有一条「高穗大道」，
            //   玩家期望那条路也出这个彩蛋 —— 但词表里原先只有正式叫法，
            //   「高穗大道」跟它们一个都对不上，所以这个彩蛋永远不显示。
            "高穗",
            "honoka", "kousaka", "kosaka", "kōsaka", "kohsaka",
            "ほのか", "こうさか"
    };

    /** 初音未来的别名 */
    private static final String[] EGG_MIKU = {
            "初音未来", "初音未來", "初音", "小初音", "世界第一公主",
            "miku", "hatsune", "hatsunemiku", "hatsune miku", "ミク"
    };
    /** 洛天依的别名 */
    private static final String[] EGG_TIANYI = {
            "洛天依", "天依", "小洛", "洛殿",
            "luotianyi", "luo tianyi", "tianyi", "luo_tianyi"
    };

    private static BufferedImage EGG_MISAKA_IMG, EGG_HONOKA_IMG, EGG_MIKU_IMG, EGG_TIANYI_IMG;

    private RoadNamePainter() {
    }

    /**
     * @param dir 0=北(上) 1=东(右) 2=南(下) 3=西(左)，与本杆 {@code getFacing()} 一致
     * @param cn  中文路名
     * @param en  拼音/英文路名
     */
    public static BufferedImage paint(Font cnFont, Font enFont, int dir, String cn, String en) {
        return paint(cnFont, enFont, dir, cn, en, null);
    }

    /**
     * @param dirOverride 自定义方向图（海报库里选的图）。优先级：<b>彩蛋 &gt; 自定义图 &gt; 内置箭头</b>。
     *                    为 null 时按方向用内置的 dir_n/s/e/w。
     */
    public static BufferedImage paint(Font cnFont, Font enFont, int dir, String cn, String en,
                                      BufferedImage dirOverride) {
        BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        // ---- 先判定是不是彩蛋：它决定整块牌的配色（彩蛋 = 白底蓝字/蓝框）
        BufferedImage eggImg = eggImage(dir, cn, en);
        // ⚠⚠ 玩家<b>显式选了自定义方向图</b>时不算彩蛋：
        //   彩蛋会改整块牌的配色（白底蓝字），如果只是把图换掉、配色还按彩蛋走，
        //   牌面会变成「白底 + 自定义图」的怪样子。
        //   而且以前的优先级是「彩蛋 > 自定义图」，玩家选了图也会被彩蛋顶掉 ——
        //   表现就是「方向图自定义是坏的」。
        boolean egg = eggImg != null && dirOverride == null;
        java.awt.Color pageColor = egg ? Color.WHITE : BLUE;     // 牌底
        java.awt.Color inkColor = egg ? BLUE : Color.WHITE;      // 文字 / 边框

        // ---- 牌底
        g.setColor(pageColor);
        g.fillRect(0, 0, W, H);

        // ---- 方向图：先看彩蛋（北/东命中角色名就换成角色图），否则用对应方向的箭头图
        float borderW = H * BORDER_RATIO;
        int dy0 = Math.round(H * DIR_Y0), dy1 = Math.round(H * DIR_Y1);
        int inner = Math.round(borderW * 2f);              // 边框内缘
        int gap = Math.round(W * SIDE_GAP);                // 左右一致的留白
        int dx0 = inner + gap;

        BufferedImage dirImg;
        if (dirOverride != null) {
            dirImg = dirOverride;               // 1) 玩家自选 —— 显式选择永远最高优先
        } else if (eggImg != null) {
            dirImg = eggImg;                    // 2) 彩蛋
        } else {
            dirImg = dirImage(dir);             // 3) 内置箭头
        }

        int dw = 0;
        if (dirImg != null) {
            int dx, dy, dh;
            if (egg) {
                // 彩蛋角色图。
                // ⚠ 以前是 dh=95% 牌高、dx=0、dy=H-dh —— 左下角直接<b>贴死牌边</b>，
                //   角色顶到边框、细节也糊。用户要求「不顶边、只看得清上半身」。
                //   现在：高度收到 78%，四周各留 6% 牌高/牌宽 的边；宽度仍按原图比例推，不拉伸。
                dh = Math.round(H * EGG_H_RATIO);
                int rawW = Math.max(1, Math.round(dh * dirImg.getWidth() / (float) dirImg.getHeight()));
                // ⚠ 宽度上限：只对「比例过宽」的图生效。
                //   初音 0.97 比例 -> rawW≈0.76H < 上限 0.85H，完全不变；
                //   洛天依裁半身后 1.48 比例 -> rawW≈1.15H 被截到 0.85H，
                //   否则角色区太宽会把路名起点挤右、字看着被压小。
                dw = Math.min(rawW, Math.round(H * EGG_MAX_W_RATIO));
                dx = Math.round(H * EGG_MARGIN_RATIO);
                dy = H - dh - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
                if (dw < rawW) {
                    // 被截过的图要等比缩放并居中，不能拉伸变形
                    float sc = Math.min(dw / (float) dirImg.getWidth(), dh / (float) dirImg.getHeight());
                    int iw = Math.max(1, Math.round(dirImg.getWidth() * sc));
                    int ih = Math.max(1, Math.round(dirImg.getHeight() * sc));
                    int ix = dx + (dw - iw) / 2;
                    int iy = H - ih - Math.round(H * EGG_MARGIN_RATIO * 0.6f);
                    g.drawImage(dirImg, ix, iy, iw, ih, null);
                    // ★ 文字压在图上：布局锚点固定，不再受图片实际宽度影响。
                    //   tx = dx0 + dw + gap 会因此变成定值，字区宽窄恒定。
                    //   ⚠ 只有「被宽度上限截断」的图会走到这里（洛天依这类横构图）；
                    //     初音 rawW 没到上限，走原路径，一个像素都没动。
                    dx0 = Math.round(W * EGG_TEXT_X) - dw - gap;
                    if (dx0 < 0) dx0 = 0;
                    // 下面的通用 drawImage 不要再画一遍
                    dirImg = null;
                }
            } else {
                dx = dx0;
                dy = dy0;
                dh = dy1 - dy0;
                dw = Math.max(1, Math.round(dh * dirImg.getWidth() / (float) dirImg.getHeight()));
            }
            g.drawImage(dirImg, dx, dy, dw, dh, null);
            dx0 = dx;
        }

        // ---- 右侧路名：起点 = 方向图右边 + 同样的留白
        int tx = dx0 + dw + gap;
        int tx1 = Math.round(W * SAFE_RIGHT);
        String cnTxt = cn == null ? "" : cn.trim();
        String enTxt = en == null ? "" : en.trim();

        if (tx1 - tx > 40) {
            // 文字颜色跟随配色（彩蛋白底时是蓝字）
            g.setColor(inkColor);
            if (!cnTxt.isEmpty() && !enTxt.isEmpty()) {
                drawLineFit(g, cnFont, cnTxt, tx, tx1, Math.round(H * 0.54f), H * 0.42f, true, true);
                drawLineFit(g, enFont, enTxt, tx, tx1, Math.round(H * 0.80f), H * 0.22f, false, true);
            } else if (!cnTxt.isEmpty()) {
                drawLineFit(g, cnFont, cnTxt, tx, tx1,
                        Math.round(H * 0.52f + H * 0.20f), H * 0.50f, true, true);
            } else if (!enTxt.isEmpty()) {
                drawLineFit(g, enFont, enTxt, tx, tx1,
                        Math.round(H * 0.52f + H * 0.12f), H * 0.34f, false, true);
            }
        }

        // ---- 边框：线外缘距牌边一个线宽（和底图 big_base.png 一致），画在最上层
        //      颜色跟随配色（彩蛋白底 → 蓝框）
        float radius = H * RADIUS_RATIO;
        float off = borderW * 1.5f;
        g.setColor(inkColor);
        g.setStroke(new BasicStroke(borderW));
        g.drawRoundRect(Math.round(off), Math.round(off),
                Math.round(W - off * 2), Math.round(H - off * 2),
                Math.round(radius * 2), Math.round(radius * 2));

        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- 彩蛋查找

    /**
     * 彩蛋：路名命中某个角色时，把<b>北向和东向</b>的方向图换成该角色。
     * <p>
     * 只在北(0)/东(1)方向生效，南/西保持正常箭头。
     */
    private static BufferedImage eggImage(int dir, String cn, String en) {
        // ⚠ 只在「箭头朝北(0) / 朝东(1)」时出彩蛋，这个限制必须保留：
        //   彩蛋是<b>替换方向箭头图</b>（角色图占据 dirImg 那格），
        //   四个方向都换掉就没有箭头了，牌面分不出朝哪边。
        if (dir != 0 && dir != 1) return null;
        String hay = ((cn == null ? "" : cn) + " " + (en == null ? "" : en))
                .toLowerCase(Locale.ROOT);
        if (hay.isBlank()) return null;
        if (containsAny(hay, EGG_MISAKA)) return loadEgg(0);
        if (containsAny(hay, EGG_HONOKA)) return loadEgg(1);
        if (containsAny(hay, EGG_MIKU)) return loadEgg(2);
        if (containsAny(hay, EGG_TIANYI)) return loadEgg(3);
        return null;
    }

    private static boolean containsAny(String hay, String[] needles) {
        for (String n : needles) {
            if (n != null && !n.isEmpty() && hay.contains(n.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private static synchronized BufferedImage loadEgg(int which) {
        if (which == 0) {
            if (EGG_MISAKA_IMG == null) EGG_MISAKA_IMG = readRes("egg_misaka");
            return EGG_MISAKA_IMG;
        }
        if (which == 2) {
            if (EGG_MIKU_IMG == null) EGG_MIKU_IMG = readRes("egg_miku");
            return EGG_MIKU_IMG;
        }
        if (which == 3) {
            if (EGG_TIANYI_IMG == null) EGG_TIANYI_IMG = readRes("egg_tianyi");
            return EGG_TIANYI_IMG;
        }
        if (EGG_HONOKA_IMG == null) EGG_HONOKA_IMG = readRes("egg_honoka");
        return EGG_HONOKA_IMG;
    }

    private static BufferedImage readRes(String name) {
        try (InputStream in = RoadNamePainter.class
                .getResourceAsStream("/assets/lupai/textures/sign/" + name + ".png")) {
            return in == null ? null : ImageIO.read(in);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 读某个方向的成品图（0=北 1=东 2=南 3=西），只加载一次 */
    private static synchronized BufferedImage dirImage(int dir) {
        int d = dir & 3;
        BufferedImage img = DIR_IMG[d];
        if (img != null) return img;
        String name = switch (d) {
            case 1 -> "dir_e";
            case 2 -> "dir_s";
            case 3 -> "dir_w";
            default -> "dir_n";
        };
        img = readRes(name);
        DIR_IMG[d] = img;
        return img;
    }

    // ---------------------------------------------------------------- 排版

    /**
     * 在 [x0, x1) 安全区内画一行字，目标是尽量把这一行撑满。
     *
     * @param allowTracking 是否允许「拉开字距」撑满。<b>中文 true，英文 false</b>
     *                      —— 英文字母被摊开会变成 "H u a n g"，很难看，所以只压缩。
     * @param center        是否在安全区内水平居中
     */
    private static void drawLineFit(Graphics2D g, Font base, String text,
                                    int x0, int x1, int baselineY, float startSize,
                                    boolean allowTracking, boolean center) {
        if (text == null || text.isEmpty() || x1 <= x0) return;
        int n = text.length();
        double avail = x1 - x0;

        // 1) 字号固定，永远不缩字号 —— 放不下只压字宽
        float size = Math.max(8f, startSize);
        double natural = lineWidth(g, base, text, size, 0);

        // 2) 还有余量 → 拉开字距（只有中文允许）
        double tracking = 0;
        if (allowTracking && natural < avail && n > 1) {
            tracking = Math.min(size * MAX_TRACKING, (avail - natural) / (n - 1.0));
        }

        // 3) 仍然放不下 → 横向压缩字宽
        double total = natural + tracking * (n - 1);
        double xScale = 1.0;
        if (total > avail && total > 0) {
            xScale = Math.max(MIN_XSCALE, avail / total);
        }

        // 4) 逐字画
        Font f = base.deriveFont(size);
        FontMetrics fm = g.getFontMetrics(f);
        double drawW = total * xScale;
        double startX = center ? x0 + (avail - drawW) / 2.0 : x0;
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setFont(f);
        // 用调用方设置的颜色（彩蛋是蓝字，普通是白字）
        g2.setColor(g.getColor());
        g2.translate(startX, baselineY);
        g2.scale(xScale, 1.0);
        double cx = 0;
        for (int i = 0; i < n; i++) {
            String ch = String.valueOf(text.charAt(i));
            g2.drawString(ch, (float) cx, 0);
            cx += fm.stringWidth(ch) + tracking;
        }
        g2.dispose();
    }

    /** 一行字在给定字号、给定字距下的自然宽度 */
    private static double lineWidth(Graphics2D g, Font base, String text,
                                    float size, double tracking) {
        FontMetrics fm = g.getFontMetrics(base.deriveFont(size));
        double w = 0;
        for (int i = 0; i < text.length(); i++) {
            w += fm.stringWidth(String.valueOf(text.charAt(i))) + tracking;
        }
        return w;
    }
}
