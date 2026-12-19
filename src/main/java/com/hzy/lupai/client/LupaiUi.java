package com.hzy.lupai.client;

import net.minecraft.client.gui.GuiGraphics;

/** 自绘控件的小工具：圆角矩形、描边、胶囊按钮等（Apple 风格配色：深色卡片 + 蓝色强调）。 */
public final class LupaiUi {
    public static final int CARD = 0xFF2C2C2E;
    public static final int ELEV = 0xFF3A3A3C;
    public static final int ELEV_HOVER = 0xFF48484A;
    public static final int TXT = 0xFFF5F5F7;
    public static final int SUB = 0xFF98989F;
    public static final int BLUE = 0xFF0A84FF;
    public static final int BLUE_HOVER = 0xFF409CFF;
    public static final int RED = 0xFFFF453A;
    public static final int SEP = 0x26FFFFFF;

    private LupaiUi() {
    }

    /** 圆角矩形填充（仅四角逐行、中间整块） */
    public static void rr(GuiGraphics g, int x0, int y0, int x1, int y1, int r, int col) {
        if (x1 <= x0 || y1 <= y0) return;
        if (r <= 0) { g.fill(x0, y0, x1, y1, col); return; }
        int rw = x1 - x0, rh = y1 - y0;
        r = Math.min(r, Math.min(rw, rh) / 2);
        if (r <= 0) { g.fill(x0, y0, x1, y1, col); return; }
        g.fill(x0, y0 + r, x1, y1 - r, col);
        for (int k = 0; k < r; k++) {
            double d = r - k - 0.5;
            int ins = r - (int) Math.round(Math.sqrt(r * r - d * d));
            g.fill(x0 + ins, y0 + k, x1 - ins, y0 + k + 1, col);
            g.fill(x0 + ins, y1 - 1 - k, x1 - ins, y1 - k, col);
        }
    }

    /** 圆角描边（1px）：直边 + 四角逐像素 */
    public static void outline(GuiGraphics g, int x0, int y0, int x1, int y1, int r, int col) {
        if (x1 <= x0 || y1 <= y0) return;
        int rw = x1 - x0, rh = y1 - y0;
        r = Math.min(r, Math.min(rw, rh) / 2);
        if (r <= 0) {
            g.fill(x0, y0, x1, y0 + 1, col); g.fill(x0, y1 - 1, x1, y1, col);
            g.fill(x0, y0, x0 + 1, y1, col); g.fill(x1 - 1, y0, x1, y1, col);
            return;
        }
        g.fill(x0 + r, y0, x1 - r, y0 + 1, col);
        g.fill(x0 + r, y1 - 1, x1 - r, y1, col);
        g.fill(x0, y0 + r, x0 + 1, y1 - r, col);
        g.fill(x1 - 1, y0 + r, x1, y1 - r, col);
        for (int k = 0; k < r; k++) {
            double d = r - k - 0.5;
            int ins = r - (int) Math.round(Math.sqrt(r * r - d * d));
            g.fill(x0 + ins, y0 + k, x0 + ins + 1, y0 + k + 1, col);
            g.fill(x1 - ins - 1, y0 + k, x1 - ins, y0 + k + 1, col);
            g.fill(x0 + ins, y1 - 1 - k, x0 + ins + 1, y1 - k, col);
            g.fill(x1 - ins - 1, y1 - 1 - k, x1 - ins, y1 - k, col);
        }
    }

    public static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** 胶囊按钮：主按钮蓝色、次按钮深灰；enabled=false 变暗。文字由调用方用 font 居中绘制。 */
    public static void pillBg(GuiGraphics g, int x, int y, int w, int h, boolean hover, boolean primary, boolean enabled, boolean danger) {
        int bg;
        if (!enabled) bg = ELEV;
        else if (primary) bg = hover ? BLUE_HOVER : BLUE;
        else if (danger) bg = hover ? 0xFF5A2A2A : ELEV;
        else bg = hover ? ELEV_HOVER : ELEV;
        rr(g, x, y, x + w, y + h, h / 2, bg);
    }
}
