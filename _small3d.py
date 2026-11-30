# -*- coding: utf-8 -*-
"""小牌编辑界面：直接 3D 渲染整块小牌（牌面 + 立柱），带放大聚焦和跟随鼠标的倾斜。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 字段：小牌专用的放大与朝向
old = '''    /** 小牌当前编辑哪一面：0 = 正面（朝 facing），1 = 背面 */
    private int smallSide = 0;'''
new = '''    /** 小牌当前编辑哪一面：0 = 正面（朝 facing），1 = 背面 */
    private int smallSide = 0;
    /** 小牌 3D 预览：缩放（有平滑动画）与朝向（切面时转 180°） */
    private float smallZoom = 1f, smallZoomTo = 1f;
    private float smallYaw, smallYawTo;'''
assert old in s
s = s.replace(old, new, 1)

# 切换按钮：切面时放大 + 转过去
old2 = '''                            b -> {
                                smallSide = 1 - smallSide;
                                SignBlockEntity s2 = be();'''
new2 = '''                            b -> {
                                smallSide = 1 - smallSide;
                                // 和点大牌槽位一样：镜头非线性推近，并转到要编辑的那一面
                                smallZoom = 1f;
                                smallZoomTo = 1.35f;
                                smallYawTo = smallSide == 0 ? 0f : 180f;
                                SignBlockEntity s2 = be();'''
assert old2 in s
s = s.replace(old2, new2, 1)

# render：小牌走 3D
old3 = '''        g.fill(x - 3, y - 3, x + previewW + 3, y + previewH + 3, 0xFF1A1D22);
        if (previewTex != null) {
            // 按视口裁 UV：放大 2 倍时只画画布的 1/4
            g.blit(previewTex, x, y, previewW, previewH,
                    (float) vp[0], (float) vp[1], (int) vp[2], (int) vp[3],
                    (int) canvasW(), (int) canvasH());
        }'''
new3 = '''        g.fill(x - 3, y - 3, x + previewW + 3, y + previewH + 3, 0xFF1A1D22);
        if (isSmall()) {
            renderSmall3D(sbe, x, y, mouseX, mouseY);
        } else if (previewTex != null) {
            // 按视口裁 UV：放大 2 倍时只画画布的 1/4
            g.blit(previewTex, x, y, previewW, previewH,
                    (float) vp[0], (float) vp[1], (int) vp[2], (int) vp[3],
                    (int) canvasW(), (int) canvasH());
        }'''
assert old3 in s
s = s.replace(old3, new3, 1)
s = s.replace('        g.fill(x - 3, y - 3, x + previewW + 3, y + previewH + 3, 0xFF202020);',
              '        g.fill(x - 3, y - 3, x + previewW + 3, y + previewH + 3, 0xFF1A1D22);', 1)

# 3D 渲染方法
anchor = '''    // ------------------------------------------------------------ 渲染'''
add = '''    /**
     * 小牌预览：直接把整块模型（牌面 + 立柱）按 3D 画进界面。
     * 缩放和倾斜都跟大牌那套一致，只是这里旋转的是相机方位角而不是视口。
     */
    private void renderSmall3D(SignBlockEntity sbe, int x, int y, int mouseX, int mouseY) {
        if (sbe == null) return;
        // 平滑：切面时推近 + 转向
        smallZoom += (smallZoomTo - smallZoom) * 0.22f;
        float yawDiff = smallYawTo - smallYaw;
        smallYaw += yawDiff * 0.22f;

        // 跟随鼠标的轻微倾斜（和大牌同一个手感）
        float tyTo = (float) ((mouseX - (x + previewW / 2.0)) / (previewW / 2.0)) * TILT_MAX;
        float txTo = (float) (-(mouseY - (y + previewH / 2.0)) / (previewH / 2.0)) * TILT_MAX;
        tiltY += (Math.max(-TILT_MAX, Math.min(TILT_MAX, tyTo)) - tiltY) * 0.22f;
        tiltX += (Math.max(-TILT_MAX, Math.min(TILT_MAX, txTo)) - tiltX) * 0.22f;

        var model = SignRenderer.modelFor(false);
        if (model == null) return;
        java.awt.image.BufferedImage tex = SignDataProvider.smallTexture(sbe, sbe.getTheme());
        if (tex == null) return;
        net.minecraft.resources.ResourceLocation panel =
                SignRenderer.uploadPublic("gui_panel_" + pos.asLong(), tex);
        net.minecraft.resources.ResourceLocation metal = SignRenderer.metalTex();

        Minecraft mc = Minecraft.getInstance();
        var ps = new org.joml.Quaternionf();
        ps.rotationY((float) Math.toRadians(180.0 + smallYaw + tiltY));
        var qx = new org.joml.Quaternionf();
        qx.rotationX((float) Math.toRadians(tiltX));
        ps.mul(qx);

        float scale = (float) (previewH / 13.0) * smallZoom;
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH * 0.58, 200.0);
        pose.scale(scale, -scale, scale);
        pose.mulPose(ps);
        // 模型原点在方块中心：把「牌面 + 立柱」的视觉中心挪到原点
        pose.translate(3.2f, -5.4f, 0f);

        try {
            var buf = mc.renderBuffers().bufferSource();
            model.render(pose, buf, 1.0f, 0xF000F0,
                    mat -> (mat != null && mat.contains("metal")) ? metal : panel);
            buf.endBatch();
        } catch (Throwable ignored) {
            // 画不出来就算了，界面上还有面板和按钮，不影响操作
        }
    }

    // ------------------------------------------------------------ 渲染'''
assert anchor in s
s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('小牌 3D 预览 ok')
