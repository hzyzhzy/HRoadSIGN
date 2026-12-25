package com.hzy.lupai.client;

import com.hzy.lupai.block.GantryBlock;
import com.hzy.lupai.block.GantryBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 龙门架牌面编辑器的世界镜头解算。
 *
 * <p>局部到世界的变换与 {@link GantryRenderer#render} 一致：先平移 {@code (0.5, 0, 0.5)}，
 * 再绕 Y 旋转 {@code 180 - facing.toYRot() + 180}。牌体模型以 {@code (0, ARM_Y)} 居中、
 * 正面贴图面落在模型局部 {@code z = POSTER_FACE_Z}，渲染时整体再平移 {@code POSTER_Z_SHIFT}，
 * 因此牌面中心为 {@code (slotCenterX, ARM_Y, POSTER_FACE_Z + POSTER_Z_SHIFT)}。
 *
 * <p>相机沿牌面正面法线放置且 pitch = 0，牌面在画面中保持轴对齐矩形。编辑矩形应按牌体宽高比给出；
 * 此时牌面四角映射到矩形四边，整数像素取整只带来小于 1px 的误差。
 */
public final class GantryPreviewCamera {

    /** 与 CameraRig 预览一致的竖直 FOV（度）。 */
    public static final float FOV = CameraRig.PREVIEW_FOV;

    /**
     * @param eye      相机位置（世界坐标）
     * @param yaw      Minecraft 相机 yaw（度）
     * @param pitch    Minecraft 相机 pitch（度）
     * @param fov      竖直 FOV（度）
     * @param center   牌面正面中心（世界坐标）
     * @param normal   牌面正面法线（世界坐标，单位向量）
     * @param width    牌面物理宽度（格）
     * @param height   牌面物理高度（格）
     * @param distance 相机沿法线到牌面正面的距离（格）
     */
    public record View(Vec3 eye, float yaw, float pitch, float fov,
                       Vec3 center, Vec3 normal, float width, float height, double distance) {
    }

    /** GUI 像素坐标，原点在屏幕左上角。 */
    public record ScreenPoint(double x, double y) {
    }

    public record ScreenCorners(ScreenPoint topLeft, ScreenPoint topRight,
                                ScreenPoint bottomRight, ScreenPoint bottomLeft) {
    }

    private GantryPreviewCamera() {
    }

    public static View compute(GantryBlockEntity be, int slot, int guiWidth, int guiHeight,
                               int rectX, int rectY, int rectW, int rectH) {
        return computeForEditor(be, slot, guiWidth, guiHeight,
                rectX, rectY, rectW, rectH, FOV);
    }

    public static View compute(GantryBlockEntity be, int slot, int guiWidth, int guiHeight,
                               int rectX, int rectY, int rectW, int rectH, float fovDeg) {
        return computeForEditor(be, slot, guiWidth, guiHeight,
                rectX, rectY, rectW, rectH, fovDeg);
    }

    public static View computeForEditor(GantryBlockEntity be, int slot, int guiWidth, int guiHeight,
                                        double left, double top, double width, double height) {
        return computeForEditor(be, slot, guiWidth, guiHeight, left, top, width, height, FOV);
    }

    public static View computeForEditor(GantryBlockEntity be, int slot, int guiWidth, int guiHeight,
                                        double left, double top, double width, double height,
                                        float fovDeg) {
        if (be == null) return null;
        int size = Math.max(0, Math.min(be.getSize(slot), GantryRenderer.PLATE_W.length - 1));
        Direction facing = be.getBlockState().getValue(GantryBlock.FACING);
        return compute(be.getBlockPos(), facing, be.getArmLength(), size, slot,
                guiWidth, guiHeight, left, top, width, height, fovDeg);
    }

    public static View compute(BlockPos pos, Direction facing, int armLength, int sizeIndex, int slot,
                               int guiWidth, int guiHeight, int rectX, int rectY, int rectW, int rectH,
                               float fovDeg) {
        return compute(pos, facing, armLength, sizeIndex, slot, guiWidth, guiHeight,
                (double) rectX, (double) rectY, (double) rectW, (double) rectH, fovDeg);
    }

    public static View compute(BlockPos pos, Direction facing, int armLength, int sizeIndex, int slot,
                               int guiWidth, int guiHeight, double left, double top,
                               double rectWidth, double rectHeight, float fovDeg) {
        if (pos == null || facing == null) return null;
        if (guiWidth <= 0 || guiHeight <= 0 || rectWidth <= 0.0 || rectHeight <= 0.0) return null;
        if (!Double.isFinite(left) || !Double.isFinite(top) || !Double.isFinite(rectWidth)
                || !Double.isFinite(rectHeight)) return null;
        if (!Float.isFinite(fovDeg) || fovDeg <= 1f || fovDeg >= 179f) return null;
        int nslots = GantryRenderer.slotCount(armLength);
        if (slot < 0 || slot >= nslots) return null;

        int sz = Math.max(0, Math.min(sizeIndex, GantryRenderer.PLATE_W.length - 1));
        float w = GantryRenderer.PLATE_W[sz];
        float h = GantryRenderer.PLATE_H[sz];
        if (w <= 0f || h <= 0f) return null;
        float xc = GantryRenderer.slotCenterX(armLength, slot);
        float zFront = GantryRenderer.POSTER_FACE_Z + GantryRenderer.POSTER_Z_SHIFT;

        float rotDeg = 180f - facing.toYRot() + 180f;
        Matrix4f rot = new Matrix4f().rotationY((float) Math.toRadians(rotDeg));
        Vector3f c = rot.transformPosition(new Vector3f(xc, GantryRenderer.ARM_Y, zFront));
        Vector3f n = rot.transformDirection(new Vector3f(0f, 0f, 1f));
        if (n.lengthSquared() > 1e-12f) n.normalize();

        double cx = pos.getX() + 0.5 + c.x;
        double cy = pos.getY() + c.y;
        double cz = pos.getZ() + 0.5 + c.z;
        if (!Double.isFinite(cx) || !Double.isFinite(cy) || !Double.isFinite(cz)) return null;

        double tanV = Math.tan(Math.toRadians(fovDeg) * 0.5);
        if (!(tanV > 1e-6) || !Double.isFinite(tanV)) return null;
        double tanH = tanV * (double) guiWidth / (double) guiHeight;
        double scaleX = rectWidth / w;
        double scaleY = rectHeight / h;
        double pixelsPerBlock = (scaleX + scaleY) * 0.5;
        double dist = (guiHeight * 0.5) / (tanV * pixelsPerBlock);
        if (!(dist > 1e-4) || !Double.isFinite(dist)) return null;

        double ndcX = ((left + rectWidth * 0.5) - guiWidth * 0.5) / (guiWidth * 0.5);
        double ndcY = (guiHeight * 0.5 - (top + rectHeight * 0.5)) / (guiHeight * 0.5);
        double shiftR = ndcX * dist * tanH;
        double shiftU = ndcY * dist * tanV;

        double rx = n.z;
        double rz = -n.x;
        double ex = cx + n.x * dist - rx * shiftR;
        double ey = cy - shiftU;
        double ez = cz + n.z * dist - rz * shiftR;
        if (!Double.isFinite(ex) || !Double.isFinite(ey) || !Double.isFinite(ez)) return null;

        float yaw = (float) Math.toDegrees(Math.atan2(n.x, -n.z));
        return new View(new Vec3(ex, ey, ez), yaw, 0f, fovDeg,
                new Vec3(cx, cy, cz), new Vec3(n.x, n.y, n.z), w, h, dist);
    }

    public static boolean applyForEditor(GantryBlockEntity be, int slot, int guiWidth, int guiHeight,
                                         double left, double top, double width, double height) {
        return applyView(computeForEditor(be, slot, guiWidth, guiHeight, left, top, width, height));
    }

    public static boolean applyForEditor(GantryBlockEntity be, int slot, int guiWidth, int guiHeight,
                                         double left, double top, double width, double height,
                                         float fovDeg) {
        return applyView(computeForEditor(be, slot, guiWidth, guiHeight, left, top, width, height, fovDeg));
    }

    /** 计算并直接把 CameraRig 对准牌面；槽位无效或尺寸非法时返回 false 且不动机位。 */
    public static boolean apply(GantryBlockEntity be, int slot, int guiWidth, int guiHeight,
                                int rectX, int rectY, int rectW, int rectH) {
        return applyView(compute(be, slot, guiWidth, guiHeight, rectX, rectY, rectW, rectH));
    }

    private static boolean applyView(View v) {
        if (v == null) return false;
        if (CameraRig.isActive()) CameraRig.retarget(v.eye(), v.yaw(), v.pitch(), v.fov());
        else CameraRig.enter(v.eye(), v.yaw(), v.pitch(), v.fov());
        return true;
    }

    /**
     * 按 Minecraft 的相机 yaw/pitch 约定投影牌面四角，供集成自测核对屏幕矩形。
     * 参数为相机沿牌面右方向/上方向的有符号偏移（格）。
     */
    public static ScreenPoint projectPoint(View view, double guiWidth, double guiHeight,
                                           double localRight, double localUp) {
        if (view == null || guiWidth <= 0.0 || guiHeight <= 0.0) return null;
        Vec3 n = view.normal();
        Vec3 center = view.center();
        Vec3 world = center.add(n.z * localRight, localUp, -n.x * localRight);
        return projectWorld(view, guiWidth, guiHeight, world);
    }

    public static ScreenCorners projectCorners(View view, double guiWidth, double guiHeight) {
        if (view == null) return null;
        double hw = view.width() * 0.5;
        double hh = view.height() * 0.5;
        return new ScreenCorners(
                projectPoint(view, guiWidth, guiHeight, -hw, hh),
                projectPoint(view, guiWidth, guiHeight, hw, hh),
                projectPoint(view, guiWidth, guiHeight, hw, -hh),
                projectPoint(view, guiWidth, guiHeight, -hw, -hh));
    }

    private static ScreenPoint projectWorld(View view, double guiWidth, double guiHeight, Vec3 p) {
        double tanV = Math.tan(Math.toRadians(view.fov()) * 0.5);
        double yaw = Math.toRadians(view.yaw());
        double pitch = Math.toRadians(view.pitch());
        double sy = Math.sin(yaw), cy = Math.cos(yaw);
        double sp = Math.sin(pitch), cp = Math.cos(pitch);
        double fx = -sy * cp, fy = -sp, fz = cy * cp;
        double rx = -cy, ry = 0.0, rz = -sy;
        double ux = ry * fz - rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy - ry * fx;

        Vec3 eye = view.eye();
        double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z;
        double depth = dx * fx + dy * fy + dz * fz;
        if (!(depth > 1e-9)) return new ScreenPoint(Double.NaN, Double.NaN);
        double xCam = dx * rx + dy * ry + dz * rz;
        double yCam = dx * ux + dy * uy + dz * uz;
        double ndcX = xCam / (depth * tanV * (guiWidth / guiHeight));
        double ndcY = yCam / (depth * tanV);
        return new ScreenPoint((ndcX + 1.0) * 0.5 * guiWidth, (1.0 - ndcY) * 0.5 * guiHeight);
    }
}
