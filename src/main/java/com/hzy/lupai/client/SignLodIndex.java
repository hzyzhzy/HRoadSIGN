package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.block.GantryBlockEntity;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.HexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
  * 路牌位置索引（客户端）。
  * <p>
  * 方块实体只存在于已加载的区块里。LevelRenderer 渲染方块实体时，
  * 除了 globalBlockEntities 那一小撮，其余全部来自 visibleSections ——
  * 而 visibleSections 是按视距筛出来的。所以视距设小（比如 2 区块 = 32 格）时，
  * 32 格外的区块里根本没有 BE 对象，getViewDistance() 写多大都轮不到，
  * 牌子会直接消失。
  * <p>
  * 所以这里把见过的牌子位置存盘，之后即使区块卸载、甚至退出游戏再进，
  * 也能在 {@link SignLodRenderer} 里按记录继续画低模。
  * 记的是"见过的地方"，不是凭空推测。
  * <p>
  * 按世界分开存：一个单机存档和一个服务器不是同一个世界，牌子位置当然也不通用。
  * 之前所有世界共用 config/lupai/sign-index.csv 一个文件，结果换个存档就看见
  * 上个存档的远景粗模。现在按 worldKey 分目录（和 howtogo 同一套约定）：
  * <pre>
  * config/lupai/sp_&lt;存档名&gt;/sign-index.csv     单机存档
  * config/lupai/mp_&lt;服务器地址&gt;/sign-index.csv   联机服务器
  * </pre>
  * 单机用 IntegratedServer.getWorldData().getLevelName()（就是存档文件夹名），
  * 联机用 ServerData.ip（地址，不是显示名 —— 显示名随时能改，改了不该丢数据）。
 */
public final class SignLodIndex {

    enum Kind { SMALL, BIG, POSTER, POSTER2, SIGNAL, GANTRY, SCREEN }

