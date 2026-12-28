package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = Lupai.MOD_ID)
public final class RoadPlacer {
    public static final int MAX_WRITES = 65536;
    public static final int MAX_HISTORY = 16;
    private static final String ORIGINALS = "RoadOriginals";
    private static final Set<ServerLevel> CLEANUP = Collections.newSetFromMap(new WeakHashMap<>());
    private record Saved(BlockState state, CompoundTag entity) {}
    private record Change(BlockPos pos, Saved before, Saved after) {}
    private record Undo(List<RoadData.Segment> before, List<RoadData.Segment> after, List<Change> changes) {}
    private final Map<UUID, Deque<Undo>> history = new HashMap<>();
    private final Map<BlockPos, Saved> originals = new HashMap<>();
    private final Map<BlockPos, Boolean> pending = new LinkedHashMap<>();

    private final Map<BlockPos, BlockState> pendingStates = new HashMap<>();

    // 这部分可能包含容器内容，只写进维度存档，不放进客户端快照。
    void save(CompoundTag root) {
        if (originals.isEmpty() && pending.isEmpty()) return;
        ListTag list = new ListTag();
        Set<BlockPos> positions = new HashSet<>(originals.keySet());
        positions.addAll(pending.keySet());
        for (BlockPos p : positions) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("p", p.asLong());
            Saved old = originals.get(p);
            if (old != null) {
                entry.put("state", NbtUtils.writeBlockState(old.state));
                if (old.entity != null) entry.put("be", old.entity.copy());
            }
            if (pending.containsKey(p)) entry.putBoolean("surface", pending.get(p));
            if (pendingStates.containsKey(p)) entry.put("previousRoad", NbtUtils.writeBlockState(pendingStates.get(p)));
            list.add(entry);
        }
        root.put(ORIGINALS, list);
    }

    void load(CompoundTag root) {
        for (Tag value : root.getList(ORIGINALS, Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            BlockPos p = BlockPos.of(entry.getLong("p"));
            if (entry.contains("state")) originals.put(p, new Saved(
                    NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), entry.getCompound("state")),
                    entry.contains("be") ? entry.getCompound("be") : null));
            if (entry.contains("previousRoad")) pendingStates.put(p, NbtUtils.readBlockState(
                    BuiltInRegistries.BLOCK.asLookup(), entry.getCompound("previousRoad")));
            if (entry.contains("surface")) pending.put(p, entry.getBoolean("surface"));
        }
        root.remove(ORIGINALS);
    }

    void resume(ServerLevel level) { if (!pending.isEmpty()) CLEANUP.add(level); }

    private static Saved read(ServerLevel level, BlockPos p) {
        var be = level.getBlockEntity(p);
        return new Saved(level.getBlockState(p), be == null ? null : be.saveWithFullMetadata());
    }

    private static void write(ServerLevel level, BlockPos p, Saved value) {
        RoadAttachments.writing++;
        try { writeTerrain(level,p,value); } finally { RoadAttachments.writing--; }
    }

    private static void writeTerrain(ServerLevel level, BlockPos p, Saved value) {
        // 避免容器 onRemove 掉出物品后又被撤回复制。
        if (level.getBlockEntity(p) != null) level.removeBlockEntity(p);
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
        if (!level.setBlock(p, value.state, flags) && !level.getBlockState(p).equals(value.state))
            throw new IllegalArgumentException("方块写入失败：" + p.toShortString());
        if (value.entity != null) {
            var be = level.getBlockEntity(p);
            if (be == null) throw new IllegalArgumentException("方块实体恢复失败：" + p.toShortString());
            be.load(value.entity.copy());
            be.setChanged();
            level.sendBlockUpdated(p, value.state, value.state, Block.UPDATE_CLIENTS);
        }
    }

    private static boolean owned(RoadSurfaces.Index index, BlockPos p, BlockState state) {
        if (state.isAir()) return true;
        if (state.getBlock() instanceof RoadSurfaceBlock) return index.shapes().containsKey(p);
        BlockState real = index.realState(p);
        if (real == null || real.getBlock() != state.getBlock()) return false;
        if (real == state) return true;
        for (var prop : real.getProperties()) {
            if (prop == net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN
                    || prop == net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) continue;
            if (!real.getValue(prop).equals(state.getValue(prop))) return false;
        }
        return true;
    }

    private static void check(ServerLevel level, ServerPlayer actor, BlockPos p) {
        if (!level.isInWorldBounds(p) || !level.getWorldBorder().isWithinBounds(p))
            throw new IllegalArgumentException("道路超出世界边界：" + p.toShortString());
        if (!level.isLoaded(p)) throw new IllegalArgumentException("道路跨过未加载区块，请靠近或分段铺设：" + p.toShortString());
        if (actor != null && !level.mayInteract(actor, p)) throw new IllegalArgumentException("道路经过受保护位置：" + p.toShortString());
    }

    static Set<BlockPos> affected(RoadSurfaces.Index old, RoadSurfaces.Index next) {
        Set<BlockPos> positions = new LinkedHashSet<>();
        for (var index : List.of(old, next)) {
            var other = index == old ? next : old;
            index.sections().forEach((segment, section) -> {
                if (!other.sections().containsKey(segment)) {
                    positions.addAll(section.shapes().keySet());
                    positions.addAll(section.air());
                }
            });
        }
        return positions;
    }

    record Preview(BlockPos min, BlockPos max, int affected, int writes, int revision) {}

    void apply(ServerLevel level, ServerPlayer actor, RoadStore store, RoadStore draft) {
        change(level, actor, store, draft, false, null);
    }

    Preview change(ServerLevel level, ServerPlayer actor, RoadStore store, RoadStore draft,
                   boolean preview, Preview expected) {
        return change(level,actor,store,draft,preview,expected,null);
    }

    void turn(ServerLevel level,ServerPlayer actor,BlockPos pos,BlockState state,int dir) {
        check(level,actor,pos);
        if(!actor.mayInteract(level,pos) || level.getBlockState(pos)!=state) throw new IllegalArgumentException("节点已变化或受保护");
        var store=RoadStore.get(level);
        var updated=new ArrayList<RoadData.Segment>();
        boolean connected=false;
        for(var s:store.snapshot().segments()) {
            boolean a=s.a().equals(pos),b=s.b().equals(pos);
            if(!a && !b){updated.add(s);continue;}
            connected=true;
            updated.add(new RoadData.Segment(s.a(),s.b(),a?dir:s.dirA(),b?dir:s.dirB(),s.template(),
                    s.bank(),s.radius(),s.gradeA(),s.gradeB(),s.singleCells(),s.reserved(),s.rail(),s.replace(),s.projectedDeck(),s.gridAligned()));
        }
        var target=state.setValue(RoadNodeBlock.DIRECTION,dir);
        if(!connected) {
            if(!level.setBlock(pos,target,Block.UPDATE_CLIENTS)) throw new IllegalArgumentException("节点转向失败");
            RoadPreservation.updateBlock(level,pos);
            return;
        }
        var draft=store.draft();draft.restoreSegments(updated);
        var rotation=new Change(pos.immutable(),new Saved(state,null),new Saved(target,null));
        change(level,actor,store,draft,false,null,rotation);
        RoadNet.sync(level,actor,false);
    }

    private Preview change(ServerLevel level, ServerPlayer actor, RoadStore store, RoadStore draft,
                           boolean preview, Preview expected, Change rotation) {
        var before = store.snapshot().segments();
        var old = RoadSurfaces.current(level);
        draft.reserveJoints(old);
        var after = draft.snapshot();
        if (before.equals(after.segments())) throw new IllegalArgumentException("路段参数未变化");
        var next = RoadSurfaces.prepare(after, old, true);
        var positions = affected(old, next);
        if (actor != null && positions.size() > MAX_WRITES) throw new IllegalArgumentException("本次改动超过 65536 格，请缩短路段");
        var air = new Saved(Blocks.AIR.defaultBlockState(), null);
        var surface = new Saved(ModBlocks.ROAD_SURFACE.get().defaultBlockState(), null);
        List<Change> changes = new ArrayList<>();
        List<BlockPos> railNodes = new ArrayList<>();
        Map<BlockPos, Boolean> deferred = new LinkedHashMap<>();
        Map<BlockPos, Saved> unchanged = new HashMap<>();
        BlockPos min = null, max = null;
        for (BlockPos p : positions) {
            min = min == null ? p : new BlockPos(Math.min(min.getX(), p.getX()), Math.min(min.getY(), p.getY()), Math.min(min.getZ(), p.getZ()));
            max = max == null ? p : new BlockPos(Math.max(max.getX(), p.getX()), Math.max(max.getY(), p.getY()), Math.max(max.getZ(), p.getZ()));
            boolean was = old.covers(p), now = next.covers(p);
            boolean solid = next.shapes().containsKey(p);
            if (actor == null && now && solid == old.shapes().containsKey(p)) continue;
            if (actor == null && !level.isLoaded(p)) {
                deferred.put(p, old.shapes().containsKey(p));
                continue;
            }
            check(level, actor, p);
            if (pending.containsKey(p)) throw new IllegalArgumentException("请等待区块内旧路面清理完成");
            BlockState state = level.getBlockState(p);
            if (state.getBlock() instanceof RoadNodeBlock) continue;
            if(rotation!=null && !was && now && !state.isAir() && !state.canBeReplaced())
                throw new IllegalArgumentException("转向会覆盖已有方块："+p.toShortString());
            var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            if (RoadRail.node(state) && !solid) continue;
            if (now && (RoadRail.node(state) || id.getNamespace().equals("mtr") && id.getPath().contains("node"))) {
                railNodes.add(p.immutable());
                continue;
            }
            if (was && !owned(old, p, state)) {
                if (actor == null || !now) continue;
                throw new IllegalArgumentException("原路段范围内的方块已被修改：" + p.toShortString());
            }
            BlockState realState = next.realState(p);
            Saved target = now ? (solid ? (realState != null ? new Saved(realState, null) : surface) : air) : originals.getOrDefault(p, air);
            if (actor != null && now && solid && !actor.canUseGameMasterBlocks()
                    && (target.state.getDestroySpeed(level, p) < 0 || target.state.is(Blocks.SPAWNER)
                    || target.state.getBlock() instanceof net.minecraft.world.level.block.GameMasterBlock))
                throw new IllegalArgumentException("模板含受限方块：" + p.toShortString());
            if (target.state.equals(state) || target.state.isAir() && state.isAir()) {
                if (!was && now && !state.isAir()) unchanged.put(p, read(level, p));
                continue;
            }
            if (!owned(old, p, state) && !(state.getBlock() instanceof RoadSurfaceBlock) && state.getDestroySpeed(level, p) < 0)
                throw new IllegalArgumentException("道路经过不可破坏方块：" + p.toShortString());
            if (was && level.getBlockEntity(p) instanceof net.minecraft.world.Container container && !container.isEmpty())
                throw new IllegalArgumentException("请先清空道路上的容器：" + p.toShortString());
            changes.add(new Change(p, read(level, p), target));
        }
        if (!railNodes.isEmpty()) {
            if (actor != null) RoadNet.highlightRailNodes(level, actor, railNodes);
            throw new IllegalArgumentException("道路范围内有轨道节点：" + railNodes.get(0).toShortString()
                    + (railNodes.size() > 1 ? " 等共 " + railNodes.size() + " 个" : "")
                    + "，已高亮 30 秒；请移开节点或改用不覆盖它的范围");
        }
        if(rotation!=null)changes.add(rotation);
        Preview result = new Preview(min, max, positions.size(), changes.size(), changes.hashCode());
        if (preview) return result;
        if (expected != null && !expected.equals(result)) throw new IllegalArgumentException("道路范围或原方块发生变化，请重新预览");
        commit(level, store, draft, next, changes);
        for (Change change : changes) {
            if (change!=rotation && !old.covers(change.pos) && !change.before.state.isAir()
                    && !(change.before.state.getBlock() instanceof RoadSurfaceBlock)) originals.put(change.pos, change.before);
        }
        for (BlockPos p : positions) if (!next.covers(p) && !deferred.containsKey(p)) originals.remove(p);
        originals.putAll(unchanged);
        for (BlockPos p : deferred.keySet()) if (old.realState(p) != null) pendingStates.put(p, old.realState(p));
        pending.putAll(deferred);
        resume(level);
        if (actor != null) {
            var stack = history.computeIfAbsent(actor.getUUID(), k -> new ArrayDeque<>());
            stack.addLast(new Undo(before, after.segments(), List.copyOf(changes)));
            while (stack.size() > MAX_HISTORY) stack.removeFirst();
        }
        return result;
    }

    private static void commit(ServerLevel level, RoadStore store, RoadStore draft, RoadSurfaces.Index next, List<Change> changes) {
        int attempted = 0;
        try {
            for (var c : changes) {
                attempted++;
                write(level, c.pos, c.after);
            }
            // 新方块实体的默认 NBT 由世界生成；撤销仍要拒绝玩家随后改动的内容。
            for (int i = 0; i < changes.size(); i++) {
                var c = changes.get(i);
                if (c.after.state.hasBlockEntity() && c.after.entity == null)
                    changes.set(i, new Change(c.pos, c.before, read(level, c.pos)));
            }
            store.publish(draft);
        } catch (RuntimeException failure) {
            while (attempted > 0) {
                var c = changes.get(--attempted);
                try { write(level, c.pos, c.before); }
                catch (RuntimeException rollback) { Lupai.LOG.error("道路回滚失败：{}", c.pos, rollback); }
            }
            throw failure;
        }
        RoadSurfaces.install(level, next);
        RoadGeometry.install(level,store.snapshot(),next);
        for (Change c : changes) RoadPreservation.updateBlock(level, c.pos);
    }

    boolean undo(ServerLevel level, ServerPlayer actor, RoadStore store) {
        var stack = history.get(actor.getUUID());
        if (stack == null || stack.isEmpty()) return false;
        Undo last = stack.getLast();
        if (!store.snapshot().segments().equals(last.after)) throw new IllegalArgumentException("路网已被其他操作修改，无法安全撤回");
        RoadStore draft = store.draft();
        draft.restoreSegments(last.before);
        var old = RoadSurfaces.current(level);
        var next = RoadSurfaces.prepare(draft.snapshot(), old, true);
        var touched = affected(old, next);
        for (var p : touched) check(level, actor, p);
        List<Change> reverse = new ArrayList<>();
        for (var c : last.changes) {
            if(c.after.state.getBlock() instanceof RoadNodeBlock)check(level,actor,c.pos);
            if (!read(level, c.pos).equals(c.after)) throw new IllegalArgumentException("方块已改变，无法安全撤回：" + c.pos.toShortString());
            reverse.add(new Change(c.pos, c.after, c.before));
        }
        commit(level, store, draft, next, reverse);
        for (var c : reverse) {
            if (!next.covers(c.pos)) originals.remove(c.pos);
            else if (!old.covers(c.pos) && !c.before.state.isAir()) originals.put(c.pos, c.before);
        }
        for (var p : touched) if (!next.covers(p)) originals.remove(p);
        stack.removeLast();
        return true;
    }

    @SubscribeEvent public static void cleanup(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
                || level.getGameTime() % 40 != 0 || !CLEANUP.contains(level)) return;
        RoadStore store = RoadStore.get(level);
        var terrain = store.terrain;
        var index = RoadSurfaces.current(level);
        int left = 512;
        for (var it = terrain.pending.entrySet().iterator(); it.hasNext() && left > 0;) {
            var entry = it.next();
            BlockPos p = entry.getKey();
            if (!level.isLoaded(p)) continue;
            var live = level.getBlockState(p);
            boolean matches = live.isAir() || entry.getValue() && (live.getBlock() instanceof RoadSurfaceBlock
                    || live == terrain.pendingStates.get(p));
            if (!matches || level.getBlockEntity(p) instanceof net.minecraft.world.Container box && !box.isEmpty()) {
                // 不覆盖区块重新加载后发现的玩家方块，保留被覆盖前的存档。
                terrain.pendingStates.remove(p);
                it.remove();
                store.setDirty();
                left--;
                continue;
            }
            if (!index.shapes().containsKey(p)) {
                Saved saved = index.air().contains(p) ? null : terrain.originals.get(p);
                write(level, p, saved == null ? new Saved(Blocks.AIR.defaultBlockState(), null) : saved);
            }
            terrain.pendingStates.remove(p);
            if (!index.covers(p)) terrain.originals.remove(p);
            it.remove();
            store.setDirty();
            left--;
        }
        if (terrain.pending.isEmpty()) CLEANUP.remove(level);
    }

    static LinkedHashMap<BlockPos, BlockState> plan(RoadData.Segment s, RoadData.Template template) {
        var targets = new LinkedHashMap<BlockPos, BlockState>();
        var curve = RoadObjDeformer.curve(s);
        int count = RoadObjDeformer.tiles(curve, template);
        for (int i = 0; i < count; i++) for (var c : template.cells()) {
            var pos = BlockPos.containing(RoadObjDeformer.cellCenter(curve, c, template, i, count).position());
            if (!pos.equals(s.a()) && !pos.equals(s.b())) targets.put(pos, c.state());
        }
        return targets;
    }
}
