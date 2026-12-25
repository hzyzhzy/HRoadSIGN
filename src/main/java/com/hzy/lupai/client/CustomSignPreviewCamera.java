package com.hzy.lupai.client;

import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 自定义路牌 / 海报牌（SignRenderer 对应的四种 SignBlock.Kind）在牌面编辑器中的世界镜头解算。
 *
 * <p>坐标取自各 OBJ 的 m_panel 实测范围，再套用 SignRenderer.render 与 SignVbo.bake 的同一
 * 变换：先平移到方块中心 {@code (0.5, 0, 0.5)}，再绕 Y 旋转 {@code 180 - facingIndex * 90} 度
 * （facingIndex：北 0、东 1、南 2、西 3）。牌面正面均在模型局部 +Z 方向，故世界法线就是方块
 * {@code FACING} 的水平方向，大小单位均为方块格：
 * <ul>
 *   <li>BIG：固定 big.obj 牌面，X[-6.75,-0.75]、Y[6.5,10.5]、Z=0.20；</li>
 *   <li>POSTER：同右沿 -0.75、高 4、Z=0.20，宽 = 4 * ratioWH(ratioL)，随比例模型变宽；</li>
 *   <li>POSTER2：左块 X[-1.25-wl,-1.25]、右块 X[1.25,1.25+wr]，Y[6.5,10.5]、Z=0.20，
 *       wl/wr 各按该侧比例；左右是同一局部 +Z 平面的镜像两块，法线相同；</li>
 *   <li>SMALL：small.obj 正面 m_panel（法线局部 +Z），中心 (0.013125, 1.9203125, 0.02625)、
 *       宽 1.771875、高 0.459375；固定模型，无比例、无背面槽。</li>
 * </ul>
 *
 * <p>与 GantryPreviewCamera 相同，牌面是竖直平面，镜头放在牌面正前方的法线上（pitch=0），
 * 只沿相机右方向与世界 Y 方向平移眼位（离轴取景 / 主点平移）：牌面在屏幕仍保持轴对齐矩形，
 * 中心落在编辑区中心，宽高取较紧一档完整放入，不裁切、不额外留 padding。
 */
public final class CustomSignPreviewCamera {

    /** 与 CameraRig 预览一致的竖直 FOV（度）。 */
    public static final float FOV = CameraRig.PREVIEW_FOV;

    /** 牌面竖直高度（格）：big / big_54 / big_43 / poster2_* 模型均为 Y[6.5, 10.5]。 */
    private static final double PANEL_H = 4.0;
    private static final double PANEL_Y = 8.5;
    private static final double PANEL_Z = 0.20;
    /** big.obj 牌面右沿（最靠近主杆一侧），随比例变宽时保持不动。 */
    private static final double SINGLE_RIGHT = -0.75;
    /** poster2 左块右沿 / 右块左沿（整块牌外移 0.5 后左右各让出 1.25 中缝）。 */
    private static final double DOUBLE_LEFT_RIGHT = -1.25;
    private static final double DOUBLE_RIGHT_LEFT = 1.25;
    /** small.obj m_panel 正面（z=+0.02625）四角实测值。 */
    private static final double SMALL_X0 = -0.8728125;
    private static final double SMALL_X1 = 0.8990625;
    private static final double SMALL_Y0 = 1.690625;
    private static final double SMALL_Y1 = 2.15;
    private static final double SMALL_Z = 0.02625;

    /**
     * @param eye      相机位置（世界坐标）
     * @param yaw      Minecraft 相机 yaw（度）
     * @param pitch    Minecraft 相机 pitch（度），本类恒为 0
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

    private CustomSignPreviewCamera() {
    }

    /**
     * 默认取景：单面牌 / POSTER2 左侧（side=0），FOV 使用 {@link #FOV}。
     */
    public static View computeForEditor(BlockPos pos, int guiW, int guiH,
                                        double left, double top, double width, double height) {
        return computeForEditor(pos, 0, guiW, guiH, left, top, width, height, FOV);
    }

    /** POSTER2 右侧编辑时传 side=1；其它 kind 忽略 side（始终是唯一正面）。 */
    public static View computeForEditor(BlockPos pos, int side, int guiW, int guiH,
                                        double left, double top, double width, double height) {
        return computeForEditor(pos, side, guiW, guiH, left, top, width, height, FOV);
    }

