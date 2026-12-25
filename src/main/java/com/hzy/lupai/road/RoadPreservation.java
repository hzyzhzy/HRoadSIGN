package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 模组方块与隐形路面在卸载期间的存档保护。
 * 备份写在存档 data/lupai_preserve.dat，不经过 SavedData 重写，因此模组缺席时仍留在存档里。
 * 重装启动时补回缺失方块、方块实体 NBT；非空冲突位置不覆盖，交给服务器日志提示。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID)
public final class RoadPreservation {
    private static final String FILE = "lupai_preserve.dat";
    private static final int FORMAT = 1;
    private record SavedBlock(BlockPos pos, BlockState state, CompoundTag entity) {}
    private static final Map<ResourceLocation, Map<Long, SavedBlock>> DATA = new HashMap<>();
    private static final Map<ResourceKey<Level>, LinkedHashSet<Long>> LOADED = new HashMap<>();
    private static boolean initialized, restoring;
    private static boolean dirty;
    private static int tickAge;

    private RoadPreservation() {}

    public static boolean isLupai(BlockState state) {
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key != null && Lupai.MOD_ID.equals(key.getNamespace());
    }

    private static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(FILE);
    }

    private static long chunkKey(long pos) {
        return ((long) (BlockPos.getX(pos) >> 4) << 32) ^ ((long) (BlockPos.getZ(pos) >> 4) & 0xffffffffL);
    }
    private static long chunkKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    static void load(MinecraftServer server) {
        DATA.clear();
        Path file = path(server);
        if (!Files.isRegularFile(file)) return;
        try {
            CompoundTag root = NbtIo.readCompressed(file.toFile());
            if (root.getInt("format") != FORMAT) {
                Lupai.LOG.warn("[road] 保留文件格式不匹配，未载入：{}", file);
                return;
            }
            CompoundTag levels = root.getCompound("levels");
            for (String dim : levels.getAllKeys()) {
                Map<Long, SavedBlock> map = DATA.computeIfAbsent(new ResourceLocation(dim), k -> new HashMap<>());
                for (Tag raw : levels.getList(dim, Tag.TAG_COMPOUND)) {
                    CompoundTag entry = (CompoundTag) raw;
                    long packed = entry.getLong("pos");
                    BlockPos pos = BlockPos.of(packed);
                    try {
                        BlockState state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), entry.getCompound("state"));
                        if (state == null || state.isAir()) continue;
                        CompoundTag be = entry.contains("be") ? entry.getCompound("be").copy() : null;
                        map.put(packed, new SavedBlock(pos, state, be));
                    } catch (RuntimeException bad) {
                        Lupai.LOG.warn("[road] 跳过无法解析的保留方块：{}", pos, bad);
                    }
                }
            }
        } catch (Exception error) {
            Lupai.LOG.error("[road] 读取模组方块保留文件失败：{}", file, error);
        }
    }

    private static CompoundTag encode() {
        CompoundTag root = new CompoundTag();
        root.putInt("format", FORMAT);
        CompoundTag levels = new CompoundTag();
        for (var entry : DATA.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            ListTag list = new ListTag();
            for (SavedBlock saved : entry.getValue().values()) {
                CompoundTag tag = new CompoundTag();
                tag.putLong("pos", saved.pos.asLong());
                tag.put("state", NbtUtils.writeBlockState(saved.state));
                if (saved.entity != null) tag.put("be", saved.entity.copy());
                list.add(tag);
            }
            levels.put(entry.getKey().toString(), list);
        }
        root.put("levels", levels);
        return root;
    }

    static void flush(MinecraftServer server) {
        if (!dirty) return;
        Path file = path(server);
        Path temp = file.resolveSibling(FILE + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            CompoundTag root = encode();
            NbtIo.writeCompressed(root, temp.toFile());
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException error) {
            Lupai.LOG.error("[road] 写入模组方块保留文件失败：{}", file, error);
        }
    }

    static void updateBlock(ServerLevel level, BlockPos pos) {
        if (!initialized || restoring || level == null || pos == null) return;
        if (!level.isLoaded(pos)) {
            LOADED.computeIfAbsent(level.dimension(), k -> new LinkedHashSet<>())
                    .add(chunkKey(pos.asLong()));
            return;
        }
        ResourceLocation dim = level.dimension().location();
        Map<Long, SavedBlock> map = DATA.computeIfAbsent(dim, k -> new HashMap<>());
        long key = pos.asLong();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return;
        BlockState state = chunk.getBlockState(pos);
        SavedBlock next = null;
        if (isLupai(state)) {
            BlockEntity be = chunk.getBlockEntity(pos);
            next = new SavedBlock(pos.immutable(), state, be == null ? null : be.saveWithFullMetadata());
        }
        SavedBlock old = map.get(key);
        if (next == null ? old != null : old == null || !next.equals(old)) {
            if (next == null) map.remove(key); else map.put(key, next);
            dirty = true;
        }
    }

    static void scanChunk(ServerLevel level, LevelChunk chunk) {
        if (!initialized || restoring) return;
        var cp = chunk.getPos();
        Map<Long, SavedBlock> current = new HashMap<>();
        LevelChunkSection[] sections = chunk.getSections();
        int minY = level.getMinBuildHeight();
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section == null || section.hasOnlyAir() || !section.maybeHas(RoadPreservation::isLupai)) continue;
            int baseY = minY + index * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState state = section.getBlockState(x, y, z);
                if (!isLupai(state)) continue;
                BlockPos pos = new BlockPos(cp.getMinBlockX() + x, baseY + y, cp.getMinBlockZ() + z);
                BlockEntity be = chunk.getBlockEntity(pos);
                current.put(pos.asLong(), new SavedBlock(pos, state, be == null ? null : be.saveWithFullMetadata()));
            }
        }
        ResourceLocation dim = level.dimension().location();
        Map<Long, SavedBlock> map = DATA.computeIfAbsent(dim, k -> new HashMap<>());
        long ck = chunkKey(cp.x, cp.z);
        boolean different = false;
        int oldCount = 0;
        for (Iterator<Map.Entry<Long, SavedBlock>> it = map.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            if (chunkKey(entry.getKey()) != ck) continue;
            oldCount++;
            SavedBlock now = current.get(entry.getKey());
            if (now == null || !now.equals(entry.getValue())) different = true;
            it.remove();
        }
        if (oldCount != current.size()) different = true;
        map.putAll(current);
        if (different) dirty = true;
    }

    private static void scheduleUpdate(ServerLevel level, BlockPos pos) {
        if (!initialized || restoring) return;
        level.getServer().execute(() -> updateBlock(level, pos));
    }

    private static void recordLoaded(ServerLevel level, LevelChunk chunk) {
        LOADED.computeIfAbsent(level.dimension(), k -> new LinkedHashSet<>())
                .add(chunkKey(chunk.getPos().x, chunk.getPos().z));
    }

    @SubscribeEvent public static void chunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        recordLoaded(level, chunk);
        if (initialized && !restoring) scanChunk(level, chunk);
    }

    @SubscribeEvent public static void chunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        if (initialized && !restoring) scanChunk(level, chunk);
        LOADED.computeIfAbsent(level.dimension(), k -> new LinkedHashSet<>())
                .remove(chunkKey(chunk.getPos().x, chunk.getPos().z));
    }

    @SubscribeEvent public static void blockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) scheduleUpdate(level, event.getPos());
    }

    @SubscribeEvent public static void blockBroken(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) scheduleUpdate(level, event.getPos());
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !initialized || restoring) return;
        MinecraftServer server = event.getServer();
        if (++tickAge % 20 == 0) {
            int budget = 2;
            for (ResourceKey<Level> key : new HashSet<>(LOADED.keySet())) {
                if (budget <= 0) break;
                ServerLevel level = server.getLevel(key);
                if (level == null) continue;
                LinkedHashSet<Long> set = LOADED.get(key);
                if (set == null || set.isEmpty()) continue;
                int n = Math.min(2, Math.min(budget, set.size()));
                for (int i = 0; i < n; i++) {
                    Iterator<Long> it = set.iterator();
                    if (!it.hasNext()) break;
                    Long cp = it.next();
                    it.remove();
                    int cx = (int) (cp >> 32);
                    int cz = (int) (long) cp;
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk != null) {
                        set.add(cp);
                        scanChunk(level, chunk);
                    }
                    budget--;
                }
            }
        }
        if (tickAge % 100 == 0) flush(server);
    }

    private static void restoreLevel(ServerLevel level) {
        Map<Long, SavedBlock> entries = DATA.get(level.dimension().location());
        if (entries == null || entries.isEmpty()) return;
        int restored = 0, conflicts = 0, kept = 0;
        List<BlockPos> blocked = new ArrayList<>();
        for (SavedBlock saved : new ArrayList<>(entries.values())) {
            BlockPos pos = saved.pos;
            level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
            BlockState current = level.getBlockState(pos);
            if (current.equals(saved.state)) {
                BlockEntity be = level.getBlockEntity(pos);
                if (saved.entity != null && be != null && !be.saveWithFullMetadata().equals(saved.entity)) {
                    be.load(saved.entity.copy());
                    be.setChanged();
                    level.sendBlockUpdated(pos, saved.state, saved.state, Block.UPDATE_CLIENTS);
                    restored++;
                } else {
                    kept++;
                }
                continue;
            }
            if (!current.isAir() && current.getBlock() != saved.state.getBlock()) {
                conflicts++;
                if (blocked.size() < 8) blocked.add(pos);
                continue;
            }
            level.setBlock(pos, saved.state, Block.UPDATE_ALL);
            BlockEntity be = level.getBlockEntity(pos);
            if (saved.entity != null && be != null) {
                be.load(saved.entity.copy());
                be.setChanged();
                level.sendBlockUpdated(pos, saved.state, saved.state, Block.UPDATE_CLIENTS);
            }
            restored++;
        }
        RoadSurfaces.clear(level);
        RoadSurfaces.rebuild(level, RoadStore.get(level).snapshot());
        if (conflicts > 0) {
            Lupai.LOG.warn("[road] 模组方块恢复：{} 个已恢复，{} 个原本一致，{} 个位置已有其他方块未覆盖：{}",
                    restored, kept, conflicts, blocked);
        } else {
            Lupai.LOG.info("[road] 模组方块保留检查：恢复 {} 个，{} 个一致", restored, kept);
        }
    }

    static void restoreAll(MinecraftServer server) {
        restoring = true;
        try {
            for (ServerLevel level : server.getAllLevels()) restoreLevel(level);
        } finally {
            restoring = false;
        }
        initialized = true;
    }

    @SubscribeEvent public static void serverStarted(ServerStartedEvent event) {
        if (initialized) return;
        load(event.getServer());
        try {
            restoreAll(event.getServer());
        } catch (RuntimeException error) {
            initialized = true;
            restoring = false;
            Lupai.LOG.error("[road] 启动时恢复模组方块失败，保留文件仍在存档中", error);
        }
    }

    @SubscribeEvent public static void serverStopping(ServerStoppingEvent event) {
        if (!initialized) return;
        MinecraftServer server = event.getServer();
        restoring = true;
        try {
            for (var entry : LOADED.entrySet()) {
                ServerLevel level = server.getLevel(entry.getKey());
                if (level == null) continue;
                for (Long cp : entry.getValue()) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow((int) (cp >> 32), (int) (long) cp);
                    if (chunk != null) scanChunk(level, chunk);
                }
            }
            flush(server);
        } catch (RuntimeException error) {
            Lupai.LOG.warn("[road] 关闭时扫描模组方块失败，尝试写入已知记录", error);
            flush(server);
        } finally {
            restoring = false;
            initialized = false;
            dirty = false;
            LOADED.clear();
            DATA.clear();
        }
    }

    /** 供测试核对：返回指定位置的保留记录。 */
    static SavedBlock savedAt(ResourceLocation dimension, BlockPos pos) {
        Map<Long, SavedBlock> map = DATA.get(dimension);
        return map == null ? null : map.get(pos.asLong());
    }
}
