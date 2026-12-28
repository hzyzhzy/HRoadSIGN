package com.hzy.lupai.client;

import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.DecorBlockEntity;
import com.hzy.lupai.block.FestivalPoleBlock;
import com.hzy.lupai.block.FestivalPoleBlockEntity;
import com.hzy.lupai.block.RoadStudBlock;
import com.hzy.lupai.block.CopperTextBlock;
import com.hzy.lupai.block.CopperTextBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 装饰方块的远景索引，独立于可被剔除的方块实体缓存。 */
public final class DecorLodIndex {
    record Entry(int x, int y, int z, String id, int facing, float angle, int face, int rot, String dim, String extra) {
        BlockPos pos() { return new BlockPos(x, y, z); }
    }

    private static final Map<Long, Entry> MAP = new HashMap<>();
    private static String boundKey;
    private static boolean dirty;
    private static long lastSaveMs;

    private DecorLodIndex() {}

    private static void bind() {
        String key = SignLodIndex.dataKey();
        if (key.equals(boundKey)) return;
        if (boundKey != null) saveIfDirty();
        boundKey = key;
        MAP.clear();
        dirty = false;
        read(SignLodIndex.dataFile("decor-index.csv"));
    }

    static void remember(DecorBlockEntity be) {
        var level = be.getLevel();
        if (level == null || level != Minecraft.getInstance().level) return;
        bind();
        BlockState st = be.getBlockState();
        Block block = st.getBlock();
        String id;
        int facing, face, rot;
        float angle;
        if (block instanceof RoadStudBlock) {
            id = "road_stud";
            facing = -1;
            face = st.getValue(RoadStudBlock.FACING).ordinal();
            rot = st.getValue(RoadStudBlock.ROT);
            angle = 0f;
        } else if (block instanceof DecorBlock db) {
            id = db.getModelId();
            facing = st.getValue(DecorBlock.FACING).ordinal();
            angle = db.isChevron() ? be.getAngle() : 0f;
            face = -1;
            rot = 0;
        } else {
            return;
        }
        BlockPos p = be.getBlockPos();
        long key = p.asLong();
        Entry old = MAP.get(key);
        if (old != null && old.facing == facing && old.angle == angle && old.face == face
                && old.rot == rot && old.id.equals(id)) return;
        String dim = level.dimension().location().toString();
        MAP.put(key, new Entry(p.getX(), p.getY(), p.getZ(), id, facing, angle, face, rot, dim, ""));
        dirty = true;
    }

    /** 中国结灯杆的远景索引：独立 BE，不与旧装饰共用 remember(DecorBlockEntity) 入口。 */
    static void rememberFestival(FestivalPoleBlockEntity be) {
        var level = be.getLevel();
        if (level == null || level != Minecraft.getInstance().level) return;
        bind();
        BlockState st = be.getBlockState();
        int facing = st.getValue(FestivalPoleBlock.FACING).ordinal();
        BlockPos p = be.getBlockPos();
        long key = p.asLong();
        Entry old = MAP.get(key);
        if (old != null && old.facing == facing && "festival_pole".equals(old.id)) return;
        MAP.put(key, new Entry(p.getX(), p.getY(), p.getZ(), "festival_pole", facing, 0f, -1, 0,
                level.dimension().location().toString(), ""));
        dirty = true;
    }

    /** 七款城市路灯的远景索引；仍写同一份九列记录，旧版本读回的记录不需要迁移。 */
    static void rememberCityLamp(CityLampBlockEntity be) {
        var level = be.getLevel();
        if (level == null || level != Minecraft.getInstance().level) return;
        String id = be.lampId();
        if (!CityLampSpec.isLamp(id)) return;
        BlockState st = be.getBlockState();
        if (!(st.getBlock() instanceof CityLampBlock)) return;
        bind();
        int facing = st.getValue(CityLampBlock.FACING).ordinal();
        // 城市灯不使用贴花旋转，借用这列保存隐藏位，兼容旧索引的默认 0。
        int hidden = be.isAdHidden() ? 1 : 0;
        BlockPos p = be.getBlockPos();
        long key = p.asLong();
        Entry old = MAP.get(key);
        if (old != null && old.facing == facing && old.angle == 0f && old.face == -1
                && old.rot == hidden && id.equals(old.id)) return;
        MAP.put(key, new Entry(p.getX(), p.getY(), p.getZ(), id, facing, 0f, -1, hidden,
                level.dimension().location().toString(), ""));
        dirty = true;
    }

