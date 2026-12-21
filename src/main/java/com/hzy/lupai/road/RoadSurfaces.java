package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
  * 把模板沿道路曲线体素化为每格 1/8 精度的裁剪碰撞形状。
  * 同一路段在服务端和客户端用同一纯算法计算，不依赖方块实体。
 */
public final class RoadSurfaces {
    public static final int N = 8;
    private static final double STEP = 1.0 / N;

    private static final class GridShape extends ArrayVoxelShape {
        GridShape(BitSetDiscreteVoxelShape bits, double[] coords) {
            super(bits, coords, coords, coords);
        }
    }

    private static final class Section {
        final Map<BlockPos, VoxelShape> shapes = new HashMap<>();
    }

    /** 每个世界的每个路段一张形状表，按路段键隔离。 */
    private record Key(BlockPos a, BlockPos b) {
    }

    private static final Map<Level, Map<Key, Section>> INDEX = new WeakHashMap<>();
    private static final double[] COORDS = coords();

    private RoadSurfaces() {
    }

    private static double[] coords() {
        double[] c = new double[N + 1];
        for (int i = 0; i <= N; i++) c[i] = i * STEP;
        return c;
    }

    public static boolean isAir(BlockState state) {
        return state == null || state.isAir();
    }

    /** 该模板方块是否参与裁剪碰撞；鱼骨线永远不参与。 */
    public static boolean collides(BlockState state) {
        if (isAir(state)) return false;
        var id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id == null || !(id.getPath().equals("fishbone_line_a") || id.getPath().equals("fishbone_line_b"));
    }

    private static List<AABB> boxes(BlockGetter level, BlockState state, BlockPos pos) {
        if (!collides(state)) return List.of();
        VoxelShape shape;
        try {
            shape = state.getCollisionShape(level, pos);
        } catch (RuntimeException ignored) {
            return List.of(new AABB(0, 0, 0, 1, 1, 1));
        }
        if (shape == null || shape.isEmpty()) return List.of();
        return shape.toAabbs();
    }

    /**
      * 生成一个路段的裁剪形状表。键是目标世界方块坐标，值是该格内的微体素形状。
      * 模板坐标：+X 为行进方向右侧、+Y 向上、+Z 为行进方向；沿路按模板长度平铺。
     */
    public static Map<BlockPos, VoxelShape> build(BlockGetter level, RoadData.Segment s, RoadData.Template template) {
        Map<BlockPos, long[]> bits = voxels(level, s, template);
        Map<BlockPos, VoxelShape> out = new LinkedHashMap<>();
        bits.forEach((pos, mask) -> out.put(pos.immutable(), shape(mask)));
        return out;
    }

    private static VoxelShape shape(long[] mask) {
        RoadSmoothShape smooth = new RoadSmoothShape(mask);
        if (!smooth.empty()) return smooth;
        BitSetDiscreteVoxelShape b = new BitSetDiscreteVoxelShape(N, N, N);
        boolean any = false;
        for (int iz = 0; iz < N; iz++) for (int iy = 0; iy < N; iy++) for (int ix = 0; ix < N; ix++) {
            int bit = ix + iy * N + iz * N * N;
            if ((mask[bit >>> 6] & (1L << (bit & 63))) != 0) {
                b.fill(ix, iy, iz);
                any = true;
            }
        }
        return any ? new GridShape(b, COORDS) : Shapes.empty();
    }