    /**
     * 从世界里的方块状态与 BlockEntity 读取 kind / 朝向 / 左右牌面比例后求解；
     * BlockEntity 尚未同步时比例按默认 6:4 处理。方块不是 SignBlock、参数非法或世界不可用返回 null。
     */
    public static View computeForEditor(BlockPos pos, int side, int guiW, int guiH,
                                        double left, double top, double width, double height, float fovDeg) {
        if (pos == null) return null;
        Minecraft mc = Minecraft.getInstance();
        Level level = mc == null ? null : mc.level;
        if (level == null) return null;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SignBlock block)) return null;
        Direction facing = state.hasProperty(SignBlock.FACING)
                ? state.getValue(SignBlock.FACING) : Direction.NORTH;
        int ratioL = 0, ratioR = 0;
        if (level.getBlockEntity(pos) instanceof SignBlockEntity be) {
            ratioL = be.getPosterRatio();
            ratioR = be.getPosterRatio2();
        }
        return compute(block.kind(), pos, facing, ratioL, ratioR, side,
                guiW, guiH, left, top, width, height, fovDeg);
    }

    /**
     * 纯几何求解：直接给出 kind、方块坐标、朝向、左右比例编码与编辑区矩形。
     * ratioL/ratioR 取 0=6:4、1=5:4、2=4:3，越界按默认 6:4；facing 非水平按北处理。
     * 屏幕参数（guiW/guiH/left/top/width/height）使用 GUI 逻辑坐标，原点左上、Y 向下；
     * 相机按同样的视口宽高比投影（与 Minecraft 竖直 FOV 的定义一致）。
     */
    public static View compute(SignBlock.Kind kind, BlockPos pos, Direction facing,
                               int ratioL, int ratioR, int side, int guiW, int guiH,
                               double left, double top, double width, double height, float fovDeg) {
        if (kind == null || pos == null) return null;
        if (guiW <= 0 || guiH <= 0) return null;
        if (!Double.isFinite(left) || !Double.isFinite(top)
                || !Double.isFinite(width) || !Double.isFinite(height)) return null;
        if (!(width > 0.0) || !(height > 0.0)) return null;
        if (!Float.isFinite(fovDeg) || fovDeg <= 1f || fovDeg >= 179f) return null;

        double panelW, panelH, localX, localY, localZ;
        switch (kind) {
            case SMALL -> {
                panelW = SMALL_X1 - SMALL_X0;
                panelH = SMALL_Y1 - SMALL_Y0;
                localX = (SMALL_X0 + SMALL_X1) * 0.5;
                localY = (SMALL_Y0 + SMALL_Y1) * 0.5;
                localZ = SMALL_Z;
            }
            case BIG -> {
                panelW = 4.0 * SignBlockEntity.ratioWH(0);
                panelH = PANEL_H;
                localX = SINGLE_RIGHT - panelW * 0.5;
                localY = PANEL_Y;
                localZ = PANEL_Z;
            }
            case POSTER -> {
                panelW = 4.0 * SignBlockEntity.ratioWH(ratioL);
                panelH = PANEL_H;
                localX = SINGLE_RIGHT - panelW * 0.5;
                localY = PANEL_Y;
                localZ = PANEL_Z;
            }
            case POSTER2 -> {
                boolean right = side == 1;
                panelW = 4.0 * SignBlockEntity.ratioWH(right ? ratioR : ratioL);
                panelH = PANEL_H;
                localX = right ? DOUBLE_RIGHT_LEFT + panelW * 0.5
                               : DOUBLE_LEFT_RIGHT - panelW * 0.5;
                localY = PANEL_Y;
                localZ = PANEL_Z;
            }
            default -> {
                return null;
            }
        }

        // 与 SignRenderer.render / SignVbo.bake 同一旋转：rotateY(180 - facing * 90)，方向编码 0北 1东 2南 3西。
        int facingIndex = switch (facing == null ? Direction.NORTH : facing) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        double theta = Math.toRadians(180.0 - facingIndex * 90.0);
        double sin = Math.sin(theta);
        double cos = Math.cos(theta);
        // 局部 +Z 平面法线经 rotationY(theta) 后为 (sin, 0, cos)，即方块 FACING 的世界方向。
        double nx = sin;
        double nz = cos;
        double cx = pos.getX() + 0.5 + localX * cos + localZ * sin;
        double cy = pos.getY() + localY;
        double cz = pos.getZ() + 0.5 - localX * sin + localZ * cos;

        double tanV = Math.tan(Math.toRadians(fovDeg) * 0.5);
        double tanH = tanV * (double) guiW / (double) guiH;
        // 牌面完整放入编辑区：在法线距离 dist 处，牌面的角满足屏幕占位矩形，取较紧一档。
        double distV = (panelH * 0.5) / (tanV * (height / (double) guiH));
        double distH = (panelW * 0.5) / (tanH * (width / (double) guiW));
        double distance = Math.max(distV, distH);
        if (!(distance > 0.0) || !Double.isFinite(distance)) return null;

        // 牌面中心在屏幕上的目标位置 → NDC → 该深度处的像面位移，眼位反向平移实现离轴取景。
        double ndcX = ((left + width * 0.5) - guiW * 0.5) / (guiW * 0.5);
        double ndcY = (guiH * 0.5 - (top + height * 0.5)) / (guiH * 0.5);
        double shiftR = ndcX * distance * tanH;
        double shiftU = ndcY * distance * tanV;
        // 相机面向 -n；面向牌面时屏幕右方为 (n.z, 0, -n.x)，上方向为世界 +Y（pitch=0）。
        double rx = nz;
        double rz = -nx;
        double ex = cx + nx * distance - rx * shiftR;
        double ey = cy - shiftU;
        double ez = cz + nz * distance - rz * shiftR;

        float yaw = (float) Math.toDegrees(Math.atan2(nx, -nz));
        return new View(new Vec3(ex, ey, ez), yaw, 0f, fovDeg,
                new Vec3(cx, cy, cz), new Vec3(nx, 0.0, nz),
                (float) panelW, (float) panelH, distance);
    }

    /**
     * 计算并直接把 CameraRig 对准当前编辑牌面（默认左侧/单面，FOV=80）。
     * 槽位无效、方块不是 SignBlock 或矩形非法时返回 false 且不动机位。
     */
    public static boolean apply(BlockPos pos, int guiW, int guiH,
                                double left, double top, double width, double height) {
        return apply(pos, 0, guiW, guiH, left, top, width, height);
    }

    /** 计算并直接驱动 CameraRig；POSTER2 编辑右侧时 side 传 1。 */
    public static boolean apply(BlockPos pos, int side, int guiW, int guiH,
                                double left, double top, double width, double height) {
        View v = computeForEditor(pos, side, guiW, guiH, left, top, width, height);
        if (v == null) return false;
        if (CameraRig.isActive()) CameraRig.retarget(v.eye(), v.yaw(), v.pitch(), v.fov());
        else CameraRig.enter(v.eye(), v.yaw(), v.pitch(), v.fov());
        return true;
    }
}
