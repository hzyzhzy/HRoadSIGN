# -*- coding: utf-8 -*-
"""远景 LOD：超出高模距离后换成极简几何（牌面薄板 + 立柱），开镜/缩小 FOV 时恢复高模。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()

# 1) 常量 + viewDistance
old = '''    @Override
    public int getViewDistance() {
        return 256;
    }'''
new = '''    /** 高模距离：这个距离内画完整 OBJ 模型（2480 面 + 完整牌面贴图） */
    private static final int HIGH_DIST = 96;
    /** 低模距离：再远就只剩两个方块了 */
    private static final int LOW_DIST = 512;

    @Override
    public int getViewDistance() {
        // 方块实体默认只画 64~256 格。这里放到 LOW_DIST，
        // 视距外（区块还在的情况下）也能看到简化版的牌子。
        return LOW_DIST;
    }

    /** 玩家是否在「远程观看」：开镜，或把 FOV 调得很小（等于放大） */
    private static boolean zoomedIn() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.isScoping()) return true;
            return mc.options.fov().get() <= 40;
        } catch (Throwable t) {
            return false;
        }
    }'''
assert old in s
s = s.replace(old, new, 1)

# 2) render 里按距离分流（插在朝向计算之后、贴图缓存之前）
old2 = '''        String theme = be.getTheme();'''
new2 = '''        // ---- 远景 LOD：远处只画极简几何，开镜/放大时恢复高模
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
assert old2 in s
s = s.replace(old2, new2, 1)

# 3) 低模渲染
old3 = '''    /** 当前是否在光影的阴影渲染阶段（没装光影、或没开光影时恒 false）。'''
new3 = '''    /**
     * 远景低模：一块牌面薄板 + 一根立柱，共 2 个 box（12 个面）。
     * 不加载牌面贴图，用顶点色，几百块牌的远景开销可以忽略。
     */
    private static void renderLowDetail(boolean big, PoseStack pose, MultiBufferSource buf) {
        org.joml.Matrix4f m = pose.last().pose();
        net.minecraft.client.renderer.RenderType rt =
                net.minecraft.client.renderer.RenderType.debugFilledBox();
        net.minecraft.client.renderer.MultiBufferSource.BufferSource src =
                (net.minecraft.client.renderer.MultiBufferSource.BufferSource) buf;
        net.minecraft.client.renderer.VertexConsumer vc = src.getBuffer(rt);

        if (big) {
            // 牌面：x -6.75~-0.75, y 7~11, z 0.12~0.2
            box(m, vc, -6.75f, 7.0f, 0.12f, -0.75f, 11.0f, 0.20f, 27, 78, 169, 255);
            // 立柱：x/z ±0.22, y -0.5~8
            box(m, vc, -0.22f, -0.5f, -0.22f, 0.22f, 8.0f, 0.22f, 150, 152, 158, 255);
        } else {
            box(m, vc, -0.9f, 0.0f, 0.0f, 0.9f, 2.7f, 0.12f, 27, 78, 169, 255);
            box(m, vc, -0.09f, -0.5f, -0.09f, 0.09f, 2.7f, 0.09f, 150, 152, 158, 255);
        }
        src.endBatch();
    }

    /** 画一个实心 box（顶点色，不剔除） */
    private static void box(org.joml.Matrix4f m,
                            net.minecraft.client.renderer.VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int b, int a) {
        // 六个面，按 DebugFilledBox 的 POSITION_COLOR 格式
        quad(m, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a); // +Z
        quad(m, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, r, g, b, a); // -Z
        quad(m, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a); // -X
        quad(m, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, r, g, b, a); // +X
        quad(m, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, r, g, b, a); // +Y
        quad(m, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a); // -Y
    }

    private static void quad(org.joml.Matrix4f m,
                             net.minecraft.client.renderer.VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             int r, int g, int b, int a) {
        vc.vertex(m, ax, ay, az).color(r, g, b, a).endVertex();
        vc.vertex(m, bx, by, bz).color(r, g, b, a).endVertex();
        vc.vertex(m, cx, cy, cz).color(r, g, b, a).endVertex();
        vc.vertex(m, dx, dy, dz).color(r, g, b, a).endVertex();
    }

    /** 当前是否在光影的阴影渲染阶段（没装光影、或没开光影时恒 false）。'''
assert old3 in s
s = s.replace(old3, new3, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('LOD ok:', 'renderLowDetail' in s and 'HIGH_DIST' in s)
