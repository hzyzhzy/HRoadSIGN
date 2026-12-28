package com.hzy.lupai.road;

import com.hzy.lupai.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.*;

import static com.hzy.lupai.road.RoadObjDeformer.*;

public final class RoadSurfaces {
    public static final int N = 8;
    private static final Section EMPTY_SECTION = new Section(Map.of(), Set.of(), Map.of(), Map.of(), Map.of());
    private static final Map<Level, Index> INDEX = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Index clientIndex;
    private static volatile Map<BlockPos, Block> attachments = Map.of();
    public static void attached(Map<BlockPos, Block> blocks) { attachments = blocks; }
    public static boolean isAttached(BlockPos pos) { return attachments.containsKey(pos); }

    record Section(Map<BlockPos, VoxelShape> shapes, Set<BlockPos> air, Map<BlockPos, BlockState> reals,
                   Map<BlockPos, BlockState> originals, Map<Long, BlockPos> carriers) {}
    record Index(Map<RoadData.Segment, Section> sections, Map<BlockPos, VoxelShape> shapes, Set<BlockPos> air,
                 Map<BlockPos, BlockState> reals, Map<BlockPos, BlockState> originals) {
        boolean covers(BlockPos p) { return shapes.containsKey(p) || air.contains(p); }
        BlockState realState(BlockPos p) { return originals.get(p); }
    }

    public static BlockState originalState(BlockGetter level, BlockPos pos) {
        if (level == null || pos == null) return null;
        Index index = level instanceof ServerLevel server ? current(server) : INDEX.get(level);
        if (index == null) return null;
        BlockState real = index.reals.get(pos);
        return real != null ? real : index.originals.get(pos);
    }

    /** 需要真实世界方块承载语义的模板状态（BlockEntity、门/容器、MTR 站台与门类）。 */
    public static boolean isMaterialized(BlockState state) {
        if (state == null || state.isAir()) return false;
        Block block = state.getBlock();
        if (block instanceof RoadSurfaceBlock || block instanceof RoadNodeBlock) return false;
        if (state.hasBlockEntity() || block instanceof EntityBlock) return true;
        if (block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock
                || block instanceof LeverBlock || block instanceof ButtonBlock || block instanceof BedBlock) return true;
        var id = BuiltInRegistries.BLOCK.getKey(block);
        if ("mtr".equals(id.getNamespace())) {
            String path = id.getPath();
            return path.startsWith("platform") || path.contains("door") || path.contains("button")
                    || path.contains("lift") || path.contains("escalator") || path.contains("ticket")
                    || path.contains("barrier");
        }
        return false;
    }

    static Index prepare(RoadData.Snapshot snapshot, Index previous, boolean server) {
        Map<String, RoadData.Template> templates = new HashMap<>();
        for (var t : snapshot.templates()) templates.put(t.name(), t);
        Map<RoadData.Segment, Section> sections = new LinkedHashMap<>();
        Map<BlockPos, VoxelShape> shapes = new HashMap<>();
        Set<BlockPos> air = new HashSet<>();
        Map<BlockPos, BlockState> reals = new HashMap<>();
        Map<BlockPos, BlockState> originals = new HashMap<>();
        for (var segment : snapshot.segments()) {
            var template = templates.get(segment.template());
            if (template == null) continue;
            if (segment.replace() == RoadReplaceMode.NONE) {
                sections.put(segment, EMPTY_SECTION);
                continue;
            }
            Section section = previous == null ? null : previous.sections.get(segment);
            if (section == null) section = build(segment, template, server);
            sections.put(segment, section);
            section.shapes.forEach((p, shape) -> shapes.merge(p, shape, Shapes::or));
            air.addAll(section.air);
            section.reals.forEach(reals::putIfAbsent);
            section.originals.forEach(originals::putIfAbsent);
        }
        air.removeAll(shapes.keySet());
        originals.putAll(reals);
        return new Index(sections, shapes, air, reals, originals);
    }