    private static Map<BlockPos, long[]> voxels(BlockGetter level, RoadData.Segment s, RoadData.Template template) {
        Map<BlockPos, long[]> out = new HashMap<>();
        if (template == null || template.cells().isEmpty()) return out;
        RoadCurve curve = RoadCurve.between(
                Vec3.atBottomCenterOf(s.a()).add(0, 0.125, 0),
                Vec3.atBottomCenterOf(s.b()).add(0, 0.125, 0),
                s.dirA(), s.dirB(), s.bank(), s.radius(), s.gradeA(), s.gradeB());
        double len = curve.length();
        if (len < 1e-6) return out;
        int tiles = Math.max(1, (int) Math.ceil(len / Math.max(1, template.length())));
        double width = template.width();
        int length = template.length();
        BlockPos samplePos = BlockPos.ZERO;
        for (RoadData.Cell cell : template.cells()) {
            List<AABB> boxes = boxes(level, cell.state(), samplePos);
            if (boxes.isEmpty()) continue;
            for (AABB box : boxes) {
                double x0 = Math.max(0, box.minX), x1 = Math.min(1, box.maxX);
                double y0 = Math.max(0, box.minY), y1 = Math.min(1, box.maxY);
                double z0 = Math.max(0, box.minZ), z1 = Math.min(1, box.maxZ);
                if (x1 <= x0 || y1 <= y0 || z1 <= z0) continue;
                int nx = Math.max(1, (int) Math.ceil((x1 - x0) * N));
                int ny = Math.max(1, (int) Math.ceil((y1 - y0) * N));
                for (int tile = 0; tile < tiles; tile++) {
                    // 每模板格内的 z 采样数按其映射到世界后的长度决定，避免长路段漏格。
                    double tileLen = len / tiles;
                    int nz = Math.max(1, (int) Math.ceil(tileLen / length * (z1 - z0) * N));
                    for (int ix = 0; ix < nx; ix++) for (int iy = 0; iy < ny; iy++) for (int iz = 0; iz < nz; iz++) {
                        double vx = x0 + (ix + 0.5) / nx * (x1 - x0);
                        double vy = y0 + (iy + 0.5) / ny * (y1 - y0);
                        double vz = z0 + (iz + 0.5) / nz * (z1 - z0);
                        double right = (cell.x() + vx) - width * 0.5;
                        double t = (tile + (cell.z() + vz) / length) / tiles;
                        if (t < 0 || t > 1 || right < -10000 || right > 10000) continue;
                        Vec3 p = curve.point(t, right);
                        double wy = p.y + cell.y() + vy;
                        int bx = (int) Math.floor(p.x), by = (int) Math.floor(wy), bz = (int) Math.floor(p.z);
                        if (by < -2048 || by > 4095) continue;
                        double fx = p.x - bx, fy = wy - by, fz = p.z - bz;
                        int mx = Math.min(N - 1, (int) (fx * N)), my = Math.min(N - 1, (int) (fy * N)), mz = Math.min(N - 1, (int) (fz * N));
                        BlockPos pos = new BlockPos(bx, by, bz);
                        long[] mask = out.computeIfAbsent(pos, k -> new long[8]);
                        int bit = mx + my * N + mz * N * N;
                        mask[bit >>> 6] |= 1L << (bit & 63);
                    }
                }
            }
        }
        return out;
    }

    /** 服务端铺设后写入该路段的形状。 */
    public static void put(Level level, RoadData.Segment s, Map<BlockPos, VoxelShape> shapes) {
        Section sec = new Section();
        sec.shapes.putAll(shapes);
        index(level).put(new Key(s.a(), s.b()), sec);
    }

    public static void remove(Level level, BlockPos a, BlockPos b) {
        Map<Key, Section> m = INDEX.get(level);
        if (m != null) m.remove(new Key(a, b));
    }

    public static void clear(Level level) {
        INDEX.remove(level);
    }

    /** 客户端收到权威快照后按同一算法重建全部形状。 */
    public static void rebuild(Level level, RoadData.Snapshot snapshot) {
        Map<Key, Section> rebuilt = new HashMap<>();
        Map<String, RoadData.Template> templates = new HashMap<>();
        for (RoadData.Template t : snapshot.templates()) templates.put(t.name(), t);
        for (RoadData.Segment s : snapshot.segments()) {
            RoadData.Template t = templates.get(s.template());
            if (t != null) {
                Section sec = new Section();
                sec.shapes.putAll(build(level, s, t));
                rebuilt.put(new Key(s.a(), s.b()), sec);
            }
        }
        INDEX.put(level, rebuilt);
    }

    private static Map<Key, Section> index(Level level) {
        return INDEX.computeIfAbsent(level, k -> new HashMap<>());
    }

    /** 一个位置可能同时被多条路段覆盖，形状取并集。 */
    public static VoxelShape shape(BlockGetter level, BlockPos pos) {
        if (!(level instanceof Level l)) return Shapes.empty();
        Map<Key, Section> m = INDEX.get(l);
        if (m == null && l instanceof net.minecraft.server.level.ServerLevel server) {
            // 服务器重载或首次碰撞查询时按已持久化的路段重建形状索引。
            rebuild(server, RoadStore.get(server).snapshot());
            m = INDEX.get(l);
        }
        if (m == null) return Shapes.empty();
        VoxelShape out = Shapes.empty();
        for (Section sec : m.values()) {
            VoxelShape sh = sec.shapes.get(pos);
            if (sh != null) out = out == Shapes.empty() ? sh : Shapes.or(out, sh);
        }
        return out;
    }
}
