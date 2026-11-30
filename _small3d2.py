# -*- coding: utf-8 -*-
"""小牌编辑：3D 渲染整块小牌（牌面+立柱）；切正反面时模型绕 Y 轴真转 180°，带非线性推近。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 1) 字段
old = '''    /** 小牌当前编辑哪一面：0 = 正面（朝 facing），1 = 背面 */
    private int smallSide = 0;'''
new = '''    /** 小牌当前编辑哪一面：0 = 正面（朝 facing），1 = 背面 */
    private int smallSide = 0;
    /** 小牌 3D 预览：推近程度、模型绕 Y 轴的角度（切面时转 180°） */
    private float smallZoom = 1f, smallZoomTo = 1f;
    private float smallYaw, smallYawTo;'''
assert old in s
s = s.replace(old, new, 1)

# 2) 切换按钮：推近 + 转身
old2 = '''                            b -> {
                                smallSide = 1 - smallSide;
                                SignBlockEntity s2 = be();'''
new2 = '''                            b -> {
                                smallSide = 1 - smallSide;
                                // 真正把模型转过去：正面 0°、背面 180°
                                smallZoomTo = 1.3f;
                                smallYawTo = smallSide == 0 ? 0f : 180f;
                                SignBlockEntity s2 = be();'''
assert old2 in s
s = s.replace(old2, new2, 1)

# 3) 跳过 2D blit（小牌走 3D）
old3 = '''        if (previewTex != null) {
            // 按视口裁 UV：放大 2 倍时只画画布的 1/4
            g.blit(previewTex, 0, 0, previewW, previewH,'''
new3 = '''        if (previewTex != null && !isSmall()) {
            // 按视口裁 UV：放大 2 倍时只画画布的 1/4
            g.blit(previewTex, 0, 0, previewW, previewH,'''
assert old3 in s
s = s.replace(old3, new3, 1)

# 4) pose 结束后画 3D（在最上层，不会被底色盖住）
old4 = '''        ps.popPose();

        // 悬停提示'''
if old4 not in s:
    old4 = '''        ps.popPose();'''
new4 = '''        ps.popPose();

        // 小牌：整块模型画在面板底之上，这样不会被底色盖掉
        if (isSmall()) {
            renderSmall3D(sbe, x, y, mouseX, mouseY);
        }

        // 悬停提示'''
s = s.replace(old4, new4, 1)

# 5) 3D 渲染方法
anchor = '''    // ------------------------------------------------------------ 渲染'''
add = '''    /**
     * 小牌预览：直接把整块模型（牌面 + 立柱）画进界面。
     * 切「正面 / 背面」时模型绕 Y 轴真的转 180°（不是换一张贴图），
     * 同时非线性推近一点，手感和大牌点槽位那套一致。
     */
    private void renderSmall3D(SignBlockEntity sbe, int x, int y, int mouseX, int mouseY) {
        if (sbe == null) return;

        // 平滑收敛（指数逼近，起步快收尾慢）
        smallZoom += (smallZoomTo - smallZoom) * 0.22f;
        smallYaw += (smallYawTo - smallYaw) * 0.22f;

        // 跟随鼠标的轻微倾斜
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
        float scale = (float) (previewH / 13.0) * smallZoom;

        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH * 0.58, 200.0);
        pose.scale(scale, -scale, scale);

        var rot = new org.joml.Quaternionf();
        rot.rotationY((float) Math.toRadians(180.0 + smallYaw + tiltY));
        var rotX = new org.joml.Quaternionf().rotationX((float) Math.toRadians(tiltX));
        rot.mul(rotX);
        pose.mulPose(rot);
        // 模型原点在方块中心：把「牌面 + 立柱」的视觉中心挪到原点
        pose.translate(3.2f, -5.4f, 0f);

        try {
            var buf = mc.renderBuffers().bufferSource();
            model.render(pose, buf, 1.0f, 0xF000F0,
                    mat -> (mat != null && mat.contains("metal")) ? metal : panel);
            buf.endBatch();
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 渲染'''
assert anchor in s
s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('小牌 3D + 翻面 ok:', 'renderSmall3D' in s, 'smallYawTo' in s)