    record Entry(int x, int y, int z, int facing, Kind kind, String dim, int flags, byte[] slots, byte[] bgs) {
        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }
    }

    private static final Map<String, Map<Long, Entry>> MAP = new HashMap<>();
    private static final byte[] EMPTY = new byte[0];
    private static net.minecraft.client.multiplayer.ClientLevel currentLevel;
    private static Map<Long, Entry> current;
    private static boolean dirty = false;
    private static long lastSaveMs = 0L;

    /** 当前索引绑定在哪一个世界（sp_/mp_ 前缀）；null = 还没绑定 */
    private static String boundKey = null;
    /** 已经打过日志的 key，避免每帧刷屏 */
    private static String loggedKey = null;

    private SignLodIndex() {
    }

    private static long key(BlockPos p) {
        return p.asLong();
    }

    /** 当前世界的存储路径：config/lupai/&lt;worldKey&gt;/sign-index.csv */
    private static Path file() {
        String k = boundKey == null ? "unknown" : boundKey;
        return FMLPaths.GAMEDIR.get().resolve("config").resolve("lupai")
                .resolve(k).resolve("sign-index.csv");
    }

    /**
      * 算出当前世界标识。
      * <p>
      * 单机：sp_<存档名>；联机：mp_<地址>；两者都取不到（正退世界）→ unknown。
      * 注意联机用地址而不是显示名：显示名可以随时改，而数据不该因为改个备注就换目录。
     */
    private static String currentWorldKey() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.isLocalServer() && mc.getSingleplayerServer() != null) {
                return "sp_" + safe(mc.getSingleplayerServer().getWorldData().getLevelName());
            }
            ServerData sd = mc.getCurrentServer();
            if (sd != null && sd.ip != null && !sd.ip.isBlank()) {
                return "mp_" + safe(sd.ip);
            }
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 取世界标识失败", t);
        }
        return "unknown";
    }

    /** 目录名清洗：只挡 Windows 非法字符，中文照留（存档名基本是中文） */
    private static String safe(String s) {
        if (s == null || s.isBlank()) return "unknown";
        String r = s.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (r.isBlank()) return "unknown";
        return r.length() > 96 ? r.substring(0, 96) : r;
    }

    /**
      * 世界变了就把上一个世界的存掉、再读新世界的。
      * <p>
      * 懒绑定：每帧调用只是一次字符串比较。这样退世界、直连换服务器、重进存档全都不需要额外事件。
     */
    private static void ensureBound() {
        var level = Minecraft.getInstance().level;
        if (level == currentLevel && current != null && boundKey != null && !"unknown".equals(boundKey)) return;
        String k = currentWorldKey();
        if (!k.equals(boundKey)) {
            if (boundKey != null) saveIfDirty();
            boundKey = k;
            MAP.clear();
            dirty = false;
            readFrom(file());
        }
        currentLevel = level;
        String dim = level == null ? "minecraft:overworld" : level.dimension().location().toString();
        current = MAP.computeIfAbsent(dim, ignored -> new HashMap<>());
        if (!k.equals(loggedKey)) {
            loggedKey = k;
            Lupai.LOG.info("[lupai] 索引换世界: {} → {}（本世界已记 {} 块牌）",
                    k, file(), current.size());
        }
    }

    /** BE 每次渲染时调一次；内容没变就直接返回，开销只有一次哈希 */
    public static void remember(SignBlockEntity be) {
        if (!(be.getBlockState().getBlock() instanceof SignBlock sb)) return;
        int flags = be.getPosterRatio() | be.getPosterRatio2() << 2;
        if (!be.getExitCode().isBlank()) flags |= 16 | be.getExitCorner() << 5;
        if (!be.getExitCode2().isBlank()) flags |= 64 | be.getExitCorner2() << 7;
        Kind kind = switch (sb.kind()) {
            case BIG -> Kind.BIG;
            case POSTER -> Kind.POSTER;
            case POSTER2 -> Kind.POSTER2;
            default -> Kind.SMALL;
        };
        if (kind == Kind.SMALL) flags = sb instanceof com.hzy.lupai.block.RegionalSignBlock r ? r.style.code << 12 : 0;
        remember(be, kind, be.getFacing(), flags, 0);
    }

    private static byte slot(BlockEntity be, int i) {
        if (be instanceof TrafficLightBlockEntity pole) return (byte) pole.getSlot(i);
        GantryBlockEntity g = (GantryBlockEntity) be;
        int kind = g.getKind(i);
        if (kind == GantryBlockEntity.KIND_POSTER_EXIT && g.getExitCode(i).isBlank()) kind = GantryBlockEntity.KIND_POSTER;
        return (byte) (kind | g.getSize(i) << 2 | g.getExitCorner(i) << 5);
    }


    private static final Map<String, Integer> BG_CACHE = new HashMap<>();

    /** 背景色：优先 NBT 的 Bgs；老存档/未保存过 Bgs 的牌从牌面布局文件 L 行补读（按 poster 名缓存）。 */
    private static int bgOf(GantryBlockEntity g, int i) {
        int bg = g.getBg(i);
        if (bg != 0) return bg;
        String name = g.getPosterName(i);
        if (name == null || name.isEmpty()) return 0;
        Integer hit = BG_CACHE.get(name);
        if (hit != null) return hit;
        int v = 0;
        try {
            String base = name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
            java.nio.file.Path f = com.hzy.lupai.poster.PosterLibrary.dir().resolve(base + ".lupai.txt");
            if (java.nio.file.Files.isRegularFile(f)) {
                for (String line : java.nio.file.Files.readAllLines(f, java.nio.charset.StandardCharsets.UTF_8)) {
                    if (line.startsWith("L\t")) {
                        String[] a = line.split("\t");
                        if (a.length >= 2) v = Math.floorMod(Integer.parseInt(a[1].trim()), 6);
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        BG_CACHE.put(name, v);
        return v;
    }

    static void remember(BlockEntity be, Kind kind, int facing, int flags, int count) {
        if (be.getLevel() == null || be.getLevel() != Minecraft.getInstance().level) return;
        ensureBound();
        BlockPos p = be.getBlockPos();
        Entry old = current.get(key(p));
        if (old != null && old.facing == facing && old.kind == kind && old.flags == flags && old.slots.length == count) {
            int i = 0;
            while (i < count && old.slots[i] == slot(be, i)) i++;
            boolean sameBg = true;
            if (be instanceof GantryBlockEntity g) {
                for (int k = 0; k < count; k++) {
                    if (old.bgs == null || k >= old.bgs.length || old.bgs[k] != (byte) bgOf(g, k)) { sameBg = false; break; }
                }
            }
            if (i == count && sameBg) return;
        }
        byte[] slots = count == 0 ? EMPTY : new byte[count];
        for (int i = 0; i < count; i++) slots[i] = slot(be, i);
        byte[] bgs = count == 0 ? EMPTY : new byte[count];
        if (be instanceof GantryBlockEntity g) {
            for (int i = 0; i < count; i++) bgs[i] = (byte) bgOf(g, i);
        }
        String dim = currentLevel.dimension().location().toString();
        current.put(key(p), new Entry(p.getX(), p.getY(), p.getZ(), facing, kind, dim, flags, slots, bgs));
        dirty = true;
    }

    public static void forget(BlockPos p) {
        if (current.remove(key(p)) != null) dirty = true;
    }

    /**
      * 清理「位置上的路牌已经被拆掉」的条目。
      * <p>
      * 以前 {@link #forget} 全库一次都没有被调用过，
      * 于是拆掉的牌子永远留在索引里：实测玩家存档里积了 187 条
      * （150 条 big），而世界里只有零星几块牌 ——
      * 远处就画出一大堆「幽灵大牌粗模」，看起来像「明明只有一个大牌却生成一堆」。
      * <p>
      * 只清理「区块已加载」的条目：未加载区块读不到方块，
      * 一律当成「还在」，否则会把远处真实的牌子误删、粗模凭空消失。
      *
      * @return 清掉的条目数
     */
    public static int purgeDead(net.minecraft.world.level.Level level) {
        if (level == null) return 0;
        ensureBound();
        List<net.minecraft.core.BlockPos> dead = new ArrayList<>();
        var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double safe = Math.max(16, SignRenderer.viewDistanceBlocks() - 16);
        for (Entry e : current.values()) {
            double dx = e.x() + .5 - eye.x, dz = e.z() + .5 - eye.z;
            if (dx * dx + dz * dz > safe * safe) continue;
            net.minecraft.core.BlockPos p = new net.minecraft.core.BlockPos(e.x(), e.y(), e.z());
            if (!level.hasChunkAt(p)) continue;
            net.minecraft.world.level.block.state.BlockState st = level.getBlockState(p);
            boolean valid = switch (e.kind) {
                case GANTRY -> st.getBlock() instanceof com.hzy.lupai.block.GantryBlock;
                case SCREEN -> st.getBlock() instanceof com.hzy.lupai.block.HighwayInfoScreenBlock;
                case SIGNAL -> st.getBlock() instanceof com.hzy.lupai.block.TrafficLightBlock;
                default -> st.getBlock() instanceof SignBlock;
            };
            if (!valid) dead.add(p);
        }
        for (net.minecraft.core.BlockPos p : dead) forget(p);
        return dead.size();
    }

    public static Collection<Entry> all() {
        ensureBound();
        return new ArrayList<>(current.values());
    }

    public static int size() {
        ensureBound();
        return current.size();
    }

    static String dataKey() {
        ensureBound();
        return boundKey;
    }

    static Path dataFile(String name) {
        ensureBound();
        return file().resolveSibling(name);
    }

    /** 进世界时重新绑定（上一个世界的数据先落盘，不会串到新世界） */
    public static void load() {
        saveIfDirty();
        boundKey = null;
        ensureBound();
    }

    static void logout() {
        saveIfDirty();
        currentLevel = null;
        current = null;
        boundKey = null;
        MAP.clear();
    }

    /** 真正读文件 */
    private static void readFrom(Path f) {
        if (!Files.isRegularFile(f)) return;
        try {
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] a = line.split(",");
                if (a.length < 6) continue;
                try {
                    int x = Integer.parseInt(a[0].trim());
                    int y = Integer.parseInt(a[1].trim());
                    int z = Integer.parseInt(a[2].trim());
                    int facing = Integer.parseInt(a[3].trim());
                    boolean big = Boolean.parseBoolean(a[4].trim());
                    String dim = a[5].trim();
                    if (dim.isEmpty()) dim = "minecraft:overworld";
                    Kind kind = a.length >= 7 ? Kind.valueOf(a[6]) : big ? Kind.BIG : Kind.SMALL;
                    int flags = a.length >= 8 ? Integer.parseInt(a[7]) : 0;
                    byte[] slots = a.length >= 9 ? HexFormat.of().parseHex(a[8]) : EMPTY;
                byte[] bgs = a.length >= 10 ? HexFormat.of().parseHex(a[9]) : EMPTY;
                    if (slots.length > 24 || ((kind == Kind.GANTRY || kind == Kind.SIGNAL) && slots.length == 0)) continue;
                    if (kind == Kind.SCREEN && ((flags & 255) < 1 || (flags & 255) > 24)) continue;
                    MAP.computeIfAbsent(dim, ignored -> new HashMap<>()).put(BlockPos.asLong(x, y, z),
                            new Entry(x, y, z, facing & 3, kind, dim, flags, slots, bgs));
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    /** 有改动才写盘 */
    public static void saveIfDirty() {
        if (!dirty) return;
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            List<String> out = new ArrayList<>(MAP.size() + 1);
            out.add("# lupai sign index: x,y,z,facing,big,dimension,kind,flags,slots");
            for (var dimension : MAP.values()) for (Entry e : dimension.values()) {
                boolean big = e.kind == Kind.BIG || e.kind == Kind.POSTER || e.kind == Kind.POSTER2;
                out.add(e.x() + "," + e.y() + "," + e.z() + ","
                        + e.facing() + "," + big + "," + e.dim() + "," + e.kind + "," + e.flags + "," + HexFormat.of().formatHex(e.slots)
                + "," + HexFormat.of().formatHex(e.bgs == null ? EMPTY : e.bgs));
            }
            Files.write(f, out, StandardCharsets.UTF_8);
            dirty = false;
        } catch (IOException ignored) {
        }
    }

    /** 渲染循环里每 20 秒兜底存一次（游戏崩了也不至于全丢） */
    public static void tickAutoSave() {
        long now = System.currentTimeMillis();
        if (now - lastSaveMs < 20000L) return;
        lastSaveMs = now;
        ensureBound();
        saveIfDirty();
    }
}
