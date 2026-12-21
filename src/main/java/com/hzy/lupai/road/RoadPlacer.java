package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
  * 服务端道路铺设与撤回。
  * <p>实心模板格经 {@link RoadSurfaces} 沿曲线裁剪为每格 1/8 精度的形状，写入不可见、无方块实体的
  * {@link RoadSurfaceBlock} 承重方块；模板里的空气格显式写为空气（隧道不会实心）。
  * 节点锚点和其他道路节点永不被覆盖。每次铺设保存被改格子的原状态与方块实体 NBT，
  * 撤回时原样写回。历史只保存在服务器内存中。</p>
 */
public final class RoadPlacer {

    public static final int MAX_WRITES = 65536;
    public static final int MAX_HISTORY = 16;

    /** 铺设/撤回所需的最小世界接口，正常游戏由 {@link ServerWorld} 包装真实服务端世界。 */
    interface World {
        ResourceKey<Level> dimension();
        boolean outside(BlockPos pos);
        boolean loaded(BlockPos pos);
        BlockState get(BlockPos pos);
        boolean isNode(BlockPos pos, BlockState state);
        boolean isSurface(BlockState state);
        boolean isAir(BlockState state);
        CompoundTag entity(BlockPos pos);
        void put(BlockPos pos, BlockState state);
        void putSurface(BlockPos pos);
        void putAir(BlockPos pos);
        void installShapes(BlockPos a, BlockPos b, Map<BlockPos, VoxelShape> shapes);
        void removeShapes(BlockPos a, BlockPos b);
        /** 在 put 之后写回方块实体 NBT 并通知客户端。 */
        void restoreEntity(BlockPos pos, CompoundTag nbt);
    }

    private static final class ServerWorld implements World {
        private final ServerLevel level;

        ServerWorld(ServerLevel level) {
            this.level = level;
        }

        @Override public ResourceKey<Level> dimension() { return level.dimension(); }
        @Override public boolean outside(BlockPos pos) { return level.isOutsideBuildHeight(pos); }
        @Override public boolean loaded(BlockPos pos) { return level.isLoaded(pos); }
        @Override public BlockState get(BlockPos pos) { return level.getBlockState(pos); }
        @Override public boolean isNode(BlockPos pos, BlockState state) { return state.getBlock() instanceof RoadNodeBlock; }
        @Override public boolean isSurface(BlockState state) { return state.getBlock() instanceof RoadSurfaceBlock; }
        @Override public boolean isAir(BlockState state) { return state.isAir(); }
        @Override public void put(BlockPos pos, BlockState state) { level.setBlock(pos, state, Block.UPDATE_ALL); }
        @Override public void putSurface(BlockPos pos) { level.setBlock(pos, com.hzy.lupai.block.ModBlocks.ROAD_SURFACE.get().defaultBlockState(), Block.UPDATE_ALL); }
        @Override public void putAir(BlockPos pos) { level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL); }
        @Override public void installShapes(BlockPos a, BlockPos b, Map<BlockPos, VoxelShape> shapes) {
            RoadSurfaces.put(level, new RoadData.Segment(a, b, 0, 0, "", 0, 0, 0, 0), shapes);
        }
        @Override public void removeShapes(BlockPos a, BlockPos b) { RoadSurfaces.remove(level, a, b); }

        @Override public CompoundTag entity(BlockPos pos) {
            BlockEntity be = level.getBlockEntity(pos);
            return be == null ? null : be.saveWithFullMetadata();
        }

