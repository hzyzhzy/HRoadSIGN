# -*- coding: utf-8 -*-
"""信息屏：屏幕宽度比例 55% -> 65%；动画改成 上滑/左滑 + PPT 风格动画。"""
import io

# ---------------- BE 动画枚举 ----------------
P = r'src\main\java\com\hzy\lupai\block\HighwayInfoScreenBlockEntity.java'
s = io.open(P, encoding='utf-8').read()
start = s.index('    /** 翻页动画 */')
end = s.index('    /** 灯珠颜色')
new_enum = '''    /** 翻页动画（上滑/左滑 + PPT 风格：淡入/浮入/擦除/缩放/飞入/脉冲） */
    public static final int ANIM_NONE = 0;
    public static final int ANIM_SLIDE = 1;        // 上滑
    public static final int ANIM_SLIDE_LEFT = 2;   // 左滑
    public static final int ANIM_FADE = 3;         // 淡入
    public static final int ANIM_FLOAT = 4;        // 浮入
    public static final int ANIM_WIPE = 5;         // 擦除
    public static final int ANIM_ZOOM = 6;         // 缩放
    public static final int ANIM_FLY = 7;          // 飞入
    public static final int ANIM_PULSE = 8;        // 脉冲
    public static final String[] ANIM_NAMES = {
            "无动画", "上滑", "左滑", "淡入", "浮入", "擦除", "缩放", "飞入", "脉冲"};

'''
s = s[:start] + new_enum + s[end:]
io.open(P, 'w', encoding='utf-8').write(s)
print('BE 动画枚举已改')

# ---------------- Renderer ----------------
P2 = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s2 = io.open(P2, encoding='utf-8').read()

# ---- 1) render(): 屏幕缩放 65%，处理所有长度 ----
old = '''        // 用户精修过的 bbmodel（info_screen_user.json），默认长度 9
        float f = (len + 0.9f) / 9.9f;
        float dx = Math.max(0f, len - 9f);
        boolean longer = len > 9;

        float[] bezel = null;
        for (BakedElem e : BAKED) {
            if ("screen_bezel".equals(e.name)) { bezel = boundsOf(e); break; }
        }

        for (BakedElem e : BAKED) {
            String nm = e.name;
            float[] b = boundsOf(e);
            float cx = (b[0] + b[3]) * 0.5f;

            if (longer) {'''
new = '''        // 用户精修过的 bbmodel（info_screen_user.json），默认长度 9
        float f = (len + 0.9f) / 9.9f;
        float dx = Math.max(0f, len - 9f);
        boolean longer = len > 9;

        // 屏幕宽度占比 65%（原 55%）：以基准屏幕中心 -4.95 为轴缩放，并移到当前两主杆中点
        final float SCR_C0 = -4.95f;
        float scrScale = 0.65f * len / 4.95f;
        float scrShift = -(len + 0.9f) * 0.5f - SCR_C0 * scrScale;

        float[] bezel = null;
        for (BakedElem e : BAKED) {
            if ("screen_bezel".equals(e.name)) { bezel = boundsOf(e); break; }
        }

        for (BakedElem e : BAKED) {
            String nm = e.name;
            float[] b = boundsOf(e);
            float cx = (b[0] + b[3]) * 0.5f;

            if (nm.startsWith("screen_")) {                 // 屏幕组合：65% 占比，居中
                drawElem(p, buf, e, scrShift, scrScale, light);
                continue;
            }

            if (longer) {'''
assert old in s2, 'render 头部锚点未匹配'
s2 = s2.replace(old, new, 1)

# 去掉 longer 分支里的 screen 子分支
old = '''                if (nm.startsWith("screen_")) {                 // 屏幕组合：随长度缩放宽度（居中）
                    drawElem(p, buf, e, 0f, f, light);
                    continue;
                }
'''
assert old in s2, 'longer screen 分支未匹配'
s2 = s2.replace(old, '', 1)

# LED 区域按新的屏幕变换
old = '''        if (bezel != null) {
            float x0 = bezel[0] * f + 0.06f * f;
            float x1 = bezel[3] * f - 0.06f * f;
            float y0 = bezel[1] + 0.06f;
            float y1 = bezel[4] - 0.06f;
            float zf = bezel[5] + 0.004f;
            drawLedFace(be, pose, buf, x0, x1, y0, y1, zf, partialTick);
        }'''
new = '''        if (bezel != null) {
            float x0 = (bezel[0] + 0.06f) * scrScale + scrShift;
            float x1 = (bezel[3] - 0.06f) * scrScale + scrShift;
            float y0 = bezel[1] + 0.06f;
            float y1 = bezel[4] - 0.06f;
            float zf = bezel[5] + 0.004f;
            drawLedFace(be, pose, buf, x0, x1, y0, y1, zf, partialTick);
        }'''
assert old in s2, 'LED 区锚点未匹配'
s2 = s2.replace(old, new, 1)

