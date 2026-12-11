package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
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
 * 方块实体只存在于<b>已加载的区块</b>里。{@code LevelRenderer} 渲染方块实体时，
 * 除了 {@code globalBlockEntities} 那一小撮，其余全部来自 {@code visibleSections} ——
 * 而 {@code visibleSections} 是按<b>视距</b>筛出来的。所以视距设小（比如 2 区块 = 32 格）时，
 * 32 格外的区块里根本没有 BE 对象，{@code getViewDistance()} 写多大都轮不到，
 * 牌子会直接消失。
 * <p>
 * 所以这里把见过的牌子位置<b>存盘</b>，之后即使区块卸载、甚至退出游戏再进，
 * 也能在 {@link SignLodRenderer} 里按记录继续画低模。
 * 记的是"见过的地方"，不是凭空推测。
 * <p>
 * <b>按世界分开存</b>：一个单机存档和一个服务器不是同一个世界，牌子位置当然也不通用。
 * 之前所有世界共用 {@code config/lupai/sign-index.csv} 一个文件，结果换个存档就看见
 * 上个存档的远景粗模。现在按 worldKey 分目录（和 howtogo 同一套约定）：
 * <pre>
 *   config/lupai/sp_&lt;存档名&gt;/sign-index.csv     单机存档
 *   config/lupai/mp_&lt;服务器地址&gt;/sign-index.csv   联机服务器
 * </pre>
 * 单机用 {@code IntegratedServer.getWorldData().getLevelName()}（就是存档文件夹名），
 * 联机用 {@code ServerData.ip}（地址，不是显示名 —— 显示名随时能改，改了不该丢数据）。
 */
public final class SignLodIndex {

    /** 一条记录：位置 + 朝向 + 是不是大牌 + 维度 */
    public record Entry(int x, int y, int z, int facing, boolean big, String dim) {
        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }
    }

    private static final Map<Long, Entry> MAP = new HashMap<>();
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
     * 单机：{@code sp_<存档名>}；联机：{@code mp_<地址>}；两者都取不到（正退世界）→ {@code unknown}。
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
        String k = currentWorldKey();
        if (k.equals(boundKey)) return;
        if (boundKey != null) saveIfDirty();
        boundKey = k;
        MAP.clear();
        dirty = false;
        readFrom(file());
        if (!k.equals(loggedKey)) {
            loggedKey = k;
            Lupai.LOG.info("[lupai] 索引换世界: {} → {}（本世界已记 {} 块牌）",
                    k, file(), MAP.size());
        }
    }

    /** BE 每次渲染时调一次；内容没变就直接返回，开销只有一次哈希 */
    public static void remember(SignBlockEntity be) {
        ensureBound();
        BlockPos p = be.getBlockPos();
        String dim = be.getLevel() != null
                ? be.getLevel().dimension().location().toString()
                : "minecraft:overworld";
        boolean big = be.getBlockState().getBlock() instanceof SignBlock sb
                && sb.kind() != SignBlock.Kind.SMALL;
        int facing = be.getFacing();
        Entry old = MAP.get(key(p));
        if (old != null && old.facing() == facing && old.big() == big && old.dim().equals(dim)) return;
        MAP.put(key(p), new Entry(p.getX(), p.getY(), p.getZ(), facing, big, dim));
        dirty = true;
    }

    public static void forget(BlockPos p) {
        if (MAP.remove(key(p)) != null) dirty = true;
    }

    /**
     * 清理「位置上的路牌已经被拆掉」的条目。
     * <p>
     * ⚠⚠ <b>以前 {@link #forget} 全库<b>一次都没有被调用过</b></b>，
     * 于是拆掉的牌子永远留在索引里：实测玩家存档里积了 <b>187 条</b>
     * （150 条 big），而世界里只有零星几块牌 ——
     * 远处就画出一大堆「幽灵大牌粗模」，看起来像「明明只有一个大牌却生成一堆」。
     * <p>
     * ⚠ <b>只清理「区块已加载」的条目</b>：未加载区块读不到方块，
     * 一律当成「还在」，否则会把远处真实的牌子误删、粗模凭空消失。
     *
     * @return 清掉的条目数
     */
    public static int purgeDead(net.minecraft.world.level.Level level) {
        if (level == null) return 0;
        ensureBound();
        List<net.minecraft.core.BlockPos> dead = new ArrayList<>();
        for (Entry e : MAP.values()) {
            net.minecraft.core.BlockPos p = new net.minecraft.core.BlockPos(e.x(), e.y(), e.z());
            if (!level.hasChunkAt(p)) continue;
            net.minecraft.world.level.block.state.BlockState st = level.getBlockState(p);
            if (!(st.getBlock() instanceof com.hzy.lupai.block.SignBlock)) dead.add(p);
        }
        for (net.minecraft.core.BlockPos p : dead) forget(p);
        return dead.size();
    }

    public static Collection<Entry> all() {
        ensureBound();
        return new ArrayList<>(MAP.values());
    }

    public static int size() {
        ensureBound();
        return MAP.size();
    }

    /** 进世界时重新绑定（上一个世界的数据先落盘，不会串到新世界） */
    public static void load() {
        saveIfDirty();
        boundKey = null;
        ensureBound();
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
                    MAP.put(new BlockPos(x, y, z).asLong(), new Entry(x, y, z, facing, big, dim));
                } catch (NumberFormatException ignored) {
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
            out.add("# lupai sign index: x,y,z,facing,big,dimension");
            for (Entry e : MAP.values()) {
                out.add(e.x() + "," + e.y() + "," + e.z() + ","
                        + e.facing() + "," + e.big() + "," + e.dim());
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
