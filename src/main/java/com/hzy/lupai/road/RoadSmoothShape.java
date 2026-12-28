package com.hzy.lupai.road;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 保留真实占用网格供裁剪和并集使用；仅连续实心柱的顶面使用插值。 */
final class RoadSmoothShape extends ArrayVoxelShape {
    private static final int N = RoadSurfaces.N;
    private static final double EPS = 1e-7;
    private static final double[] LOCAL = coords(0);
    private final BitSetDiscreteVoxelShape grid;
    private final double[] height;
    private final double ox, oy, oz;

    RoadSmoothShape(long[] mask) {
        this(bits(mask), 0, 0, 0, null);
    }

    private RoadSmoothShape(BitSetDiscreteVoxelShape grid, double x, double y, double z, double[] heights) {
        super(grid, x == 0 ? LOCAL : coords(x), y == 0 ? LOCAL : coords(y), z == 0 ? LOCAL : coords(z));
        this.grid = grid;
        ox = x; oy = y; oz = z;
        height = heights == null ? heights(grid) : heights;
    }

    private static double[] coords(double offset) {
        double[] c = new double[N + 1];
        for (int i = 0; i <= N; i++) c[i] = offset + i / (double) N;
        return c;
    }

    private static BitSetDiscreteVoxelShape bits(long[] mask) {
        BitSetDiscreteVoxelShape grid = new BitSetDiscreteVoxelShape(N, N, N);
        for (int z = 0; z < N; z++) {
            for (long row = mask[z]; row != 0; row &= row - 1) {
                int bit = Long.numberOfTrailingZeros(row);
                grid.fill(bit % N, bit / N, z);
            }
        }
        return grid;
    }

    private static double[] heights(BitSetDiscreteVoxelShape grid) {
        double[] heights = new double[N * N];
        for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            int y = 0;
            while (y < N && grid.isFull(x, y, z)) y++;
            heights[x + z * N] = y / (double) N;
            // 不把墙脚和路面之间的高度突变插值成可攀爬的斜坡。
            if ((x>0 && Math.abs(heights[x-1+z*N]-heights[x+z*N])>.25)
                    || (z>0 && Math.abs(heights[x+(z-1)*N]-heights[x+z*N])>.25)) return new double[0];
            for (; y < N; y++) if (grid.isFull(x, y, z)) return new double[0];
        }
        return heights;
    }

    void accumulate(long[] mask) {
        for(int z=0;z<N;z++) for(int y=0;y<N;y++) for(int x=0;x<N;x++)
            if(grid.isFull(x,y,z)) mask[z]|=1L<<(x+y*N);
    }

    double heightAt(double x, double z) {
        double fx = Math.max(0, Math.min(N - 1, x * N - .5));
        double fz = Math.max(0, Math.min(N - 1, z * N - .5));
        int i = (int) fx, j = (int) fz;
        int k = Math.min(i + 1, N - 1), l = Math.min(j + 1, N - 1);
        double tx = fx - i, tz = fz - j;
        double a = height[i + j * N] * (1 - tx) + height[k + j * N] * tx;
        double b = height[i + l * N] * (1 - tx) + height[k + l * N] * tx;
        return a * (1 - tz) + b * tz;
    }

    VoxelShape contact(AABB box) {
        if (height.length == 0 || box.maxY <= oy || box.minY >= oy + 1) return this;
        // 载具只读碰撞盒，不调用 collide。用相同的轮迹覆盖范围求最高接触点。
        double top = 1 + collide(Direction.Axis.Y, box.move(0, oy + 1 - box.minY, 0), -1);
        if (top <= EPS) return net.minecraft.world.phys.shapes.Shapes.empty();
        if (top >= 1 - EPS && grid.isFull(0, N-1, 0) && grid.isFull(N-1, N-1, N-1)) return this;
        return net.minecraft.world.phys.shapes.Shapes.box(0, 0, 0, 1, top, 1).move(ox,oy,oz);
    }

    @Override public double collide(Direction.Axis axis, AABB box, double distance) {
        if (height.length == 0 || distance == 0 || (axis == Direction.Axis.Y && distance > 0))
            return super.collide(axis, box, distance);
        if (axis != Direction.Axis.Y) return slide(axis == Direction.Axis.X, box, distance);
        double x0 = Math.max(0, box.minX - ox), x1 = Math.min(1, box.maxX - ox);
        double z0 = Math.max(0, box.minZ - oz), z1 = Math.min(1, box.maxZ - oz);
        if (x1 <= x0 || z1 <= z0 || box.minY + distance >= oy + 1 || box.minY < oy - EPS) return distance;
        // 双线性分片的最大值还可能在查询矩形内部的采样点上。
        double h = 0;
        for (int i = -1; i <= N; i++) {
            double x = i < 0 ? x0 : i == N ? x1 : (i + .5) / N;
            if (x < x0 || x > x1) continue;
            for (int j = -1; j <= N; j++) {
                double z = j < 0 ? z0 : j == N ? z1 : (j + .5) / N;
                if (z >= z0 && z <= z1) h = Math.max(h, heightAt(x, z));
            }
        }
        if (h == 0 || box.minY < oy + h - .125 - EPS) return distance;
        if (box.minY < oy + h) return 0;
        return Math.max(distance, Math.min(0, oy + h - box.minY));
    }

    private double slide(boolean xAxis, AABB box, double distance) {
        if (box.maxY <= oy + EPS || box.minY >= oy + 1 - EPS) return distance;
        double low = Math.max(0, xAxis ? box.minZ - oz : box.minX - ox);
        double high = Math.min(1, xAxis ? box.maxZ - oz : box.maxX - ox);
        if (high <= low) return distance;
        boolean positive = distance > 0;
        double lead = xAxis ? (positive ? box.maxX : box.minX) - ox : (positive ? box.maxZ : box.minZ) - oz;
        double start = positive ? Math.max(0, lead) : Math.min(1, lead);
        double end = positive ? Math.min(1, lead + distance) : Math.max(0, lead + distance);
        if (positive ? end <= start : end >= start) return distance;
        double bottom = Math.max(0, box.minY - oy) + EPS;
        double allowed = distance;
        for (int j = -1; j <= N; j++) {
            double side = j < 0 ? low : j == N ? high : (j + .5) / N;
            if (side < low || side > high) continue;
            double prev = start, h = xAxis ? heightAt(start, side) : heightAt(side, start);
            if (h > bottom) {
                if (start != lead || lead == 0 || lead == 1) return start - lead;
                continue;
            }
            // 固定横向坐标后，每两个采样中心之间高度呈线性变化。
            for (int k = 0; k <= N; k++) {
                double x = k == N ? end : (positive ? k + .5 : N - k - .5) / N;
                if (positive ? x <= prev || x > end : x >= prev || x < end) continue;
                double next = xAxis ? heightAt(x, side) : heightAt(side, x);
                if (next > bottom) {
                    double hit = prev + (x - prev) * (bottom - h) / (next - h) - lead;
                    allowed = positive ? Math.min(allowed, hit) : Math.max(allowed, hit);
                    break;
                }
                prev = x; h = next;
            }
        }
        return allowed;
    }

    @Override public VoxelShape move(double x, double y, double z) {
        return new RoadSmoothShape(grid, ox + x, oy + y, oz + z, height);
    }

    @Override public VoxelShape optimize() { return this; }
}
