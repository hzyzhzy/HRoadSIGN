package com.hzy.lupai.client;

import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 灯箱/灯杆广告牌面板的编辑器取景。
 *
 * <p>几何与 {@link CityLampRenderer} 的 render/display 一致：
 * 模型先平移 {@code (0.5, 0, 0.5)}，再绕 Y 旋转 {@code -facing.toYRot()}；
 * 面板正面在模型局部 {@code z = +panel.z()}，背面在 {@code z = -panel.z()}。
 * 相机正对面板且 pitch=0，用平行于面板的眼位平移实现离轴取景，面板保持轴对齐、
 * 不被透视拉斜。面板按自身宽高比完整放入目标矩形（矩形比例不一致时取较远的一档）。
 *
 * <p>所有长度单位为方块格；GUI 坐标原点在左上、Y 向下，单位可为 GUI 像素或乘过缩放倍率的像素，
 * 只要与 {@code guiW/guiH} 使用同一单位。
 */
public final class LampPreviewCamera {

    /** 与编辑器预览一致的竖直 FOV（度）。 */
    public static final float FOV = CameraRig.PREVIEW_FOV;

    /** 面板朝向：正面是 display 的 side=+1（局部 +Z），背面是 side=-1（局部 -Z）。 */
    public enum Face {
        FRONT(1f),
        BACK(-1f);

        private final float side;

        Face(float side) {
            this.side = side;
        }
    }

    /**
     * Minecraft 相机参数。
     *
     * @param eye      相机位置（世界坐标）
     * @param yaw      Minecraft 相机 yaw（度）
     * @param pitch    Minecraft 相机 pitch（度）；面板竖直时恒为 0
     * @param fov      竖直 FOV（度）
     * @param center   所选面板面的中心（世界坐标）
     * @param normal   所选面板面的朝外法线（世界坐标，单位向量）
     * @param width    面板物理宽度（格）
     * @param height   面板物理高度（格）
     * @param distance 相机沿法线到面板面的距离（格）
     */
    public record View(Vec3 eye, float yaw, float pitch, float fov,
                       Vec3 center, Vec3 normal, float width, float height, double distance) {
    }

    private LampPreviewCamera() {
    }