# ---- 2) drawLedFace 全量替换 ----
start = s2.index('    private static void drawLedFace(')
end = s2.index('    /** 画一个 LED 面片')
new_face = '''    private static void drawLedFace(HighwayInfoScreenBlockEntity be, PoseStack pose, MultiBufferSource buf,
                                    float x0, float x1, float y0, float y1, float zf, float partialTick) {
        long gt = be.getLevel() != null ? be.getLevel().getGameTime() : 0L;
        int np = Math.max(1, be.getPages().size());
        int PERIOD = HighwayInfoScreenBlockEntity.PAGE_TICKS;
        int pageIdx = (int) ((gt / PERIOD) % np);
        int phase = (int) (gt % PERIOD);
        int an = be.getAnim();
        float w = x1 - x0, h = y1 - y0;
        float aspect = w / h;

        int DUR = 16;
        float prog = Math.min(1f, (phase + partialTick) / DUR);
        float easeOut = 1f - (float) Math.pow(1f - prog, 3);
        float easeInOut = prog < 0.5f ? 4f * prog * prog * prog : 1f - (float) Math.pow(-2f * prog + 2f, 3) / 2f;

        String cur = be.pageText(pageIdx);
        String prev = be.pageText(pageIdx - 1);
        ResourceLocation texCur = ledTexture(cur, be.getColor(), aspect);
        if (texCur == null) return;
        ResourceLocation texPrev = ledTexture(prev, be.getColor(), aspect);

        pose.pushPose();
        pose.translate(0f, 0f, zf);
        boolean transitioning = phase < DUR;
        float cx = (x0 + x1) * 0.5f, cy = (y0 + y1) * 0.5f;

        switch (an) {
            case HighwayInfoScreenBlockEntity.ANIM_SLIDE -> { // 上滑：旧页往上出、新页从下进，裁在屏幕内
                if (transitioning && texPrev != null) {
                    float off = easeOut * h;
                    ledQuad(pose, buf, texPrev, x0, x1, y0 + off, y1, 0f, off / h, 1f, 1f, 1f);
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1 - (h - off), 0f, 0f, 1f, off / h, 1f);
                } else {
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
                }
            }
            case HighwayInfoScreenBlockEntity.ANIM_SLIDE_LEFT -> { // 左滑
                if (transitioning && texPrev != null) {
                    float off = easeOut * w;
                    ledQuad(pose, buf, texPrev, x0, x1 - off, y0, y1, off / w, 0f, 1f, 1f, 1f);
                    ledQuad(pose, buf, texCur, x1 - off, x1, y0, y1, 0f, 0f, off / w, 1f, 1f);
                } else {
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
                }
            }
            case HighwayInfoScreenBlockEntity.ANIM_FADE -> {   // PPT 淡入：亮度 0 -> 1
                float b = transitioning ? easeOut : 1f;
                ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, b);
            }
            case HighwayInfoScreenBlockEntity.ANIM_FLOAT -> {  // PPT 浮入：由下略升 + 淡入
                float p = transitioning ? easeOut : 1f;
                float off = (1f - p) * h * 0.18f;
                ledQuad(pose, buf, texCur, x0, x1, y0 - off, y1 - off, 0f, 0f, 1f, 1f, 0.15f + 0.85f * p);
            }
            case HighwayInfoScreenBlockEntity.ANIM_WIPE -> {   // PPT 擦除：自左侧展开
                float uMax = transitioning ? Math.max(0.02f, easeInOut) : 1f;
                ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, uMax, 1f, 1f);
            }
            case HighwayInfoScreenBlockEntity.ANIM_ZOOM -> {   // PPT 缩放：由小放大
                float sc = transitioning ? (0.2f + 0.8f * easeOut) : 1f;
                float hw = w * 0.5f * sc, hh = h * 0.5f * sc;
                ledQuad(pose, buf, texCur, cx - hw, cx + hw, cy - hh, cy + hh, 0f, 0f, 1f, 1f, 1f);
            }
            case HighwayInfoScreenBlockEntity.ANIM_FLY -> {    // PPT 飞入：自右侧飞入 + 淡入
                if (transitioning) {
                    float off = (1f - easeOut) * w;
                    ledQuad(pose, buf, texCur, x0 + off, x1 + off, y0, y1, 0f, 0f, 1f, 1f,
                            Math.max(0.15f, easeOut));
                } else {
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
                }
            }
            case HighwayInfoScreenBlockEntity.ANIM_PULSE -> {  // 脉冲：轻微呼吸缩放
                float s = 1f + 0.045f * (float) Math.sin((gt + partialTick) * Math.PI * 2 / 20.0);
                float hw = w * 0.5f * s, hh = h * 0.5f * s;
                ledQuad(pose, buf, texCur, cx - hw, cx + hw, cy - hh, cy + hh, 0f, 0f, 1f, 1f, 1f);
            }
            default -> ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
        }
        pose.popPose();
    }

'''
s2 = s2[:start] + new_face + s2[end:]
io.open(P2, 'w', encoding='utf-8').write(s2)
print('渲染器: 屏幕 65% + 动画重写')
