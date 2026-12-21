package com.hzy.lupai.road;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
  * 连续高度场碰撞形状：把每格 1/8 占用体素只当作“顶面高度采样”，用双线性插值得到连续曲面，
  * 竖向 collide 按解析高度返回，不再出现 1/8 格台阶。X/Z 水平碰撞仍按格内实心柱保守处理。
  * 是既有 VoxelShape 接口的子类，可被原版玩家/生物物理的 Shapes.collide 调用。
 */
final class RoadSmoothShape extends ArrayVoxelShape {
    private static final int N = RoadSurfaces.N;
    private final double[] height = new double[N * N]; // 每列最高占用顶面，0 表示空
    private final double minY, maxY;
    private final AABB bounds;
    private final VoxelShape fallback;

    RoadSmoothShape(long[] mask) {
        super(bits(mask), coords(), coords(), coords());
        double lo = 1, hi = 0;
        for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            double top = 0;
            for (int y = N - 1; y >= 0; y--) {
                int bit = x + y * N + z * N * N;
                if ((mask[bit >>> 6] & (1L << (bit & 63))) != 0) { top = (y + 1.0) / N; break; }
            }
            height[x + z * N] = top;
            if (top > 0) { lo = Math.min(lo, top); hi = Math.max(hi, top); }
        }
        if (hi <= 0) { lo = 0; hi = 0; }
        minY = lo; maxY = hi;
        bounds = hi > 0 ? new AABB(0, lo, 0, 1, hi, 1) : new AABB(0, 0, 0, 0, 0, 0);
        BitSetDiscreteVoxelShape grid = new BitSetDiscreteVoxelShape(N, N, N);
        for (int i = 0; i < 8; i++) for (int b = 0; b < 64; b++)
            if ((mask[i] & (1L << b)) != 0) {
                int v = i * 64 + b;
                grid.fill(v % N, (v / N) % N, v / (N * N));
            }
        fallback = new RoadSmoothShape.Grid(grid);
    }

    private static final class Grid extends ArrayVoxelShape {
        Grid(BitSetDiscreteVoxelShape grid) { super(grid, coords(), coords(), coords()); }
    }

    private static double[] coords() {
        double[] c = new double[N + 1];
        for (int i = 0; i <= N; i++) c[i] = i / (double) N;
        return c;
    }

    private static BitSetDiscreteVoxelShape bits(long[] mask) {
        BitSetDiscreteVoxelShape b = new BitSetDiscreteVoxelShape(1, 1, 1);
        b.fill(0, 0, 0);
        return b;
    }

    boolean empty() { return maxY <= 0; }

    /** 双线性连续高度（格内局部 0..1 坐标）。 */
    double heightAt(double x, double z) {
        double fx = Math.max(0, Math.min(N - 1e-9, x)) * N - 0.5;
        double fz = Math.max(0, Math.min(N - 1e-9, z)) * N - 0.5;
        int x0 = Math.max(0, Math.min(N - 1, (int) Math.floor(fx)));
        int z0 = Math.max(0, Math.min(N - 1, (int) Math.floor(fz)));
        int x1 = Math.min(N - 1, x0 + 1), z1 = Math.min(N - 1, z0 + 1);
        double tx = Math.max(0, Math.min(1, fx - x0)), tz = Math.max(0, Math.min(1, fz - z0));
        double a = height[x0 + z0 * N] * (1 - tx) + height[x1 + z0 * N] * tx;
        double b = height[x0 + z1 * N] * (1 - tx) + height[x1 + z1 * N] * tx;
        return a * (1 - tz) + b * tz;
    }

    @Override public boolean isEmpty() { return empty(); }
    @Override public AABB bounds() { return bounds; }
    @Override public double min(Direction.Axis axis) { return axis == Direction.Axis.Y ? minY : 0; }
    @Override public double max(Direction.Axis axis) { return axis == Direction.Axis.Y ? maxY : 1; }
    @Override public double collide(Direction.Axis axis, AABB box, double distance) {
        if (empty()) return distance;
        if (axis != Direction.Axis.Y) return slide(axis, box, distance);
        // 双线性函数在矩形上的极值出现在四角；对查询盒覆盖的格内矩形取四角最大高度。
        if (distance <= 0) {
            if (box.minY >= maxY) return distance;
            double maxH = 0;
            double[] xs = {clamp(box.minX), clamp(box.maxX)};
            double[] zs = {clamp(box.minZ), clamp(box.maxZ)};
            boolean overlaps = box.maxX > 0 && box.minX < 1 && box.maxZ > 0 && box.minZ < 1;
            if (!overlaps) return distance;
            for (double x : xs) for (double z : zs) maxH = Math.max(maxH, heightAt(x, z));
            double allowed = maxH - box.minY;
            if (allowed > distance) return Math.min(allowed, 0.0);
            return distance;
        }
        // 向上：若盒底已在曲面下方（穿入实体），推出到曲面；否则自由移动。
        double pen = maxY - box.minY;
        if (pen > 0) return Math.min(distance, pen);
        return distance;
    }

    /** 水平移动：沿高度场寻找最早接触点（步进定位 + 二分细化），不依赖体素盒。 */
    private double slide(Direction.Axis axis, AABB box, double distance) {
        if (distance == 0) return 0;
        if (box.minY >= maxY - 1e-9) return distance;
        double z0 = box.minZ, z1 = box.maxZ, x0 = box.minX, x1 = box.maxX;
        if (axis == Direction.Axis.X) {
            if (z1 <= 0 || z0 >= 1) return distance;
            z0 = clamp(z0); z1 = clamp(z1);
            double lead = distance > 0 ? x1 : x0;
            if (blockedAt(lead, z0, z1, box.minY, true)) return 0;
            int steps = 8;
            double prev = 0;
            for (int i = 1; i <= steps; i++) {
                double t = distance * i / steps;
                if (blockedAt(lead + t, z0, z1, box.minY, true)) {
                    double lo = prev, hi = t;
                    for (int k = 0; k < 10; k++) {
                        double mid = (lo + hi) * .5;
                        if (blockedAt(lead + mid, z0, z1, box.minY, true)) hi = mid; else lo = mid;
                    }
                    return lo;
                }
                prev = t;
            }
            return distance;
        }
        if (x1 <= 0 || x0 >= 1) return distance;
        x0 = clamp(x0); x1 = clamp(x1);
        double lead = distance > 0 ? z1 : z0;
        if (blockedAt(lead, x0, x1, box.minY, false)) return 0;
        int steps = 8;
        double prev = 0;
        for (int i = 1; i <= steps; i++) {
            double t = distance * i / steps;
            if (blockedAt(lead + t, x0, x1, box.minY, false)) {
                double lo = prev, hi = t;
                for (int k = 0; k < 10; k++) {
                    double mid = (lo + hi) * .5;
                    if (blockedAt(lead + mid, x0, x1, box.minY, false)) hi = mid; else lo = mid;
                }
                return lo;
            }
            prev = t;
        }
        return distance;
    }

    /** 前沿坐标 pos 处，盒宽范围内是否有高于盒底的高度场。 */
    private boolean blockedAt(double pos, double a0, double a1, double bottom, boolean xAxis) {
        if (pos <= 0 || pos >= 1) return false;
        for (int i = 0; i <= 8; i++) {
            double a = a0 + (a1 - a0) * i / 8.0;
            double h = xAxis ? heightAt(pos, a) : heightAt(a, pos);
            if (h > bottom + 1e-7) return true;
        }
        return false;
    }
    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }
    @Override public VoxelShape move(double x, double y, double z) { return fallback.move(x, y, z); }
    @Override public VoxelShape optimize() { return this; }
    @Override public java.util.List<AABB> toAabbs() { return fallback.toAabbs(); }
    @Override public void forAllBoxes(Shapes.DoubleLineConsumer consumer) { fallback.forAllBoxes(consumer); }
}
