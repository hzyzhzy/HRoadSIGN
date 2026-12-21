package com.hzy.lupai.client;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.LinearGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** 智慧气象屏的动态贴图绘制；只依赖 AWT，便于脱离游戏渲染同一套画面。逻辑尺寸 240×600，纹理 360×900。 */
public final class WeatherPainter {
    private WeatherPainter() {}

    public static final int W = 360;
    public static final int H = 900;
    private static final double LW = 240.0;
    private static final double LH = 600.0;
    private static final int LEFT = 0, CENTER = 1, RIGHT = 2;
    private static final Font[] FONTS = new Font[2];

    public record Model(String state, boolean night, boolean noSky, String time, String dayText, String temp,
                        String cond, String desc, String location, String windName, int deg, String speed,
                        int precip, String tip, String tipStyle, double frac) {}

    private static Font font(double size, boolean bold) {
        if (FONTS[0] == null) {
            String family = Font.SANS_SERIF;
            try {
                Set<String> available = new HashSet<>(Arrays.asList(
                        GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT)));
                for (String name : new String[]{"Microsoft YaHei", "Microsoft YaHei UI", "微软雅黑", "PingFang SC",
                        "Noto Sans CJK SC", "Noto Sans SC", "WenQuanYi Micro Hei", "Segoe UI", "DejaVu Sans"}) {
                    if (available.contains(name)) { family = name; break; }
                }
            } catch (Throwable ignored) {
                // 字体枚举不可用时退回逻辑字体。
            }
            FONTS[0] = new Font(family, Font.PLAIN, 12);
            FONTS[1] = new Font(family, Font.BOLD, 12);
        }
        return FONTS[bold ? 1 : 0].deriveFont((float) size);
    }

    private static Color rgb(int r, int g, int b) { return new Color(r, g, b); }
    private static Color rgba(int r, int g, int b, int a) { return new Color(r, g, b, a); }
    private static Color hex(String h) { return Color.decode(h); }

    private static void txt(Graphics2D g, String s, double x, double y, double size, boolean bold, Color color, int align) {
        Font f = font(size, bold);
        g.setFont(f);
        g.setColor(color);
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(s);
        double tx = align == LEFT ? x : align == CENTER ? x - tw / 2.0 : x - tw;
        double ty = y + (fm.getAscent() - fm.getDescent()) / 2.0;
        g.drawString(s, (float) tx, (float) ty);
    }

    private static void rr(Graphics2D g, double x0, double y0, double x1, double y1, double r, Color fill, Color outline, double width) {
        RoundRectangle2D shape = new RoundRectangle2D.Double(x0, y0, x1 - x0, y1 - y0, r * 2, r * 2);
        if (fill != null) { g.setColor(fill); g.fill(shape); }
        if (outline != null) { g.setColor(outline); g.setStroke(new BasicStroke((float) width)); g.draw(shape); }
    }

    private static void oval(Graphics2D g, double cx, double cy, double rx, double ry, Color fill, Color outline, double width) {
        Ellipse2D shape = new Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2);
        if (fill != null) { g.setColor(fill); g.fill(shape); }
        if (outline != null) { g.setColor(outline); g.setStroke(new BasicStroke((float) width)); g.draw(shape); }
    }

    private static void line(Graphics2D g, double x0, double y0, double x1, double y1, Color color, double width) {
        g.setColor(color);
        g.setStroke(new BasicStroke((float) width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x0, y0, x1, y1));
    }

    private static void poly(Graphics2D g, double[] xs, double[] ys, Color color) {
        Path2D.Double p = new Path2D.Double();
        p.moveTo(xs[0], ys[0]);
        for (int i = 1; i < xs.length; i++) p.lineTo(xs[i], ys[i]);
        p.closePath();
        g.setColor(color);
        g.fill(p);
    }

    private static void sun(Graphics2D g, double cx, double cy, double r) {
        for (double[] gl : new double[][]{{2.0, 14}, {1.6, 24}, {1.28, 38}}) {
            oval(g, cx, cy, r * gl[0], r * gl[0], rgba(255, 203, 96, (int) gl[1]), null, 0);
        }
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6, ca = Math.cos(a), sa = Math.sin(a);
            double x0 = cx + ca * (r + 3.6), y0 = cy + sa * (r + 3.6);
            double x1 = cx + ca * (r + 8.8), y1 = cy + sa * (r + 8.8);
            Color ray = hex("#FFD966");
            line(g, x0, y0, x1, y1, ray, 2.6);
            oval(g, x0, y0, 1.3, 1.3, ray, null, 0);
            oval(g, x1, y1, 1.3, 1.3, ray, null, 0);
        }
        oval(g, cx, cy, r, r, rgb(255, 220, 100), null, 0);
        oval(g, cx - r * 0.115, cy - r * 0.22, r * 0.565, r * 0.54, rgba(255, 236, 155, 110), null, 0);
    }

    private static void crescent(Graphics2D g, double x, double y, double r) {
        Area moon = new Area(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
        double ox = x + r * 0.52, oy = y - r * 0.18, rr = r * 0.86;
        moon.subtract(new Area(new Ellipse2D.Double(ox - rr, oy - rr, rr * 2, rr * 2)));
        g.setColor(hex("#E6F9FF"));
        g.fill(moon);
    }

    private static void cloud(Graphics2D g, double cx, double cy, double sc, String color) {
        double[][] blobs = {{-17, 2.5, 15}, {-1, -5, 20}, {16, 2.5, 15}};
        for (double[] b : blobs) oval(g, cx + b[0] * sc, cy + b[1] * sc, b[2] * sc, b[2] * sc, hex(color), null, 0);
        rr(g, cx - 29 * sc, cy - 2 * sc, cx + 29 * sc, cy + 17.5 * sc, 11 * sc, hex(color), null, 0);
    }

    private static void rain(Graphics2D g, double cx, double cy, double[] xs, double y0, String color, double length, double width) {
        Color c = hex(color);
        for (double x : xs) {
            double x0 = cx + x + 4, y1 = cy + y0;
            line(g, x0, y1, cx + x - 2, y1 + length, c, width);
            oval(g, x0, y1, width / 2, width / 2, c, null, 0);
            oval(g, cx + x - 2, y1 + length, width / 2, width / 2, c, null, 0);
        }
    }

    private static void snowflake(Graphics2D g, double x, double y, double r) {
        Color c = hex("#ECF9FF");
        for (double deg : new double[]{0, 60, 120}) {
            double dx = r * Math.cos(Math.toRadians(deg)), dy = r * Math.sin(Math.toRadians(deg));
            line(g, x - dx, y - dy, x + dx, y + dy, c, 1.7);
            oval(g, x - dx, y - dy, 0.85, 0.85, c, null, 0);
            oval(g, x + dx, y + dy, 0.85, 0.85, c, null, 0);
        }
        oval(g, x, y, 1.4, 1.4, c, null, 0);
    }

    private static void bolt(Graphics2D g, double cx, double cy, double sc) {
        double[][] pts = {{0, 0}, {15, 0}, {4, 17}, {13, 17}, {-8, 37}, {-1, 22}, {-11, 22}};
        double[] xs = new double[pts.length], ys = new double[pts.length];
        double[] sx = new double[pts.length], sy = new double[pts.length];
        for (int i = 0; i < pts.length; i++) {
            xs[i] = cx + pts[i][0] * sc; ys[i] = cy + pts[i][1] * sc;
            sx[i] = xs[i] + 2.2; sy[i] = ys[i] + 2.2;
        }
        poly(g, sx, sy, rgba(255, 180, 70, 90));
        poly(g, xs, ys, hex("#FFD45E"));
    }

    private static void starfield(Graphics2D g, double[][] stars) {
        for (double[] s : stars) {
            int a = (int) s[3];
            oval(g, s[0], s[1], s[2] * 2.6, s[2] * 2.6, rgba(160, 210, 255, Math.round(a * 0.14f)), null, 0);
            oval(g, s[0], s[1], s[2], s[2], rgba(230, 245, 255, a), null, 0);
        }
    }

    private static void compass(Graphics2D g, double cx, double cy, double R, int deg) {
        oval(g, cx, cy, R, R, rgba(13, 50, 74, 205), rgba(148, 219, 239, 125), 1.2);
        oval(g, cx, cy, R - 5, R - 5, null, rgba(148, 219, 239, 48), 0.8);
        for (int a = 0; a < 360; a += 30) {
            if (a % 90 == 0) continue;
            double rad = Math.toRadians(a);
            line(g, cx + Math.sin(rad) * (R - 3), cy - Math.cos(rad) * (R - 3),
                    cx + Math.sin(rad) * (R - 1.2), cy - Math.cos(rad) * (R - 1.2), rgba(170, 220, 240, 95), 1.3);
        }
        txt(g, "N", cx, cy - R + 9, 7.4, true, hex("#FFD968"), CENTER);
        txt(g, "E", cx + R - 9, cy, 7.4, true, hex("#B9DCEB"), CENTER);
        txt(g, "S", cx, cy + R - 9, 7.4, true, hex("#B9DCEB"), CENTER);
        txt(g, "W", cx - R + 9, cy, 7.4, true, hex("#B9DCEB"), CENTER);
        double rad = Math.toRadians(deg);
        double dx = Math.sin(rad), dy = -Math.cos(rad);
        double nx = -dy, ny = dx;
        line(g, cx - 8 * dx, cy - 8 * dy, cx + 14 * dx, cy + 14 * dy, rgba(110, 200, 222, 190), 1.9);
        double tipX = cx + 17.5 * dx, tipY = cy + 17.5 * dy;
        double bx = cx + 9 * dx, by = cy + 9 * dy;
        poly(g, new double[]{tipX, bx + 3.3 * nx, bx - 3.3 * nx},
                new double[]{tipY, by + 3.3 * ny, by - 3.3 * ny}, hex("#FFD968"));
        line(g, cx - 6.5 * dx, cy - 6.5 * dy, cx - 2 * dx, cy - 2 * dy, hex("#77D696"), 1.6);
        oval(g, cx, cy, 2.7, 2.7, rgba(10, 35, 54, 255), rgba(222, 244, 252, 220), 0.9);
    }

    private static double[] rgbTriple(String h) {
        Color c = hex(h);
        return new double[]{c.getRed(), c.getGreen(), c.getBlue()};
    }

    /** 返回 [顶色, 底色, 光晕色, 光晕半径倍率, 光晕强度, 是否撒星点]。 */
    private static Object[] palette(Model m) {
        String state = m.night() && m.state().equals("dry") ? "night" : m.state();
        if (state.equals("none")) return new Object[]{rgb(16, 20, 32), rgb(36, 42, 58), rgb(110, 110, 160), 1.0, 0.16, false};
        if (m.night()) {
            if (m.state().equals("rain")) return new Object[]{rgb(7, 21, 40), rgb(23, 57, 84), rgb(78, 132, 174), 1.05, 0.18, true};
            if (m.state().equals("storm")) return new Object[]{rgb(9, 19, 40), rgb(31, 46, 86), rgb(105, 105, 185), 1.05, 0.20, true};
            if (m.state().equals("sun")) return new Object[]{rgb(6, 17, 40), rgb(20, 44, 86), rgb(90, 140, 210), 1.05, 0.20, true};
            return new Object[]{rgb(6, 18, 42), rgb(25, 53, 97), rgb(92, 148, 220), 1.05, 0.22, true};
        }
        if (state.equals("sun") || state.equals("dry")) return new Object[]{rgb(8, 32, 54), rgb(20, 92, 109), rgb(70, 180, 205), 1.0, 0.23, false};
        if (state.equals("rain")) return new Object[]{rgb(8, 27, 47), rgb(30, 76, 103), rgb(85, 155, 192), 1.05, 0.20, false};
        if (state.equals("storm")) return new Object[]{rgb(9, 19, 40), rgb(31, 46, 86), rgb(105, 105, 185), 1.05, 0.20, false};
        if (state.equals("snow")) return new Object[]{rgb(10, 29, 50), rgb(38, 84, 114), rgb(130, 185, 225), 1.0, 0.20, false};
        return new Object[]{rgb(8, 32, 54), rgb(20, 92, 109), rgb(70, 180, 205), 1.0, 0.23, false};
    }

    private static void tipColors(String style, Color[] fillOutlineDot) {
        switch (style) {
            case "rain": fillOutlineDot[0] = rgba(30, 90, 130, 180); fillOutlineDot[1] = rgba(120, 208, 247, 92); fillOutlineDot[2] = hex("#72E2FF"); break;
            case "warn": fillOutlineDot[0] = rgba(122, 77, 30, 185); fillOutlineDot[1] = rgba(255, 190, 91, 125); fillOutlineDot[2] = hex("#FFC45C"); break;
            case "snow": fillOutlineDot[0] = rgba(35, 80, 127, 185); fillOutlineDot[1] = rgba(164, 222, 255, 105); fillOutlineDot[2] = hex("#C5EBFF"); break;
            case "dry": fillOutlineDot[0] = rgba(112, 77, 34, 185); fillOutlineDot[1] = rgba(255, 202, 120, 112); fillOutlineDot[2] = hex("#FFD280"); break;
            case "none": fillOutlineDot[0] = rgba(55, 70, 95, 185); fillOutlineDot[1] = rgba(164, 189, 212, 96); fillOutlineDot[2] = hex("#D7E5F2"); break;
            default: fillOutlineDot[0] = rgba(31, 110, 112, 165); fillOutlineDot[1] = rgba(127, 234, 216, 92); fillOutlineDot[2] = hex("#7FFFE0"); break;
        }
    }

    public static BufferedImage paint(Model m) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.scale(W / LW, H / LH);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            Object[] pal = palette(m);
            Color top = (Color) pal[0], bottom = (Color) pal[1], glow = (Color) pal[2];
            double radius = (double) pal[3] * LW, strength = (double) pal[4];
            boolean stars = (boolean) pal[5];

            g.setPaint(new GradientPaint(0, 0, top, 0, (float) LH, bottom));
            g.fill(new Rectangle2D.Double(0, 0, LW, LH));
            g.setPaint(new RadialGradientPaint(new Point2D.Float((float) (0.2 * LW), 0f), (float) radius,
                    new float[]{0f, 1f}, new Color[]{new Color(glow.getRed(), glow.getGreen(), glow.getBlue(),
                    (int) Math.round(strength * 255)), new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), 0)}));
            g.fill(new Rectangle2D.Double(0, 0, LW, LH));

            if (stars || m.state().equals("storm")) {
                starfield(g, new double[][]{{36, 58, 0.8, 150}, {194, 55, 0.7, 120}, {168, 68, 0.6, 100}, {57, 86, 0.6, 100},
                        {210, 92, 0.8, 130}, {122, 62, 0.5, 90}, {90, 56, 0.6, 95}, {24, 107, 0.55, 85}});
            }

            // 顶栏
            txt(g, "智慧气象", 18, 24, 16.2, true, hex("#F4FAFF"), LEFT);
            oval(g, 180, 24, 2.3, 2.3, rgba(123, 248, 220, 235), null, 0);
            txt(g, "实时观测", 222, 24, 9.6, false, hex("#8FF1DF"), RIGHT);
            line(g, 18, 43, 222, 43, rgba(205, 235, 248, 46), 0.8);

            // 首要新增：大号世界时钟
            txt(g, m.time(), 18, 75, 37.5, true, hex("#F7FBFF"), LEFT);
            txt(g, m.dayText(), 19, 101, 10.6, false, hex("#A6D3E6"), LEFT);
            txt(g, m.temp(), 221, 79, 28, true, hex("#FFD86E"), RIGHT);
            // 路名可能较长：优先缩小字号，仍放不下再末尾省略，避免压到左侧时钟。
            String location = m.location() == null ? "" : m.location();
            double locSize = 10.4;
            int locWidth = g.getFontMetrics(font(locSize, false)).stringWidth(location);
            if (locWidth > 104) {
                locSize = Math.max(7.4, locSize * 104.0 / locWidth);
                locWidth = g.getFontMetrics(font(locSize, false)).stringWidth(location);
                while (locWidth > 104 && location.length() > 1) {
                    location = location.substring(0, location.length() - 1);
                    locWidth = g.getFontMetrics(font(locSize, false)).stringWidth(location + "…");
                }
                if (!location.equals(m.location())) location = location + "…";
            }
            txt(g, location, 222, 103, locSize, false, hex("#C9E6F2"), RIGHT);

            // 当前天气卡
            rr(g, 14, 120, 226, 278, 12, rgba(5, 21, 37, 132), rgba(180, 226, 245, 44), 0.9);
            String state = m.state();
            boolean clearNight = m.night() && (state.equals("sun") || state.equals("night") || state.equals("dry"));
            if (state.equals("rain")) {
                cloud(g, 64, 183, 0.92, "#DAECF7");
                rain(g, 64, 216, new double[]{-19, -6, 7, 20}, 0, "#6ADFFF", 11, 2.5);
            } else if (state.equals("storm")) {
                cloud(g, 64, 178, 0.92, "#B9D3E8");
                rain(g, 64, 208, new double[]{-22, 22}, 0, "#6ADFFF", 11, 2.5);
                bolt(g, 61, 197, 0.95);
            } else if (state.equals("snow")) {
                cloud(g, 68, 187, 0.92, "#CFDCEF");
                snowflake(g, 48, 222, 4.5);
                snowflake(g, 68, 227, 5.0);
                snowflake(g, 88, 221, 4.2);
            } else if (state.equals("none")) {
                oval(g, 64, 195, 23, 23, rgba(160, 185, 210, 32), rgba(180, 205, 225, 190), 2.2);
                line(g, 50, 209, 78, 181, rgba(190, 212, 230, 220), 2.6);
            } else if (clearNight) {
                crescent(g, 62, 194, 26);
                starfield(g, new double[][]{{38, 168, 1.1, 225}, {93, 174, 1.3, 210}, {86, 218, 1.0, 200}, {41, 219, 0.8, 160}});
            } else {
                sun(g, 64, 195, 23);
            }
            txt(g, "当 前 天 气", 204, 150, 9.4, false, hex("#8DCEE4"), RIGHT);
            String condColor = state.equals("sun") || state.equals("dry") ? "#FFE38A"
                    : state.equals("storm") ? "#FFE08A" : state.equals("night") ? "#E6F9FF"
                    : state.equals("none") ? "#D7E5F2" : "#F4FBFF";
            double condSize = m.cond().length() <= 1 ? 40 : "无天空".equals(m.cond()) ? 26 : 34;
            txt(g, m.cond(), 205, 188, condSize, true, hex(condColor), RIGHT);
            txt(g, m.desc(), 205, 225, 10.8, false, hex("#B4DBEA"), RIGHT);

            // 风向与风速卡
            rr(g, 14, 288, 226, 386, 12, rgba(5, 21, 37, 132), rgba(180, 226, 245, 44), 0.9);
            compass(g, 57, 337, 30.5, m.deg());
            txt(g, "风向 · 风速", 101, 312, 9.6, false, hex("#8DCEE4"), LEFT);
            txt(g, String.format(Locale.ROOT, "%s %03d°", m.windName(), m.deg()), 101, 341, 16.6, true, hex("#F5FAFF"), LEFT);
            txt(g, m.speed(), 101, 365, 10.4, false, hex("#83E7D9"), LEFT);

            // 降水强度
            txt(g, "降水强度", 18, 412, 10.6, false, hex("#A7D4E7"), LEFT);
            txt(g, m.precip() + "%", 222, 412, 11.0, true, hex("#F4FAFF"), RIGHT);
            String barColor = state.equals("rain") ? "#67DEFF" : state.equals("storm") ? "#FFD15E"
                    : state.equals("snow") ? "#E2F4FF" : "#77EADB";
            rr(g, 18, 427, 222, 433, 3, rgba(255, 255, 255, 32), null, 0);
            if (m.precip() > 0) {
                double x1 = 18 + 204 * Math.min(100, m.precip()) / 100.0;
                rr(g, 18, 427, Math.max(21, x1), 433, 3, hex(barColor), null, 0);
            }

            // 日出日落与昼夜条
            rr(g, 14, 456, 226, 526, 12, rgba(5, 21, 37, 132), rgba(180, 226, 245, 44), 0.9);
            if (m.noSky()) {
                txt(g, "当前维度无天空观测", 120, 490, 11.2, false, hex("#B4DBEA"), CENTER);
            } else {
                oval(g, 28, 473, 3.9, 3.9, rgba(255, 212, 96, 70), null, 0);
                oval(g, 28, 473, 2.4, 2.4, hex("#FFD866"), null, 0);
                txt(g, "日出 06:00", 37, 473, 10.2, false, hex("#D3EBF6"), LEFT);
                txt(g, "日落 18:00", 203, 473, 10.2, false, hex("#D3EBF6"), RIGHT);
                oval(g, 212, 473, 2.2, 2.2, hex("#FFAB76"), null, 0);
                Shape oldClip = g.getClip();
                RoundRectangle2D strip = new RoundRectangle2D.Double(28, 499, 184, 5, 5, 5);
                g.setClip(strip);
                g.setPaint(new LinearGradientPaint(new Point2D.Float(28, 0), new Point2D.Float(212, 0),
                        new float[]{0f, 0.22f, 0.50f, 0.66f, 0.82f, 0.93f, 1f},
                        new Color[]{rgb(38, 70, 110), rgb(60, 126, 170), rgb(145, 216, 232), rgb(255, 214, 104),
                                rgb(255, 153, 100), rgb(80, 78, 142), rgb(36, 54, 104)}));
                g.fill(new Rectangle2D.Double(28, 499, 184, 5));
                g.setClip(oldClip);
                double xp = 28 + 184 * Math.max(0, Math.min(1, m.frac()));
                oval(g, xp, 501.5, 6.2, 6.2, rgba(255, 255, 255, 35), null, 0);
                oval(g, xp, 501.5, 3.4, 3.4, rgba(255, 255, 255, 240), null, 0);
                oval(g, xp, 501.5, 1.5, 1.5, rgb(255, 222, 130), null, 0);
            }

            // 天气提示条
            Color[] tc = new Color[3];
            tipColors(m.tipStyle(), tc);
            rr(g, 14, 536, 226, 576, 9, tc[0], tc[1], 0.9);
            oval(g, 28, 556, 3.1, 3.1, tc[2], null, 0);
            txt(g, m.tip(), 38, 556, 11.2, true, hex("#F8FCFF"), LEFT);

        } finally {
            g.dispose();
        }
        return img;
    }
}
