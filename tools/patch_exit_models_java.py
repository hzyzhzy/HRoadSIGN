# -*- coding: utf-8 -*-
"""把出口小牌改成：独立的牌面（牌顶上方）+ 竖杆延伸 + 扣件（不再画在牌面内）。"""
import io

# ================= SignDataProvider =================
P = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s = io.open(P, encoding='utf-8').read()

# 1) posterTexture：去掉画在小牌内（恢复原样）
old = '''        // 出口编号小牌（每侧独立）：编号/位置也进缓存 key，改了要重画
        final String exitCode = side == 1 ? be.getExitCode2() : be.getExitCode();
        final int exitCorner = side == 1 ? be.getExitCorner2() : be.getExitCorner();
        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch
                + "|x" + exitCorner + "|" + exitCode;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> {
            BufferedImage img = PosterLibrary.fitToCanvas(entry.index, cw, ch);
            if (img != null && exitCode != null && !exitCode.trim().isEmpty()) {
                paintExitBadge(img, exitCode.trim(), exitCorner);
            }
            return img;
        });'''
new = '''        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> PosterLibrary.fitToCanvas(entry.index, cw, ch));'''
assert old in s, 'posterTexture 块未匹配'
s = s.replace(old, new, 1)

# 2) paintExitBadge 块 → exitBadgeTexture
i = s.index('/** 安全区（相对小牌底图整幅')
j = s.index('    /**\n     * 把出口编号画进安全区')
new_block = '''/** 安全区（相对小牌底图整幅，来自用户给的安全区示意图红框） */
    private static final float EXIT_SAFE_X0 = 0.464f;
    private static final float EXIT_SAFE_X1 = 0.870f;
    private static final float EXIT_SAFE_Y0 = 0.229f;
    private static final float EXIT_SAFE_Y1 = 0.774f;

    /**
     * 出口编号小牌的贴图（1024x512）：预制底图 + 编号数字（按安全区规则：字高顶满、超宽只压宽）。
     * 编号为空 → 返回 null（该侧不显示小牌）。
     */
    public static BufferedImage exitBadgeTexture(SignBlockEntity be, int side) {
        ensureAssets();
        String code = side == 1 ? be.getExitCode2() : be.getExitCode();
        if (code == null) return null;
        code = code.trim();
        if (code.isEmpty()) return null;
        BufferedImage base = exitBadge;
        if (base == null) return null;
        BufferedImage img = new BufferedImage(base.getWidth(), base.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(base, 0, 0, null);
        int sx = Math.round(base.getWidth() * EXIT_SAFE_X0);
        int sy = Math.round(base.getHeight() * EXIT_SAFE_Y0);
        int sw = Math.max(1, Math.round(base.getWidth() * (EXIT_SAFE_X1 - EXIT_SAFE_X0)));
        int sh = Math.max(1, Math.round(base.getHeight() * (EXIT_SAFE_Y1 - EXIT_SAFE_Y0)));
        drawExitNumber(g, code, sx, sy, sw, sh);
        g.dispose();
        return img;
    }

'''
s = s[:i] + new_block + s[j:]
io.open(P, 'w', encoding='utf-8').write(s)
print('SignDataProvider: 去掉牌面内小牌，改为 exitBadgeTexture()')

# ================= SignRenderer =================
P2 = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s2 = io.open(P2, encoding='utf-8').read()

