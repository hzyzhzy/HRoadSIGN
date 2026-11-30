# -*- coding: utf-8 -*-
"""远景 LOD。放大检测用 Camera#getFov()（voxy 里 getGameFoV 用的也是它）——
那是实际生效的 FOV，开镜/缩放都算进去，比读 options.fov() 准。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()

# ---- 1) viewDistance + zoom 检测
old = '''    @Override
    public int getViewDistance() {
        return 256;
    }'''
new = '''    /** 高模距离：这个距离内画完整 OBJ 模型（2480 面 + 完整牌面贴图） */
    private static final int HIGH_DIST = 96;
    /** 低模距离：再远就只剩两个方块，超出就不画了 */
    private static final int LOW_DIST = 512;

    @Override
    public int getViewDistance() {
        // 方块实体默认只画 64~256 格。这里放到 LOW_DIST，
        // 视距外（区块还在的情况下）也能看到简化版的牌子；再远交给 voxy / DH 的地形 LOD。
        return LOW_DIST;
    }

    /**
     * 玩家是否在「远程放大观看」。
     * <p>
     * 用 {@code Camera#getFov()}（voxy 里 getGameFoV 读的也是这个）——
     * 它是<b>实际生效</b>的 FOV，望远镜、缩放键、药水效果全算进去了；
     * 读 {@code options.fov()} 只是设置值，开镜时不会变。
     */
    private static boolean zoomedIn() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.isScoping()) return true;
            float fov = mc.gameRenderer.getMainCamera().getFov();
            return fov > 0.01f && fov <= 45.0f;
        } catch (Throwable t) {
            return false;
        }
    }'''
assert old in s, 'viewDistance pattern'
s = s.replace(old, new, 1)

# ---- 2) render 分流
old2 = '''        String theme = be.getTheme();'''
new2 = '''        // ---- 远景 LOD：远处只画极简几何；开镜/放大后阈值放宽，恢复高模
        boolean zoom = zoomedIn();
        double highDist = zoom ? HIGH_DIST * 4.0 : HIGH_DIST;
        double lowDist = zoom ? LOW_DIST * 4.0 : LOW_DIST;
        if (dist > lowDist) return;
        if (dist > highDist) {
            pose.pushPose();
            pose.translate(0.5, 0.0, 0.5);
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180f - facing * 90f));
            renderLowDetail(big, pose, buf);
            pose.popPose();
            return;
        }

        String theme = be.getTheme();'''
assert old2 in s, 'theme pattern'
s = s.replace(old2, new2, 1)

# ---- 3) 低模渲染（插在 shouldRenderOffScreen 前面）
anchor = '''    @Override
    public boolean shouldRenderOffScreen(SignBlockEntity be) {'''
assert anchor in s, 'shouldRenderOffScreen anchor'
lod = '''    /**
     * 远景低模：一块牌面薄板 + 一根立柱，2 个 box（12 个面），顶点色、不加载牌面贴图。
     * 几百块牌的远景开销可以忽略。
     */
    private static void renderLowDetail(boolean big, PoseStack pose, MultiBufferSource buf) {
        org.joml.Matrix4f m = pose.last().pose();
        var src = (net.minecraft.client.renderer.MultiBufferSource.BufferSource) buf;
        var vc = src.getBuffer(net.minecraft.client.renderer.RenderType.debugFilledBox());

        if (big) {
            // 牌面：x -6.75~-0.75, y 7~11, z 0.12~0.20；立柱 x/z ±0.22
            box(m, vc, -6.75f, 7.0f, 0.12f, -0.75f, 11.0f, 0.20f, 27, 78, 169, 255);
            box(m, vc, -0.22f, -0.5f, -0.22f, 0.22f, 8.0f, 0.22f, 150, 152, 158, 255);
        } else {
            box(m, vc, -0.9f, 0.0f, 0.0f, 0.9f, 2.7f, 0.12f, 27, 78, 169, 255);
            box(m, vc, -0.09f, -0.5f, -0.09f, 0.09f, 2.7f, 0.09f, 150, 152, 158, 255);
        }
        src.endBatch();
    }

    private static void box(org.joml.Matrix4f m, net.minecraft.client.renderer.VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int b, int a) {
        quad(m, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a);
        quad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r, g, b, a);
        quad(m, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a);
        quad(m, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, r, g, b, a);
        quad(m, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, r, g, b, a);
        quad(m, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a);
    }

    private static void quad(org.joml.Matrix4f m, net.minecraft.client.renderer.VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             int r, int g, int b, int a) {
        vc.vertex(m, ax, ay, az).color(r, g, b, a).endVertex();
        vc.vertex(m, bx, by, bz).color(r, g, b, a).endVertex();
        vc.vertex(m, cx, cy, cz).color(r, g, b, a).endVertex();
        vc.vertex(m, dx, dy, dz).color(r, g, b, a).endVertex();
    }

''' + anchor
s = s.replace(anchor, lod, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('LOD 写入:', 'renderLowDetail' in s, 'zoomedIn' in s, 'HIGH_DIST' in s)
