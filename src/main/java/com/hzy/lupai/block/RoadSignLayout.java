package com.hzy.lupai.block;

/**
 * 道路标牌上下双槽的纯几何布局：独立于渲染，服务端与离线测试共用。
 * 自然状态下上槽中心 2.9375、下槽中心 1.75；仅当两块牌相交时把上槽上移，
 * 上移后的整块牌底边至少离地 3 格，下槽保持原位。
 */
public final class RoadSignLayout {
    public static final int RECT_SHAPE = 4;
    public static final float LEGACY_SIZE = 1.125f;
    public static final float[] NOMINAL_Y = {2.9375f, 1.75f};
    public static final float MIN_MOVED_BOTTOM = 3.0f;
    /** 超高下槽矩形自然高度会让牌底穿进地面，先保证离地再参与双牌遮挡计算。 */
    public static final float GROUND_CLEARANCE = 0.15f;
    public static final float MIN_GAP = 0.05f;
    public static final float BASE_POLE_TOP = 3.2062f;
    public static final float POLE_CAP_MARGIN = 0.08f;
    public static final float MIN_WIDTH = 0.5f, MAX_WIDTH = 8.0f;
    public static final float MIN_HEIGHT = 0.5f, MAX_HEIGHT = 8.0f;
    public static final float DEFAULT_WIDTH = 1.6f, DEFAULT_HEIGHT = 0.9f;
    public static final float RAIL_TOP_FRACTION = 0.17f;
    public static final float RAIL_BOTTOM_FRACTION = -0.22f;

    private RoadSignLayout() {}

    public static float clampWidth(float v) {
        return Float.isFinite(v) ? Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, v)) : DEFAULT_WIDTH;
    }

    public static float clampHeight(float v) {
        return Float.isFinite(v) ? Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, v)) : DEFAULT_HEIGHT;
    }

    public static final class Slot {
        public final int index;
        public final boolean enabled;
        public final boolean rect;
        public final boolean moved;
        public final int shape;
        public final int icon;
        public final float cx, cy, w, h;

        Slot(int index, boolean enabled, boolean moved, int shape, int icon, float cx, float cy, float w, float h) {
            this.index = index;
            this.enabled = enabled;
            this.shape = shape;
            this.icon = icon;
            this.cx = cx;
            this.cy = cy;
            this.w = w;
            this.h = h;
            this.rect = shape == RECT_SHAPE;
            this.moved = moved;
        }

        public float left() { return cx - w * 0.5f; }
        public float right() { return cx + w * 0.5f; }
        public float bottom() { return cy - h * 0.5f; }
        public float top() { return cy + h * 0.5f; }
        public float aspect() { return w / h; }
        public float railTopY() { return cy + h * RAIL_TOP_FRACTION; }
        public float railBottomY() { return cy + h * RAIL_BOTTOM_FRACTION; }
    }

    public static final class Layout {
        public final Slot top, bottom;
        public final float poleTop;
        public final boolean dynamic;

        Layout(Slot top, Slot bottom, float poleTop, boolean dynamic) {
            this.top = top;
            this.bottom = bottom;
            this.poleTop = poleTop;
            this.dynamic = dynamic;
        }

        public Slot get(int slot) { return slot == 1 ? bottom : top; }
        public boolean moved() { return top.moved; }
    }

    public static Layout compute(boolean[] enabled, int[] shape, int[] icon, float[] widths, float[] heights) {
        float[] w = new float[2], h = new float[2];
        for (int s = 0; s < 2; s++) {
            boolean rect = shape[s] == RECT_SHAPE;
            w[s] = rect ? clampWidth(widths[s]) : LEGACY_SIZE;
            h[s] = rect ? clampHeight(heights[s]) : LEGACY_SIZE;
        }
        // 高度达到 4 格的大矩形牌整体牌位上抬 1 格，再按离地与上下避让计算。
        float yBot = Math.max(NOMINAL_Y[1] + (h[1] >= 4.0f - 1e-4f ? 1.0f : 0f), GROUND_CLEARANCE + h[1] * 0.5f);
        float yTop = NOMINAL_Y[0] + (h[0] >= 4.0f - 1e-4f ? 1.0f : 0f);
        boolean moved = false;
        boolean dynamic = shape[0] == RECT_SHAPE && enabled[0] || shape[1] == RECT_SHAPE && enabled[1];
        if (enabled[0] && enabled[1]) {
            float topOfLower = yBot + h[1] * 0.5f;
            float bottomOfUpper = yTop - h[0] * 0.5f;
            if (bottomOfUpper < topOfLower + MIN_GAP - 1e-6f) {
                // 上槽避开下槽顶部，同时整块牌的最低点不得低于 MIN_MOVED_BOTTOM。
                float target = Math.max(topOfLower + MIN_GAP + h[0] * 0.5f,
                        MIN_MOVED_BOTTOM + h[0] * 0.5f);
                moved = target > yTop + 1e-5f;
                yTop = Math.max(yTop, target);
            }
        }
        Slot top = new Slot(0, enabled[0], moved, shape[0], icon[0], 0f, yTop, w[0], h[0]);
        Slot bottom = new Slot(1, enabled[1], false, shape[1], icon[1], 0f, yBot, w[1], h[1]);
        float poleTop = BASE_POLE_TOP;
        for (Slot p : new Slot[]{top, bottom}) {
            if (!p.enabled) continue;
            if (p.rect || p.moved) poleTop = Math.max(poleTop, p.top() + POLE_CAP_MARGIN);
        }
        return new Layout(top, bottom, poleTop, dynamic || moved);
    }
}