if 'exitBadgeModel' not in s2:
    # 1) 模型字段
    old = '''    /** 双面海报牌专用模型：整块牌外移 + 另一侧镜像一份（tools/gen_poster2_obj.py 生成） */
    private static ObjModel poster2Model;'''
    new = old + '''
    /** 出口编号小牌：面片 / 竖杆延伸 / 扣件 三个小模型（tools/gen_exit_models.py 生成） */
    private static ObjModel exitBadgeModel;
    private static ObjModel exitRibModel;
    private static ObjModel exitClampModel;'''
    assert old in s2, '模型字段锚点未匹配'
    s2 = s2.replace(old, new, 1)

    # 2) ensureModels 加载
    old = '''        poster2Model = loadObj("/assets/lupai/models/sign/poster2.obj");'''
    new = old + '''
        exitBadgeModel = loadObj("/assets/lupai/models/sign/exit_badge.obj");
        exitRibModel = loadObj("/assets/lupai/models/sign/exit_rib.obj");
        exitClampModel = loadObj("/assets/lupai/models/sign/exit_clamp.obj");'''
    assert old in s2, 'ensureModels 锚点未匹配'
    s2 = s2.replace(old, new, 1)

    # 3) 在 model.render 之后调用
    old = '''        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX
                        : ((mat != null && mat.contains("panel_r")) ? panelLocR : panelLoc));

        pose.popPose();'''
    new = '''        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX
                        : ((mat != null && mat.contains("panel_r")) ? panelLocR : panelLoc));

        // ---- 出口编号小牌（立在牌顶上方，独立小牌 + 竖杆延伸 + 扣件）----
        if (poster2Kind) {
            float wl = (float) (4.0 * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioL));
            float wr = (float) (4.0 * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioR));
            // 双面牌模型：左牌 x∈[-1.25-wl, -1.25]，右牌镜像 x∈[1.25, 1.25+wr]
            renderExitSide(pose, buf, light, be, 0, -1.25f - wl, -1.25f);
            renderExitSide(pose, buf, light, be, 1, 1.25f, 1.25f + wr);
        } else if (posterKind) {
            float wl = (float) (4.0 * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioL));
            renderExitSide(pose, buf, light, be, 0, -0.75f - wl, -0.75f);
        }

        pose.popPose();'''
    assert old in s2, 'model.render 锚点未匹配'
    s2 = s2.replace(old, new, 1)

    # 4) 辅助方法（加在 modelFor 前）
    anchor = '    public static ObjModel modelFor(boolean big) {'
    add = '''    /** 小牌宽占牌面宽的比例 */
    private static final float EXIT_BADGE_W_RATIO = 0.42f;
    /** 牌面顶沿 Y（模型坐标） */
    private static final float EXIT_PANEL_TOP = 10.5f;
    /** 竖杆在模型里的顶端 Y */
    private static final float EXIT_RIB_TOP = 10.45f;

    /** 出口小牌贴图（按 pos+side+编号 缓存；编号没变不重画） */
    private static ResourceLocation exitBadgeTex(SignBlockEntity be, int side, String code) {
        String key = "exitbadge|" + be.getBlockPos().asLong() + "|" + side + "|" + code;
        ResourceLocation cached = TEX.get(key);
        if (cached != null) return cached;
        BufferedImage img = SignDataProvider.exitBadgeTexture(be, side);
        if (img == null) return null;
        ResourceLocation loc = upload(key, img);
        return loc;
    }

    /**
     * 在一个牌面（panelLeft~panelRight）上方画「出口编号小牌」：
     * 小牌立在牌顶上方（高度按 2:1），盖住的竖杆向上延伸到小牌顶并加扣件。
     */
    private static void renderExitSide(PoseStack pose, MultiBufferSource buf, int light,
                                       SignBlockEntity be, int side,
                                       float panelLeft, float panelRight) {
        String code = side == 1 ? be.getExitCode2() : be.getExitCode();
        if (code == null) return;
        code = code.trim();
        if (code.isEmpty()) return;
        if (exitBadgeModel == null) return;

        int corner = side == 1 ? be.getExitCorner2() : be.getExitCorner();
        float W = panelRight - panelLeft;
        float bw = W * EXIT_BADGE_W_RATIO;
        float bh = bw * 0.5f;               // 小牌贴图 2:1
        float y0 = EXIT_PANEL_TOP;
        float y1 = y0 + bh;
        float x0 = corner == 1 ? panelLeft : (panelRight - bw);

        ResourceLocation tex = exitBadgeTex(be, side, code);

        // 1) 小牌面片（贴在牌面同向，z=0.20）
        pose.pushPose();
        pose.translate(x0, y0, 0.20f);
        pose.scale(bw / 2f, bh, 1f);        // 模型是 2.0 x 1.0
        exitBadgeModel.render(pose, buf, 1.0f, light, mat -> tex);
        pose.popPose();

        // 2) 竖杆延伸 + 扣件：小牌范围盖住的竖杆才延伸
        int n = Math.max(2, Math.round(W));
        for (int i = 0; i < n; i++) {
            float cx = panelLeft + 0.5f + i * (W - 1f) / (n - 1);
            if (cx < x0 - 0.05f || cx > x0 + bw + 0.05f) continue;
            if (exitRibModel != null) {
                float len = y1 - EXIT_RIB_TOP;
                if (len > 0.01f) {
                    pose.pushPose();
                    pose.translate(cx, EXIT_RIB_TOP, 0f);
                    pose.scale(1f, len, 1f);
                    exitRibModel.render(pose, buf, 1.0f, light, mat -> METAL_TEX);
                    pose.popPose();
                }
            }
            if (exitClampModel != null) {
                // 下扣件（小牌底边附近）+ 上扣件（小牌顶附近）
                pose.pushPose();
                pose.translate(cx, y0 + 0.03f, 0f);
                exitClampModel.render(pose, buf, 1.0f, light, mat -> METAL_TEX);
                pose.popPose();
                pose.pushPose();
                pose.translate(cx, Math.max(y0 + 0.03f, y1 - 0.31f), 0f);
                exitClampModel.render(pose, buf, 1.0f, light, mat -> METAL_TEX);
                pose.popPose();
            }
        }
    }

''' + anchor
    assert anchor in s2, 'modelFor 锚点未匹配'
    s2 = s2.replace(anchor, add, 1)
    io.open(P2, 'w', encoding='utf-8').write(s2)
    print('SignRenderer: 出口小牌独立渲染 + 竖杆延伸 + 扣件')
else:
    print('SignRenderer: 已有 exitBadgeModel，跳过')

print('done')