    /**
     * 从当前客户端世界读取灯杆方块实体、灯款面板和朝向，求正面预览镜头。
     * 仅对带广告面板（{@link CityLampSpec#panel} 非空）的灯杆有效；实体不存在、款式无面板或参数非法时返回 null。
     */
    public static View computeForEditor(BlockPos pos, int guiW, int guiH,
                                        double left, double top, double width, double height) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || pos == null) return null;
        if (!(level.getBlockEntity(pos) instanceof CityLampBlockEntity be)) return null;
        return compute(be, Face.FRONT, guiW, guiH, left, top, width, height, FOV);
    }

    /** 同 {@link #computeForEditor(BlockPos, int, int, double, double, double, double)}，可指定正面或背面。 */
    public static View computeForEditor(BlockPos pos, Face face, int guiW, int guiH,
                                        double left, double top, double width, double height) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || pos == null || face == null) return null;
        if (!(level.getBlockEntity(pos) instanceof CityLampBlockEntity be)) return null;
        return compute(be, face, guiW, guiH, left, top, width, height, FOV);
    }

    /** 用方块实体自身的 {@code lampId()}、方块状态 FACING 和 {@code getBlockPos()} 求解正面镜头。 */
    public static View compute(CityLampBlockEntity be, int guiW, int guiH,
                               double left, double top, double width, double height) {
        return compute(be, Face.FRONT, guiW, guiH, left, top, width, height, FOV);
    }

    public static View compute(CityLampBlockEntity be, Face face, int guiW, int guiH,
                               double left, double top, double width, double height, float fovDeg) {
        if (be == null || face == null) return null;
        CityLampSpec.Panel panel = CityLampSpec.panel(be.lampId());
        if (panel == null) return null;
        BlockState state = be.getBlockState();
        if (!state.hasProperty(CityLampBlock.FACING)) return null;
        return compute(be.getBlockPos(), panel, state.getValue(CityLampBlock.FACING), face,
                guiW, guiH, left, top, width, height, fovDeg);
    }

    /**
     * 不依赖世界状态的求解入口；朝向、面板和实体坐标由调用方提供。
     * target 为 Minecraft GUI 坐标下的左上角 {@code (left, top)} 与宽高 {@code (width, height)}。
     */
    public static View compute(BlockPos pos, CityLampSpec.Panel panel, Direction facing, Face face,
                               int guiW, int guiH, double left, double top, double width, double height,
                               float fovDeg) {
        if (pos == null || panel == null || facing == null || face == null) return null;
        if (!(guiW > 0) || !(guiH > 0)) return null;
        if (!Double.isFinite(left) || !Double.isFinite(top)
                || !Double.isFinite(width) || !Double.isFinite(height)
                || !(width > 0.0) || !(height > 0.0)) {
            return null;
        }
        if (!Float.isFinite(fovDeg) || !(fovDeg > 1f && fovDeg < 179f)) return null;
        float pw = panel.width();
        float ph = panel.height();
        if (!Float.isFinite(pw) || !Float.isFinite(ph) || !(pw > 0f) || !(ph > 0f)) return null;

        // 与 CityLampRenderer 的 applyModelTransform + display 完全同式。
        double rot = Math.toRadians(-facing.toYRot());
        double cos = Math.cos(rot);
        double sin = Math.sin(rot);
        double lx = panel.x();
        double ly = panel.y();
        double lz = face.side * panel.z();
        // JOML Matrix4f.rotateY(rot): x' = cos*x + sin*z, z' = -sin*x + cos*z。
        double cx = pos.getX() + CityLampRenderer.MODEL_PIVOT_X + (cos * lx + sin * lz);
        double cy = pos.getY() + CityLampRenderer.MODEL_PIVOT_Y + ly;
        double cz = pos.getZ() + CityLampRenderer.MODEL_PIVOT_Z + (-sin * lx + cos * lz);
        double nx = sin * face.side;
        double nz = cos * face.side;

        double halfFov = Math.toRadians(fovDeg) * 0.5;
        double tanV = Math.tan(halfFov);
        double tanH = tanV * (double) guiW / (double) guiH;
        // GUI 投影的纵向/横向比例共享 tanV，故两个方向都可用 guiH 表达：
        // 角点像素坐标 = 标准像素坐标 * guiScale。
        double distW = (double) pw * guiH / (2.0 * width * tanV);
        double distH = (double) ph * guiH / (2.0 * height * tanV);
        double dist = Math.max(distW, distH);

        // 目标矩形中心在 NDC 的位置，再换算成该深度上沿相机右向/上向的眼位偏移。
        double ndcX = ((left + width * 0.5) - guiW * 0.5) / (guiW * 0.5);
        double ndcY = (guiH * 0.5 - (top + height * 0.5)) / (guiH * 0.5);
        double shiftR = ndcX * dist * tanH;
        double shiftU = ndcY * dist * tanV;
        double rightX = nz;
        double rightZ = -nx;

        double ex = cx + nx * dist - rightX * shiftR;
        double ey = cy - shiftU;
        double ez = cz + nz * dist - rightZ * shiftR;
        float yaw = (float) Math.toDegrees(Math.atan2(nx, -nz));
        return new View(new Vec3(ex, ey, ez), yaw, 0f, fovDeg,
                new Vec3(cx, cy, cz), new Vec3(nx, 0.0, nz), pw, ph, dist);
    }

    /**
     * 直接按 {@link #computeForEditor} 的结果对准 CameraRig；无效灯杆/面板或非法矩形时返回 false 且不动机位。
     * CameraRig 的进入与 retarget 有缓动，取景在缓动结束后才精确生效。
     */
    public static boolean applyForEditor(BlockPos pos, int guiW, int guiH,
                                         double left, double top, double width, double height) {
        View view = computeForEditor(pos, guiW, guiH, left, top, width, height);
        if (view == null) return false;
        if (CameraRig.isActive()) {
            CameraRig.retarget(view.eye(), view.yaw(), view.pitch(), view.fov());
        } else {
            CameraRig.enter(view.eye(), view.yaw(), view.pitch(), view.fov());
        }
        return true;
    }
}
