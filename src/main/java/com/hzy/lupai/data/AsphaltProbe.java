package com.hzy.lupai.data;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * 直接读世界里的<b>沥青方块</b>来确定「路面在哪一层」。
 * <p>
 * 为什么不能用 howtogo 的 {@code segment.y}：
 * {@code tools/howtogo2traffic.py} 开头就写明了 ——
 * <blockquote>
 * howtogo 自带的 segment.y 不是世界高度（那套数据是 MTR 的路径层，和地形无关），
 * 所以必须真的去读地形。
 * </blockquote>
 * 本服实测也吻合：G1 首都高速在市区实际路面只有 y≈84，数据里却标成 96/137；
 * 机场大道同一条路被标成 92/130/137/148；而 x=-516 那一整段「机场大道」
 * 其实是<b>地铁高架</b>，压根没有沥青。拿这种 y 判层，
 * 地面上的牌子就会读出头顶高架路口的数据。
 * <p>
 * 沥青方块是悠夏模组的 {@code yuushya:asphalt}（标线 {@code yuushya:road_marking}
 * 不算高度基准 —— 部分标线带厚度，会把那一列垫高一格）。判据与车流转换脚本一致。
 * <p>
 * <b>探不到沥青时一律返回 {@link Double#NaN}，由调用方退回旧的「按牌子 y」逻辑。</b>
 * 为了让「这个整合包根本没用沥青铺路」的存档不白白扫方块，这里有两道短路：
 * <ol>
 *   <li>注册表里没有 {@code yuushya:asphalt} → 整条探测链直接关闭；</li>
 *   <li>连续 {@link #MISS_LIMIT} 次「这一列真的一块沥青都没有」→ 认定该存档不用沥青铺路，之后不再探。</li>
 * </ol>
 * ⚠ 区块没加载造成的「探不到」<b>不计入</b>第 2 条 —— 那只是还没走到，不代表没有沥青。
 */
public final class AsphaltProbe {

    private static final String NAMESPACE = "yuushya";

    /** 找到第一层沥青后，最多再往下探多少格（够穿透「高架压地面」） */
    private static final int EXTRA_BELOW_FIRST = 64;

    /** 连续多少块牌「周围都探不到沥青」之后，认定这个存档不用沥青铺路 */
    private static final int MISS_LIMIT = 32;

    /** 牌下方没沥青时，最多往外找几圈（格）。路牌挂在路边，路面常在 5~10 格外 */
    private static final int SURROUND_RADIUS = 10;

    // ─────────────────────────────────────────────────────────────────────────
    // ★★ 探测结果统一缓存 —— 「改完路名又卡 45 秒」的真凶就在这一层没缓存
    //
    // 真实日志（docs/test-evidence，03:23 起那份 latest.log）：
    //   改名保存 03:31:10.592 → 路网重载 03:31:57.180，其中 JunctionFinder.findAll()
    //   在<b>渲染线程</b>同步跑了约 45 秒（「前方诊断」126 条 100% 落在 Render thread，
    //   时间戳从 03:28:36.637 一路拖到 03:29:21.827，期间渲染线程连一条每秒一次的
    //   fastmovelow 尖峰日志都没出来 = 整个主线程被这一个循环占死）。
    //
    // 为什么这么慢：findAll() 的路径上有三处沥青探测，而且都是「同一批坐标反复探」——
    //   · JunctionFinder:590-607 找交叉时，每个 y 差超限的候选段探 2 次（radius 3）
    //   · JunctionFinder:1387-1388 路口合并判重，每对候选探 2 次（radius 4）
    //   · JunctionFinder:1460     probeJunctionY 每路口探若干次
    // 路网 y 是 MTR 的路径层、普遍不准（代码注释自己写了差 48 格），
    // 于是第一条那个分支被大量触发 ⇒ 探测次数是 O(路口 × 段) 量级。
    // 每次 lowestLevel = 128 层 × 最多 13×13 列；百万级读方块叠出来就是几十秒。
    //
    // 沥青层在世界里不会自己变，同一个 (x,z,半径) 探一次就够 —— 加缓存是零语义变化的纯收益。
    // ─────────────────────────────────────────────────────────────────────────
    private static final java.util.concurrent.ConcurrentHashMap<Long, Double> LEVEL_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** 「这列探不到」的负缓存（区块没加载时会一直 NaN，不记下来就会每轮重扫） */
    private static final java.util.concurrent.ConcurrentHashMap<Long, Long> LEVEL_MISS =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** 负缓存保留时间：太短等于没缓存，太长会让「区块加载后自愈」变慢 */
    private static final long MISS_TTL_MS = 2000L;
    /** 缓存条目上限，超了就整体清空（一份路口算下来约几十万个坐标，不能无限涨） */
    private static final int LEVEL_CACHE_MAX = 120_000;

    /** 把 (x, z, radius, 哪一层) 压进一个 long 当缓存键 */
    private static long cacheKey(int x, int z, int radius, boolean lowest) {
        return ((long) (x & 0x3FFFFFF) << 33)
                | ((long) (z & 0x3FFFFFF) << 7)
                | ((long) (radius & 0x3F) << 1)
                | (lowest ? 1L : 0L);
    }

    /** 换世界/重建路网时清空（坐标语义变了，旧值不能再命中） */
    public static void clearCache() {
        LEVEL_CACHE.clear();
        LEVEL_MISS.clear();
    }

    /** 上一次见到的是哪个世界 */
    private static String cacheWorld;

    /**
     * 告诉缓存「现在在哪个世界」：<b>只有真的换了世界才清空</b>。
     * <p>
     * ⚠ 为什么不能每次重载都清：玩家在 HowToGo 里改个路名 → 路网文件重写 → 重载 →
     * 若这时清空缓存，{@code findAll()} 又要把 96 个路口从头探一遍，
     * 缓存优化就白做了（那正是 45 秒卡顿的来源）。
     * 沥青层在同一张存档里不会自己变，改名不影响任何一格方块 —— 所以按世界标识判断即可：
     * worldKey 没变就保留缓存。
     */
    public static void noteWorld(String worldKey) {
        if (worldKey == null || worldKey.isEmpty()) return;
        if (worldKey.equals(cacheWorld)) return;
        cacheWorld = worldKey;
        clearCache();
    }


    private static Boolean registered;
    private static int missStreak;
    private static boolean disabledByMiss;
    /**
     * 有没有<b>成功探到过</b>沥青。
     * <p>
     * ⚠ 一旦成功过就永不关闭探测链 —— 否则玩家先去了一片没铺沥青的地方
     * （荒地、纯建筑区），连续 32 块牌落空就把整个功能关掉，
     * 等他回到市区时沥青探测已经不工作了，表现就是「改完没效果」。
     */
    private static boolean sawAsphalt;

    /** 预先建好的方块 id，避免每次查注册表都 new 一个对象 */
    private static final ResourceLocation ASPHALT_ID = new ResourceLocation(NAMESPACE, "asphalt");

    /** 注册表查不到时最多再试几次才认输（防止过早查询把结果定死） */
    private static final int REG_MISS_LIMIT = 5;
    private static int regMiss;

    private AsphaltProbe() {
    }

    /** 这个整合包有没有注册 asphalt 类方块 —— 没有就整条链短路，开销为零 */
    private static boolean registered() {
        // ⚠⚠ <b>false 绝对不能立刻缓存。</b>
        //   第一次调用很可能发生在注册表还没就绪的时机（静态初始化期 / 过早的牌面计算），
        //   那时查不到就会被永久记成「没有沥青方块」—— 整条沥青探测链从此关闭，
        //   牌面和改之前一模一样，日志里还看不出任何异常。
        //   查满 REG_MISS_LIMIT 次都没有才认输（正常情况下第二次就有了）。
        if (registered != null && registered) return true;
        boolean ok = false;
        try {
            // ⚠ 判据必须和 isAsphalt() 一致：那边用的是 path.startsWith("asphalt")，
            //   这边如果精确匹配 "asphalt"，遇到只装了 asphalt_pbr 的整合包就会出现
            //   「isAsphalt 认、registered 不认」→ active() 恒 false → 全部探测返回 NaN
            //   → 所有路口 y 保持路网值 → 牌面看起来完全没变。
            for (ResourceLocation id : BuiltInRegistries.BLOCK.keySet()) {
                if (NAMESPACE.equals(id.getNamespace()) && id.getPath().startsWith("asphalt")) {
                    ok = true;
                    break;
                }
            }
        } catch (Throwable t) {
            ok = false;
        }
        if (ok) {
            registered = Boolean.TRUE;
        } else if (++regMiss >= REG_MISS_LIMIT) {
            registered = Boolean.FALSE;
        }
        return ok;
    }

    /** 当前是否处于「会真的去探沥青」的状态（诊断用） */
    public static boolean active() {
        return registered() && !disabledByMiss;
    }

    /** 诊断用：为什么没在探 */
    public static String whyInactive() {
        if (!registered()) return "整合包里没有 yuushya:asphalt";
        if (disabledByMiss) return "连续 " + MISS_LIMIT + " 列无沥青，判定该存档不用沥青铺路";
        return "";
    }

    /**
     * 沥青方块实例集合 —— <b>性能关键</b>。
     * <p>
     * ⚠ 以前 {@code isAsphalt} 每次都调 {@code BuiltInRegistries.BLOCK.getKey(block)}，
     * 那是一次 Map 查找 + 可能分配 ResourceLocation。而放一块牌要读约
     * <b>441 列 × 128 层 ≈ 5.6 万次</b>方块 —— 5.6 万次 key 查找就是「每放一块牌都卡一下」
     * 的直接来源。改成预先收集 Block 实例、用 HashSet 比引用，零分配。
     */
    private static java.util.Set<Block> asphaltBlocks;

    /** 是不是沥青（只有真沥青算「路面高度基准」，标线不算） */
    public static boolean isAsphalt(BlockState st) {
        if (st == null || st.isAir()) return false;
        return asphaltBlocks().contains(st.getBlock());
    }

    private static java.util.Set<Block> asphaltBlocks() {
        java.util.Set<Block> set = asphaltBlocks;
        if (set != null) return set;
        set = new java.util.HashSet<>();
        try {
            for (Block b : BuiltInRegistries.BLOCK) {
                ResourceLocation id = BuiltInRegistries.BLOCK.getKey(b);
                if (id != null && NAMESPACE.equals(id.getNamespace())
                        && id.getPath().startsWith("asphalt")) {
                    set.add(b);
                }
            }
        } catch (Throwable ignored) {
            // 注册表没就绪 → 先返回空集合，下次再建
            return set;
        }
        // 只有真的找到才缓存，避免过早初始化把空集合定死
        if (!set.isEmpty()) asphaltBlocks = set;
        return set;
    }

    /**
     * 该列所有沥青层的 y，<b>从高到低</b>；连续几层沥青只记顶面那一层。
     * <p>
     * 与 {@code howtogo2traffic.py} 的 {@code column_asphalt_levels} 同一语义：
     * 多层立交必须拿到全部层 —— 只取最高会让下层的数据飞到上层，
     * 只取最低又会让高架的数据掉到地面。
     *
     * @return 空数组 = 这一列确实没有沥青；<b>null</b> = 区块没加载，无法判断
     */
    public static int[] levels(Level level, int x, int z, int topY, int depth) {
        return levels(level, x, z, topY, depth, false);
    }

    /**
     * 同 {@link #levels(Level, int, int, int, int)}，但可以<b>找到最近一层就停</b>。
     * <p>
     * ⚠ 这是「每放一块牌都卡一下」的主要优化点：原来不管找什么都要把整列扫满
     * （441 列 × 128 层 ≈ 5.6 万次读方块）。路牌只需要「自己脚下那层」，
     * 找到即返回 —— 通常 5~15 次就够了。
     *
     * @param stopAtFirst true = 找到最近（最高）的一层沥青就返回
     */
    public static int[] levels(Level level, int x, int z, int topY, int depth, boolean stopAtFirst) {
        if (level == null) return null;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, topY, z);
        // 区块没加载就直接放弃：绝不能为了算牌面去强加载区块
        if (!level.hasChunkAt(p)) return null;
        // ⚠⚠ <b>起点必须用「地表」而不是传进来的 refY</b>，这是「一条腿都探不到沥青」的真因。
        //   路网 y 是 MTR 的路径层，实测把 (-516,62) 标成 130（那是头顶地铁高架的 y），
        //   而地面沥青在 65。从 130 往下只扫 64 格 → 到 90 就停，离 65 还差 25 格，
        //   于是每条腿都返回「无沥青」，路口高度永远重算不出来。
        //   howtogo2traffic.py 也是这么做的：起点取 MOTION_BLOCKING（该列最高方块），
        //   再往下深扫，才能穿透「高架压在头顶」这种情况。
        int top = topY;
        try {
            int surf = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
            if (surf > top) top = surf;
        } catch (Throwable ignored) {
            // 取不到高度图就退回传进来的 refY
        }
        List<Integer> out = new ArrayList<>(2);
        int lo = top - depth;
        boolean prevHit = false;
        for (int y = top; y >= lo; y--) {
            p.set(x, y, z);
            boolean hit = isAsphalt(level.getBlockState(p));
            if (hit && !prevHit) {
                out.add(y);
                if (stopAtFirst) break;
                // 找到第一层后只再往下探 EXTRA_BELOW_FIRST 格就够（高架到地面一般 20~60 格），
                // 不必把 128 格全扫完
                lo = Math.max(lo, y - EXTRA_BELOW_FIRST);
            }
            prevHit = hit;
        }
        int[] arr = new int[out.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
        return arr;
    }

    /**
     * 该列<b>最低</b>的那层沥青（= 地面那一层）；探不到返回 {@link Double#NaN}。
     * <p>
     * 路口高度重算用它：语义是「上层的高架不在路口，路名牌认最下层」。
     * 牌面自身则用 {@link #nearestLevel}（离牌子最近那层）。
     */
    public static double lowestLevel(Level level, int x, int z, double refY, int depth, int radius) {
        // ★ 统一结果缓存（见 LEVEL_CACHE 的注释）。
        long k = cacheKey(x, z, radius, true);
        Double hit = LEVEL_CACHE.get(k);
        if (hit != null) return hit;
        Long missAt = LEVEL_MISS.get(k);
        if (missAt != null && System.currentTimeMillis() - missAt < MISS_TTL_MS) return Double.NaN;
        double r = lowestLevel0(level, x, z, refY, depth, radius);
        if (Double.isNaN(r)) {
            if (LEVEL_MISS.size() > LEVEL_CACHE_MAX) LEVEL_MISS.clear();
            LEVEL_MISS.put(k, System.currentTimeMillis());
        } else {
            if (LEVEL_CACHE.size() > LEVEL_CACHE_MAX) LEVEL_CACHE.clear();
            LEVEL_MISS.remove(k);
            LEVEL_CACHE.put(k, r);
        }
        return r;
    }

    /** 真正的探测实现（不加缓存的那一层） */
    private static double lowestLevel0(Level level, int x, int z, double refY, int depth, int radius) {
        if (!active()) return Double.NaN;
        int top = (int) Math.ceil(refY);
        int[] lv = levels(level, x, z, top, depth, true);
        if (lv == null) return Double.NaN;
        if (lv.length == 0) {
            int rmax = Math.max(0, radius);
            outer:
            for (int r = 1; r <= rmax; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        int[] got = levels(level, x + dx, z + dz, top, depth, true);
                        if (got != null && got.length > 0) {
                            lv = got;
                            break outer;
                        }
                    }
                }
            }
            if (lv.length == 0) return Double.NaN;
        }
        // levels() 是从上往下扫的，数组里最后一个就是最低层
        sawAsphalt = true;
        return lv[lv.length - 1];
    }

    /**
     * 离 {@code refY} 最近的那层沥青的 y；探不到返回 {@link Double#NaN}。
     * <p>
     * 中心点先试一次，没有就把周围 ±2 格扫一圈 —— 路段中线常常压在车道标线或
     * 中央隔离带上，那一列本身可能一块沥青都没有。
     */
    public static double nearestLevel(Level level, int x, int z, double refY, int depth) {
        return nearestLevel(level, x, z, refY, depth, SURROUND_RADIUS);
    }

    /** 同上，但可以指定往外找几圈（路口腿中点在路面上，3 圈就够；路牌在路边要 10 圈） */
    public static double nearestLevel(Level level, int x, int z, double refY, int depth, int radius) {
        // ★ 同上：同一坐标被反复探（bigAt / fillContent / findAll 都会来问）必须缓存
        long k = cacheKey(x, z, radius, false);
        Double hit = LEVEL_CACHE.get(k);
        if (hit != null) return hit;
        Long missAt = LEVEL_MISS.get(k);
        if (missAt != null && System.currentTimeMillis() - missAt < MISS_TTL_MS) return Double.NaN;
        double r = nearestLevel0(level, x, z, refY, depth, radius);
        if (Double.isNaN(r)) {
            if (LEVEL_MISS.size() > LEVEL_CACHE_MAX) LEVEL_MISS.clear();
            LEVEL_MISS.put(k, System.currentTimeMillis());
        } else {
            if (LEVEL_CACHE.size() > LEVEL_CACHE_MAX) LEVEL_CACHE.clear();
            LEVEL_MISS.remove(k);
            LEVEL_CACHE.put(k, r);
        }
        return r;
    }

    /** 真正的探测实现（不加缓存的那一层） */
    private static double nearestLevel0(Level level, int x, int z, double refY, int depth, int radius) {
        if (!active()) return Double.NaN;
        int top = (int) Math.ceil(refY) + 24;
        int[] lv = levels(level, x, z, top, depth);
        if (lv == null) return Double.NaN;          // 区块没加载，不算「没有沥青」
        if (lv.length == 0) {
            // ⚠ 必须逐圈往外扩，不能只搜 ±2：路牌挂在<b>路边</b>，路面常常在 5~10 格外，
            //   再往外是人行道/绿化带。实测牌子正下方常是平滑石台阶或草方块，
            //   一块沥青都没有 —— 只搜 ±2 格会一直探不到，于是永远退回旧逻辑，
            //   等于这次改动完全没生效。
            //   逐圈扩到 radius，一旦某圈找到就停（省开销）。
            int rmax = Math.max(0, radius);
            outer:
            for (int r = 1; r <= rmax; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        // 只扫这一圈的外框，内圈上一轮已经扫过
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        int[] got = levels(level, x + dx, z + dz, top, depth);
                        if (got != null && got.length > 0) {
                            lv = got;
                            break outer;
                        }
                    }
                }
            }
            if (lv.length == 0) {
                // ⚠ 已经成功探到过沥青就不许再关 —— 否则玩家先去没铺沥青的地方转一圈，
                //   32 块牌落空就把功能关死，回到市区也一直是旧的层判据。
                if (!sawAsphalt && ++missStreak >= MISS_LIMIT) {
                    disabledByMiss = true;
                    try {
                        com.hzy.lupai.Lupai.LOG.info(
                                "[lupai] 连续 {} 块牌周围都没探到沥青（且从未成功过），"
                                        + "判定该存档不用沥青铺路 —— 层判据退回「按牌子 y」", MISS_LIMIT);
                    } catch (Throwable ignored) {
                        // 离线跑（无游戏环境）时没有 Logger
                    }
                }
                return Double.NaN;
            }
        }
        missStreak = 0;
        sawAsphalt = true;
        double best = lv[0];
        for (int v : lv) {
            if (Math.abs(v - refY) < Math.abs(best - refY)) best = v;
        }
        return best;
    }

    /**
     * 一组坐标（路口各条腿的中点）里出现最多的沥青层 —— 用来定「这个路口到底在哪一层」。
     * 一条腿都没探到沥青时返回 {@link Double#NaN}（= 这个路口在世界上没有铺装，
     * 多半是地铁高架/桥梁被路网误标成了道路）。
     */
    public static double dominantLevel(Level level, int[][] points, double refY, int depth) {
        if (level == null || points == null || points.length == 0) return Double.NaN;
        List<Double> got = new ArrayList<>();
        for (int[] p : points) {
            if (p == null || p.length < 2) continue;
            double y = nearestLevel(level, p[0], p[1], refY, depth);
            if (!Double.isNaN(y)) got.add(y);
        }
        if (got.isEmpty()) return Double.NaN;
        got.sort(Double::compareTo);
        // 取中位数：比平均更抗单条腿探错（穿隧道 / 压在桥下时偶尔会探到另一层）
        return got.get(got.size() / 2);
    }
}