        @Override public void restoreEntity(BlockPos pos, CompoundTag nbt) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) return;
            be.load(nbt.copy());
            be.setChanged();
            BlockState state = level.getBlockState(pos);
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL);
        }
    }

    private record Entry(BlockPos pos, BlockState state, CompoundTag nbt) {
    }

    private record Record(ResourceKey<Level> dimension, List<Entry> entries, BlockPos a, BlockPos b) {
    }

    private static final Map<UUID, Deque<Record>> HISTORY = new HashMap<>();
    private static final UUID SYSTEM = new UUID(0L, 0L);

    /** 兼容旧接口：无玩家归属时记在系统键下。 */
    public static int place(ServerLevel level, RoadData.Segment s, RoadData.Template template) {
        return place(level, SYSTEM, s, template);
    }

    /** 以发起玩家身份铺设，便于随后用同一 UUID 撤回。 */
    public static int place(ServerLevel level, UUID player, RoadData.Segment s, RoadData.Template template) {
        if (template == null || template.cells().isEmpty() || s.template().isEmpty()) return 0;
        Map<BlockPos, VoxelShape> shapes = RoadSurfaces.build(level, s, template);
        List<BlockPos> airs = airTargets(s, template);
        return apply(new ServerWorld(level), player, s, template, shapes, airs);
    }

    static synchronized int apply(World world, UUID player, RoadData.Segment s, RoadData.Template template,
                                  Map<BlockPos, VoxelShape> shapes, List<BlockPos> airs) {
        LinkedHashMap<BlockPos, Entry> originals = new LinkedHashMap<>();
        Map<BlockPos, Integer> kinds = new HashMap<>();
        for (Map.Entry<BlockPos, VoxelShape> e : shapes.entrySet()) {
            BlockPos pos = e.getKey();
            if (e.getValue().isEmpty() || world.outside(pos) || !world.loaded(pos)) continue;
            BlockState old = world.get(pos);
            if (world.isNode(pos, old) || world.isSurface(old)) continue;
            originals.put(pos, new Entry(pos.immutable(), old, save(world, pos, old)));
            kinds.put(pos, 1);
        }
        for (BlockPos pos : airs) {
            if (originals.containsKey(pos) || world.outside(pos) || !world.loaded(pos)) continue;
            BlockState old = world.get(pos);
            if (world.isNode(pos, old) || world.isAir(old)) continue;
            originals.put(pos, new Entry(pos.immutable(), old, save(world, pos, old)));
            kinds.put(pos, 2);
        }
        if (originals.isEmpty() && shapes.isEmpty()) return 0;
        if (originals.size() > MAX_WRITES) {
            throw new IllegalArgumentException("本次铺设超过 " + MAX_WRITES + " 格上限，请缩短路段或缩小模板");
        }
        for (Entry entry : originals.values()) {
            int kind = kinds.get(entry.pos);
            if (kind == 1) world.putSurface(entry.pos);
            else world.putAir(entry.pos);
        }
        world.installShapes(s.a(), s.b(), shapes);
        Deque<Record> history = HISTORY.computeIfAbsent(player == null ? SYSTEM : player, key -> new ArrayDeque<>());
        history.addLast(new Record(world.dimension(), List.copyOf(originals.values()), s.a().immutable(), s.b().immutable()));
        while (history.size() > MAX_HISTORY) history.removeFirst();
        return originals.size();
    }

    private static CompoundTag save(World world, BlockPos pos, BlockState old) {
        CompoundTag nbt = world.entity(pos);
        return nbt == null ? null : nbt.copy();
    }

    /**
      * 纯计算铺设计划（用于干跑）：返回每个目标世界坐标应写入的模板状态，空气格同样在计划中。
      * 并不代表直接放置原方块；实际铺设以 {@link RoadSurfaces} 的裁剪形状为准。
     */
    static LinkedHashMap<BlockPos, BlockState> plan(RoadData.Segment s, RoadData.Template template) {
        RoadCurve curve = curve(s);
        int stations = stations(curve);
        double width = template.width();
        int length = template.length();
        List<List<RoadData.Cell>> sections = sections(template);
        LinkedHashMap<BlockPos, BlockState> targets = new LinkedHashMap<>();
        for (int i = 0; i < stations; i++) {
            double t = (i + 0.5) / stations;
            int section = Math.min(length - 1, (int) (t * length));
            for (RoadData.Cell cell : sections.get(section)) {
                double right = cell.x() + 0.5 - width * 0.5;
                Vec3 p = curve.point(t, right);
                BlockPos pos = new BlockPos((int) Math.floor(p.x), (int) Math.floor(p.y + cell.y() + 0.5), (int) Math.floor(p.z));
                if (pos.equals(s.a()) || pos.equals(s.b())) continue;
                targets.put(pos, cell.state());
                if (targets.size() > MAX_WRITES) {
                    throw new IllegalArgumentException("本次铺设超过 " + MAX_WRITES + " 格上限，请缩短路段或缩小模板");
                }
            }
        }
        return targets;
    }

    /** 模板里显式空气格在当前路段上的世界坐标（隧道挖空用），排除两端节点锚点。 */
    static List<BlockPos> airTargets(RoadData.Segment s, RoadData.Template template) {
        LinkedHashSet<BlockPos> out = new LinkedHashSet<>();
        RoadCurve curve = curve(s);
        int stations = stations(curve);
        double width = template.width();
        int length = template.length();
        List<List<RoadData.Cell>> sections = sections(template);
        for (int i = 0; i < stations; i++) {
            double t = (i + 0.5) / stations;
            int section = Math.min(length - 1, (int) (t * length));
            for (RoadData.Cell cell : sections.get(section)) {
                if (!RoadSurfaces.isAir(cell.state())) continue;
                double right = cell.x() + 0.5 - width * 0.5;
                Vec3 p = curve.point(t, right);
                BlockPos pos = new BlockPos((int) Math.floor(p.x), (int) Math.floor(p.y + cell.y() + 0.5), (int) Math.floor(p.z));
                if (pos.equals(s.a()) || pos.equals(s.b())) continue;
                out.add(pos);
                if (out.size() > MAX_WRITES) throw new IllegalArgumentException("本次铺设超过 " + MAX_WRITES + " 格上限，请缩短路段或缩小模板");
            }
        }
        return List.copyOf(out);
    }

    private static RoadCurve curve(RoadData.Segment s) {
        return RoadCurve.between(
                Vec3.atBottomCenterOf(s.a()).add(0, 0.125, 0),
                Vec3.atBottomCenterOf(s.b()).add(0, 0.125, 0),
                s.dirA(), s.dirB(), s.bank(), s.radius(), s.gradeA(), s.gradeB());
    }

    private static int stations(RoadCurve curve) {
        if (curve.length() > 4096) throw new IllegalArgumentException("路段过长，无法一次完成铺设（上限 4096 格）");
        return Math.max(1, (int) Math.ceil(curve.length()));
    }

    private static List<List<RoadData.Cell>> sections(RoadData.Template template) {
        List<List<RoadData.Cell>> sections = new ArrayList<>(template.length());
        for (int z = 0; z < template.length(); z++) sections.add(new ArrayList<>());
        for (RoadData.Cell cell : template.cells()) sections.get(cell.z()).add(cell);
        return sections;
    }

    /** 撤回该玩家在当前维度最近一次铺设：恢复原方块与方块实体 NBT，并移除本次铺设的形状。 */
    public static boolean undo(ServerLevel level, UUID player) {
        return undo(new ServerWorld(level), player);
    }

    static synchronized boolean undo(World world, UUID player) {
        Deque<Record> history = HISTORY.get(player);
        if (history == null) return false;
        Record record = null;
        var it = history.descendingIterator();
        while (it.hasNext()) {
            Record candidate = it.next();
            if (candidate.dimension().equals(world.dimension())) {
                record = candidate;
                it.remove();
                break;
            }
        }
        if (record == null) return false;
        world.removeShapes(record.a, record.b);
        List<Entry> entries = record.entries();
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry entry = entries.get(i);
            if (!world.loaded(entry.pos)) continue;
            world.put(entry.pos, entry.state);
            if (entry.nbt != null) world.restoreEntity(entry.pos, entry.nbt);
        }
        return true;
    }
}