    public static BlockPos carrier(RoadCurve curve, RoadData.Cell cell, RoadData.Template template, int tile, int count) {
        if (cell.state().getBlock() instanceof DoorBlock && cell.state().getValue(DoorBlock.HALF)
                == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) {
            // 原版门只会在正下方寻找另一半，不能让两半沿倾斜法线独立取整。
            return BlockPos.containing(vertex(curve, cell, template, .5, -.5, .5, tile, count)).above();
        }
        return BlockPos.containing(cellCenter(curve, cell, template, tile, count).position());
    }

    static Section build(RoadData.Segment segment, RoadData.Template template, boolean server) {
        RoadCurve curve = curve(segment);
        int count = tiles(curve, template);
        if ((long) count * template.cells().size() > RoadPlacer.MAX_WRITES * 2L)
            throw new IllegalArgumentException("模板平铺量过大，请缩短路段或缩小截面");
        if (segment.singleCells()) return singleCells(segment, template, curve, count, server);
        Map<BlockPos, long[]> masks = new HashMap<>();
        Set<BlockPos> air = new HashSet<>();
        Map<BlockPos, BlockState> reals = new HashMap<>();
        Map<BlockPos, BlockState> originals = new HashMap<>();
        Map<BlockPos, Map<BlockState, Integer>> votes = new HashMap<>();
        Map<BlockPos, BlockState> matCenters = new HashMap<>();
        Direction f = template.forward(), r = f.getClockWise();
        var view = new RoadTemplateView(template);
        double stretch = curve.length() / count / template.length();
        long budget = (long) RoadPlacer.MAX_WRITES * N * N * N * 2;
        for (var cell : template.cells()) {
            var state = cell.state();
            if (state == null || state.isAir()) {
                if (server && segment.replace() == RoadReplaceMode.ALL) for (int tile = 0; tile < count; tile++) {
                    // 节点落在方块中心，单点采样会刚好落在纵向格线，舍入后漏挖相邻格。
                    for (double z = .25; z < 1; z += .5) {
                        var frame = vertexPlacement(curve, cell, template, .5, .5, z, tile, count);
                        for (double x = -.25; x < .5; x += .5) {
                            air.add(BlockPos.containing(frame.position().add(frame.right().scale(x))));
                        }
                    }
                }
                continue;
            }
            if (state.getBlock() instanceof RoadNodeBlock || state.getBlock() instanceof RoadSurfaceBlock) continue;
            if (isMaterialized(state)) for (int tile = 0; tile < count; tile++) {
                BlockPos cp = BlockPos.containing(cellCenter(curve, cell, template, tile, count).position());
                matCenters.putIfAbsent(cp, state);
            }
            // 模板不应在世界原点读取邻居或加载区块。
            var boxes = state.getCollisionShape(view, view.pos(cell)).toAabbs();
            double seat = view.supportOffset(cell);
            for (AABB b : boxes) {
                double rx = along(r, b.getCenter().x - .5, b.getCenter().z - .5) + .5;
                double rz = along(f, b.getCenter().x - .5, b.getCenter().z - .5) + .5;
                double w = r.getAxis() == Direction.Axis.X ? b.getXsize() : b.getZsize();
                double d = f.getAxis() == Direction.Axis.X ? b.getXsize() : b.getZsize();
                double h = b.getYsize();
                if (!(w > 0 && d > 0 && h > 0 && w <= 32 && d <= 32 && h <= 64))
                    throw new IllegalArgumentException("模板碰撞盒尺寸异常");
                int nx = (int) Math.ceil(w * N), ny = (int) Math.ceil(h * N);
                int nz = Math.max(1, (int) Math.ceil(d * stretch * N - 1e-9));
                budget -= (long) count * nx * ny * nz;
                if (budget < 0) throw new IllegalArgumentException("路段碰撞采样量过大，请分段铺设");
                for (int tile = 0; tile < count; tile++) for (int iz = 0; iz < nz; iz++) {
                    double z = rz + ((iz + .5) / nz - .5) * d;
                    var frame = vertexPlacement(curve, cell, template, rx, b.minY + seat, z, tile, count);
                    Vec3 up = frame.up().scale(h / ny);
                    for (int ix = 0; ix < nx; ix++) {
                        Vec3 p = frame.position().add(frame.right().scale(((ix + .5) / nx - .5) * w));
                        for (int iy = 0; iy < ny; iy++) {
                            double x = p.x + up.x * (iy + .5), y = p.y + up.y * (iy + .5), vz = p.z + up.z * (iy + .5);
                            BlockPos pos = BlockPos.containing(x, y, vz);
                            votes.computeIfAbsent(pos, key -> new HashMap<>()).merge(state, 1, Integer::sum);
                            long[] mask = masks.computeIfAbsent(pos, key -> new long[N]);
                            if (masks.size() > RoadPlacer.MAX_WRITES) throw new IllegalArgumentException("路段占用格数超限");
                            int mx = (int) ((x - pos.getX()) * N), my = (int) ((y - pos.getY()) * N);
                            int mz = (int) ((vz - pos.getZ()) * N);
                            mask[Math.min(mz, N - 1)] |= 1L << (Math.min(mx, N - 1) + Math.min(my, N - 1) * N);
                        }
                    }
                }
            }
        }
        BlockState fallback = ModBlocks.ROAD_SURFACE.get().defaultBlockState();
        for (var entry : votes.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState best = null;
            int bestCount = -1;
            for (var vote : entry.getValue().entrySet()) {
                BlockState st = vote.getKey();
                if (isMaterialized(st)) continue;
                if (vote.getValue() > bestCount) { bestCount = vote.getValue(); best = st; }
            }
            BlockState mat = matCenters.get(pos);
            if (mat != null) originals.put(pos, mat);
            else originals.put(pos, best != null ? best : fallback);
        }
        for (var entry : matCenters.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!masks.containsKey(pos)) continue;
            originals.put(pos, entry.getValue());
            reals.put(pos, entry.getValue());
        }
        Map<BlockPos, VoxelShape> shapes = new HashMap<>();
        masks.forEach((p, mask) -> shapes.put(p, new RoadSmoothShape(mask)));
        for (var p : reals.keySet()) shapes.putIfAbsent(p, Shapes.empty());
        air.removeAll(shapes.keySet());
        return new Section(shapes, air, reals, originals, Map.of());
    }

    private static long key(RoadData.Cell c, RoadData.Template t, int tile) {
        return BlockPos.asLong(c.x(), c.y(), c.z() + tile * t.length());
    }

    public static BlockPos lookup(RoadData.Segment s, int x, int y, int station) {
        var idx = clientIndex;
        var section = idx == null ? null : idx.sections.get(s);
        return section == null ? null : section.carriers.get(BlockPos.asLong(x,y,station));
    }

    public static BlockPos clientCarrier(RoadData.Segment segment, RoadCurve curve, RoadData.Cell c,
                                         RoadData.Template t, int tile, int count) {
        if (segment.replace() == RoadReplaceMode.NONE) return BlockPos.containing(cellCenter(curve, c, t, tile, count).position());
        var index = clientIndex;
        if (index != null && segment.singleCells()) {
            var section = index.sections.get(segment);
            if (section != null) return section.carriers.get(key(c,t,tile));
        }
        return BlockPos.containing(cellCenter(curve,c,t,tile,count).position());
    }

    private record Slot(long id,Vec3 center) {}
    private static BlockPos makeRoom(BlockPos start,Vec3 center, RoadData.Segment segment, Set<BlockPos> reserved,
            Map<BlockPos,Slot> movable,Map<Long,BlockPos> carriers,Map<BlockPos,BlockState> states,Map<BlockPos,VoxelShape> shapes) {
        var queue=new ArrayDeque<BlockPos>();var parent=new HashMap<BlockPos,BlockPos>();
        // 起点是请求者，不占用实际格；只有普通格可以参加换位。
        var root=segment.a();queue.add(root);parent.put(root,root);
        while(!queue.isEmpty() && parent.size()<=512) {
            var src=queue.removeFirst();var origin=src.equals(root)?center:movable.get(src).center();
            var p=src.equals(root)?start:BlockPos.containing(origin);
            BlockPos free=null;double nearest=2.26;
            for(var q:BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,1,1))) {
                double d=q.distToCenterSqr(origin);
                if(d>=2.26 || reserved.contains(q) || q.equals(root) || q.equals(segment.b()) || parent.containsKey(q))continue;
                if(!states.containsKey(q)) {if(d<nearest){free=q.immutable();nearest=d;}}
                else if(movable.containsKey(q)) {var next=q.immutable();parent.put(next,src);queue.addLast(next);}
            }
            if(free==null)continue;
            while(!src.equals(root)) {
                var moved=movable.remove(src);movable.put(free,moved);carriers.put(moved.id(),free);
                states.put(free,states.remove(src));shapes.put(free,shapes.remove(src));
                free=src;src=parent.get(src);
            }
            return free;
        }
        return null;
    }

    private static Section singleCells(RoadData.Segment segment, RoadData.Template t, RoadCurve curve, int count, boolean server) {
        Map<BlockPos, BlockState> states = new LinkedHashMap<>(), real = new HashMap<>();
        Map<Long, BlockPos> carriers = new HashMap<>();
        Map<BlockPos, VoxelShape> shapes = new HashMap<>();
        Set<BlockPos> air = new HashSet<>(), reserved = new HashSet<>(segment.reserved());
        boolean collectAir = server && segment.replace() == RoadReplaceMode.ALL;
        Set<BlockPos> coverage = collectAir ? new HashSet<>() : null;
        var view = new RoadTemplateView(t);
        var movable=new HashMap<BlockPos,Slot>();
        // 双格门和容器先占位，普通格只能在曲面中心附近寻找空位。
        for (int pass = 0; pass < 3; pass++) for (var c : t.cells()) {
            var state = c.state();
            if (state == null || state.getBlock() instanceof RoadNodeBlock || state.getBlock() instanceof RoadSurfaceBlock) continue;
            boolean door = state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF);
            if ((door ? 0 : isMaterialized(state) ? 1 : 2) != pass) continue;
            for (int tile = 0; tile < count; tile++) {
                Vec3 center = cellCenter(curve,c,t,tile,count).position();
                BlockPos p = BlockPos.containing(center);
                // 范围替换要覆盖模板格的整个变形体积，只处理中心落点会在弯曲和模板边界处漏格，
                // 残留的旧方块还会让曲面按“邻格非空气”错误剔面。
                if (collectAir) coverCells(curve, c, t, tile, count, coverage::add);
                if (state.isAir()) { if (collectAir) air.add(p); continue; }
                if (door && state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF)
                        == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER)
                    p = BlockPos.containing(vertex(curve,c,t,.5,-.5,.5,tile,count)).above();
                if (states.containsKey(p) || reserved.contains(p) || p.equals(segment.a()) || p.equals(segment.b())) {
                    if (door) throw new IllegalArgumentException("双格结构重叠，请调整弯曲半径或坡度：" + p.toShortString());
                    BlockPos best = null;
                    double distance = 2.26;
                    for (var q : BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,1,1))) {
                        double d = q.distToCenterSqr(center);
                        if (d < distance && !states.containsKey(q) && !reserved.contains(q) && !q.equals(segment.a()) && !q.equals(segment.b())) {
                            best = q.immutable(); distance = d;
                        }
                    }
                    if(best==null)best=makeRoom(p,center,segment,reserved,movable,carriers,states,shapes);
                    if (best == null) throw new IllegalArgumentException("弯道内侧过密，无法独立放置方块：" + p.toShortString());
                    p = best;
                }
                if (state.getBlock() instanceof ChestBlock && view.getBlockState(view.pos(c).above()).isAir()) reserved.add(p.above());
                states.put(p,state);
                if (pass < 2) real.put(p,state);
                long id=key(c,t,tile);
                carriers.put(id,p);
                if(pass==2)movable.put(p,new Slot(id,center));
                shapes.put(p,Shapes.block());
            }
        }
        RoadDeckCover.match(segment,t,curve,count,view,carriers,states,shapes,reserved);
        if (collectAir) air.addAll(coverage);
        air.removeAll(states.keySet());
        return new Section(shapes, air, real, states, carriers);
    }

    /** 模板格经曲线变形后的凸六面体体积覆盖到的全部方块格（贴边不算，避免清掉范围外邻格）。 */
    private static void coverCells(RoadCurve curve, RoadData.Cell cell, RoadData.Template t,
                                   int tile, int count, java.util.function.Consumer<BlockPos> out) {
        Vec3[] v = new Vec3[8];
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        BlockPos first = null;
        boolean same = true;
        for (int i = 0; i < 8; i++) {
            v[i] = vertex(curve, cell, t, (i & 1), ((i >> 1) & 1), ((i >> 2) & 1), tile, count);
            minX = Math.min(minX, v[i].x); maxX = Math.max(maxX, v[i].x);
            minY = Math.min(minY, v[i].y); maxY = Math.max(maxY, v[i].y);
            minZ = Math.min(minZ, v[i].z); maxZ = Math.max(maxZ, v[i].z);
            BlockPos bp = BlockPos.containing(v[i]);
            if (i == 0) first = bp;
            else if (!bp.equals(first)) same = false;
        }
        if (same && maxX - minX <= 1.0001 && maxY - minY <= 1.0001 && maxZ - minZ <= 1.0001) {
            out.accept(first);
            return;
        }
        int x0 = (int) Math.floor(minX), x1 = (int) Math.ceil(maxX) - 1;
        int y0 = (int) Math.floor(minY), y1 = (int) Math.ceil(maxY) - 1;
        int z0 = (int) Math.floor(minZ), z1 = (int) Math.ceil(maxZ) - 1;
        if (x1 < x0) x1 = x0;
        if (y1 < y0) y1 = y0;
        if (z1 < z0) z1 = z0;
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++)
            if (hexTouchesCell(v, x, y, z)) out.accept(new BlockPos(x, y, z));
    }

    /** 分离轴测试：凸六面体（模板格的 8 个变形顶点）是否与方块格 AABB 有正体积重叠。 */
    private static boolean hexTouchesCell(Vec3[] v, int bx, int by, int bz) {
        double cx = bx + .5, cy = by + .5, cz = bz + .5;
        if (!overlapAxis(v, 1, 0, 0, cx, cy, cz)
                || !overlapAxis(v, 0, 1, 0, cx, cy, cz)
                || !overlapAxis(v, 0, 0, 1, cx, cy, cz)) return false;
        int[][] faces = {{0, 2, 4}, {1, 3, 5}, {0, 1, 4}, {2, 3, 6}, {0, 1, 2}, {4, 5, 6}};
        for (int[] f : faces) {
            Vec3 a = v[f[0]], b = v[f[1]], c = v[f[2]];
            double ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
            double wx = c.x - a.x, wy = c.y - a.y, wz = c.z - a.z;
            double nx = uy * wz - uz * wy, ny = uz * wx - ux * wz, nz = ux * wy - uy * wx;
            if (nx * nx + ny * ny + nz * nz > 1e-18 && !overlapAxis(v, nx, ny, nz, cx, cy, cz)) return false;
        }
        for (int i = 0; i < 8; i++) for (int bit = 1; bit <= 4; bit <<= 1) {
            int j = i ^ bit;
            if (j < i) continue;
            double ex = v[j].x - v[i].x, ey = v[j].y - v[i].y, ez = v[j].z - v[i].z;
            if (ex * ex + ey * ey + ez * ez < 1e-18) continue;
            if (!overlapAxis(v, 0, -ez, ey, cx, cy, cz)
                    || !overlapAxis(v, ez, 0, -ex, cx, cy, cz)
                    || !overlapAxis(v, -ey, ex, 0, cx, cy, cz)) return false;
        }
        return true;
    }

    private static boolean overlapAxis(Vec3[] v, double ax, double ay, double az, double cx, double cy, double cz) {
        double len = Math.sqrt(ax * ax + ay * ay + az * az);
        if (len < 1e-12) return true;
        ax /= len; ay /= len; az /= len;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (Vec3 p : v) {
            double d = p.x * ax + p.y * ay + p.z * az;
            if (d < min) min = d;
            if (d > max) max = d;
        }
        double c = cx * ax + cy * ay + cz * az;
        double r = .5 * (Math.abs(ax) + Math.abs(ay) + Math.abs(az));
        return Math.min(max, c + r) - Math.max(min, c - r) > 1e-6;
    }

    static Index installed(ServerLevel level) { return INDEX.get(level); }

    static Index current(ServerLevel level) {
        Index index = INDEX.get(level);
        if (index == null) {
            index = prepare(RoadStore.get(level).snapshot(), null, true);
            install(level, index);
            RoadGeometry.install(level,RoadStore.get(level).snapshot(),index);
        }
        return index;
    }

    static void install(Level level, Index index) {
        INDEX.put(level, index);
        if (!(level instanceof ServerLevel)) clientIndex = index;
    }
    public static void clear(Level level) {
        RoadGeometry.clear(level);
        INDEX.remove(level);
        if (!(level instanceof ServerLevel)) clientIndex = null;
    }

    public static boolean needsCurvedRefresh(BlockState oldState, BlockState newState) {
        if (oldState == newState) return false;
        if (oldState.isAir() != newState.isAir()) return true;
        if (oldState.getBlock() != newState.getBlock()) return true;
        var block = oldState.getBlock();
        if (block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock
                || block instanceof LeverBlock || block instanceof ButtonBlock) {
            for (var property : oldState.getProperties()) {
                if (property == net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN
                        || property == net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) {
                    if (newState.hasProperty(property) && !oldState.getValue(property).equals(newState.getValue(property))) return true;
                }
            }
        }
        return false;
    }

    public static boolean hideVanillaRender(BlockPos pos, BlockState state) {
        if (pos == null || state == null || state.isAir() || state.getBlock() instanceof RoadSurfaceBlock) return false;
        if (attachments.get(pos) == state.getBlock()) return true;
        Index idx = clientIndex;
        BlockState expected = idx == null ? null : idx.originals.get(pos);
        return expected != null && expected.getBlock() == state.getBlock();
    }

    public static RoadData.Segment clientSegment(BlockPos p) {
        var idx = clientIndex;
        if (idx == null) return null;
        if (isAttached(p)) p = p.below();
        if (!idx.originals.containsKey(p)) return null;
        for (var e : idx.sections.entrySet()) if (e.getValue().originals.containsKey(p)) return e.getKey();
        return null;
    }

    static boolean hitSegment(ServerLevel level, BlockPos a, BlockPos b, BlockPos hit) {
        for (var e : current(level).sections.entrySet()) {
            var s = e.getKey();
            if (!(s.a().equals(a) && s.b().equals(b) || s.b().equals(a) && s.a().equals(b))) continue;
            var part = e.getValue();
            for (var p : BlockPos.betweenClosed(hit.offset(-1,-1,-1), hit.offset(1,1,1)))
                if (part.originals.containsKey(p) || part.air.contains(p)) return true;
            if (s.replace() != RoadReplaceMode.ALL) return nearCurve(level, s, hit);
        }
        return false;
    }

    private static boolean nearCurve(ServerLevel level, RoadData.Segment s, BlockPos hit) {
        RoadData.Template t = null;
        for (var candidate : RoadStore.get(level).snapshot().templates())
            if (candidate.name().equals(s.template())) { t = candidate; break; }
        if (t == null) return false;
        var curve = RoadObjDeformer.curve(s);
        double radius = t.width() * .5 + 2.5, height = t.height() + 2.5;
        for (int i = 0; i <= 96; i++) {
            var p = curve.point(i / 96.0, 0);
            if (Math.abs(hit.getX() + .5 - p.x) <= radius && Math.abs(hit.getZ() + .5 - p.z) <= radius
                    && Math.abs(hit.getY() + .5 - p.y) <= height) return true;
        }
        return false;
    }

    public static Set<BlockPos> originalPositions(BlockGetter level) {
        Index idx = level instanceof ServerLevel server ? current(server) : INDEX.get(level);
        return idx == null ? Collections.emptySet() : idx.originals.keySet();
    }
    public static void rebuild(Level level, RoadData.Snapshot snapshot) {
        var next = prepare(snapshot, INDEX.get(level), level instanceof ServerLevel);
        install(level, next);
        RoadGeometry.install(level,snapshot,next);
    }

    public static VoxelShape shape(BlockGetter level, BlockPos pos) {
        Index index = level instanceof ServerLevel server ? current(server) : INDEX.get(level);
        return index == null ? Shapes.empty() : index.shapes.getOrDefault(pos, Shapes.empty());
    }
}