    /** 铜字的远景索引：每个配置哈希与完整文字配置随索引落盘，BE 卸载后仍能恢复对应低清图。 */
    static void rememberCopper(CopperTextBlockEntity be) {
        var level = be.getLevel();
        if (level == null || level != Minecraft.getInstance().level) return;
        bind();
        BlockState st = be.getBlockState();
        if (!(st.getBlock() instanceof CopperTextBlock)) return;
        int facing = st.getValue(CopperTextBlock.FACING).ordinal();
        int rot = st.hasProperty(CopperTextBlock.ROT) ? st.getValue(CopperTextBlock.ROT) : 0;
        String hash = be.config().hash();
        String id = "copper_text:" + hash;
        String extra = be.config().extra();
        BlockPos p = be.getBlockPos();
        long key = p.asLong();
        Entry old = MAP.get(key);
        if (old != null && old.facing == facing && old.rot == rot && id.equals(old.id) && extra.equals(old.extra)) return;
        MAP.put(key, new Entry(p.getX(), p.getY(), p.getZ(), id, facing, 0f, -1, rot,
                level.dimension().location().toString(), extra));
        dirty = true;
    }

    public static void forget(BlockPos p) {
        if (boundKey == null) return;
        if (MAP.remove(p.asLong()) != null) dirty = true;
    }

    static Collection<Entry> all() {
        bind();
        return new ArrayList<>(MAP.values());
    }

    static int size() {
        bind();
        return MAP.size();
    }

    static void load() {
        saveIfDirty();
        boundKey = null;
        MAP.clear();
        dirty = false;
        bind();
    }

    static void logout() {
        saveIfDirty();
        boundKey = null;
        MAP.clear();
        dirty = false;
    }

    static void tickAutoSave() {
        long now = System.currentTimeMillis();
        if (now - lastSaveMs < 20000L) return;
        lastSaveMs = now;
        bind();
        saveIfDirty();
    }

    static int purgeDead(net.minecraft.world.level.Level level) {
        if (level == null) return 0;
        bind();
        List<BlockPos> dead = new ArrayList<>();
        var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double safe = Math.max(16, SignRenderer.viewDistanceBlocks() - 16);
        for (Entry e : MAP.values()) {
            double dx = e.x() + .5 - eye.x, dz = e.z() + .5 - eye.z;
            if (dx * dx + dz * dz > safe * safe) continue;
            BlockPos p = e.pos();
            if (!level.hasChunkAt(p)) continue;
            BlockState st = level.getBlockState(p);
            Block block = st.getBlock();
            boolean valid;
            if (e.id.startsWith("copper_text:")) {
                valid = block instanceof CopperTextBlock && level.getBlockEntity(p) instanceof CopperTextBlockEntity cbe
                        && e.id.equals("copper_text:" + cbe.config().hash());
            } else if (CityLampSpec.isLamp(e.id)) {
                valid = block instanceof CityLampBlock lamp && e.id.equals(lamp.lampId());
            } else {
                valid = e.id.equals("festival_pole")
                        ? block instanceof FestivalPoleBlock
                        : e.id.equals("road_stud")
                        ? block instanceof RoadStudBlock
                        : block instanceof DecorBlock db && e.id.equals(db.getModelId());
            }
            if (!valid) dead.add(p);
        }
        for (BlockPos p : dead) forget(p);
        return dead.size();
    }

    private static void read(Path file) {
        if (!Files.isRegularFile(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] a = line.split(",");
                if (a.length < 9) continue;
                try {
                    int x = Integer.parseInt(a[0].trim());
                    int y = Integer.parseInt(a[1].trim());
                    int z = Integer.parseInt(a[2].trim());
                    String id = a[3].trim();
                    int facing = Integer.parseInt(a[4].trim());
                    float angle = Float.parseFloat(a[5].trim());
                    int face = Integer.parseInt(a[6].trim());
                    int rot = Integer.parseInt(a[7].trim());
                    String dim = a[8].trim();
                    String extra = a.length >= 10 ? a[9].trim() : "";
                    if (id.isEmpty() || dim.isEmpty()) continue;
                    if (facing < -1 || facing > 5 || face < -1 || face > 5 || rot < 0 || rot > 3) continue;
                    MAP.put(BlockPos.asLong(x, y, z), new Entry(x, y, z, id, facing, angle, face, rot, dim, extra));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    static void saveIfDirty() {
        if (!dirty || boundKey == null) return;
        Path file = SignLodIndex.dataFile("decor-index.csv");
        try {
            Files.createDirectories(file.getParent());
            List<String> out = new ArrayList<>(MAP.size() + 1);
            out.add("# lupai decor index: x,y,z,id,facing,angle,face,rot,dimension,extra");
            for (Entry e : MAP.values()) {
                out.add(e.x + "," + e.y + "," + e.z + "," + e.id + "," + e.facing + ","
                        + e.angle + "," + e.face + "," + e.rot + "," + e.dim + "," + e.extra);
            }
            Files.write(file, out, StandardCharsets.UTF_8);
            dirty = false;
        } catch (IOException ignored) {
        }
    }
}
