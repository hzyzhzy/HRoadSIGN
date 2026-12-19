package com.hzy.lupai;

import com.hzy.lupai.block.ModBlocks;
import com.mojang.logging.LogUtils;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;

/**
 * HZY Road Signs —— 根据 howtogo 路网数据自动填内容的路名牌模组。
 * <p>
 * 小牌 = 两块牌式路名牌（东西/南北）；大牌 = 门架式路口指路牌（6×4 格）。
 * 牌面在首次生成（或 howtogo 数据变化）时动态绘制，之后读磁盘缓存。
 */
@Mod(Lupai.MOD_ID)
public class Lupai {
    public static final String MOD_ID = "lupai";
    public static final Logger LOG = LogUtils.getLogger();

    // ---------------------------------------------------------- t27 临时文件治理
    //
    // ⚠ 背景（t26 实验定性）：C:\Temp 里那堆 26.82 MB 的 +~JF*.tmp **主要是 MTR 产生的**
    //   （精确等于 MTR jar 内 assets/mtr/font/noto-serif-cjk-tc-semibold.ttf，27,461 KB）。
    //   MTR 的 mtr/Patreon 调 setUseCache(...) 把 lupai 在 init() 设的 setUseCache(false)
    //   **覆盖回去了**（JVM 全局静态），所以光设一次没用 —— 必须周期性重设。
    //   实测：无 MTR 环境 4 分钟零增长；有 MTR 时约 1~2 GB/小时。
    //   ⇒ lupai 管不住 MTR 怎么产生，但可以 ① 定时把 setUseCache 掰回 false，
    //      ② 按总量兜底清理，别让磁盘被撑爆，③ 退出时清掉本次会话自己产生的。
    // 本文件是 Forge 主类（@Mod + IEventBus + registerConfig），不能整体换成共享源，
    // 这一段是从 hsign-common/src/core 的 Lupai 增量移植来的（t27）。

    /** ImageIO 缓存临时文件的通配（{@code FileCacheImageOutputStream} 的命名格式）。 */
    private static final String IMGIO_TMP_GLOB = "+~JF*.tmp";

    /** 本次会话的开始时刻。类初始化即记录 —— 模组构造是所有 IO 之前，足够精确。 */
    private static final long SESSION_START = System.currentTimeMillis();

    /**
     * 启动时已经存在的那些临时文件名（快照）。
     * <p>
     * <b>这是「绝不误删无关文件」的第一道保险</b>：退出清理时凡是命中这个集合的一律跳过 ——
     * 哪怕它的 mtime 恰好晚于会话开始（别的进程可能刚碰过它），也不动。
     */
    private static final Set<String> TMP_BASELINE = new HashSet<>();

    /** 退出清理用的目录（与启动清理同一个 {@code java.io.tmpdir}）。 */
    private static Path sessionTmpDir;

    /** 临时文件数量阈值：超过就按 mtime 从旧到新删。 */
    private static final int MAX_TMP_COUNT = 200;

    /** 临时文件总大小阈值（2 GB）。 */
    private static final long MAX_TMP_BYTES = 2L * 1024 * 1024 * 1024;

    /** 清理时保护「最近 5 分钟内被改过」的文件（可能正在写）。 */
    private static final long PROTECT_WINDOW_MS = 5L * 60L * 1000L;

    /** 维护节拍（毫秒）：每 60 秒重设一次 setUseCache(false)。 */
    private static final long MAINTENANCE_PERIOD_MS = 60_000L;

    private static volatile boolean maintenanceStarted;

    public Lupai() {
        // ⚠ 必须在任何 ImageIO 读写之前关掉磁盘缓存。
        //   默认 useCache=true 时，ImageIO.write(img, "png", file) 会先在系统临时目录
        //   建一个 FileCacheImageOutputStream，也就是 C:\Temp\+~JF*.tmp 那堆文件。
        //   一块大牌牌面 2268×1512，一个就是 27 MB；牌多了、尤其是崩溃退出（JVM 来不及清），
        //   实测在 C:\Temp 里堆到过 45 GB。
        try {
            javax.imageio.ImageIO.setUseCache(false);
        } catch (Throwable t) {
            LOG.warn("[{}] 关闭 ImageIO 磁盘缓存失败: {}", MOD_ID, t.toString());
        }

        // ---- t27：临时文件会话基线 + 退出清理 + 后台维护 ----
        try {
            sessionTmpDir = Paths.get(System.getProperty("java.io.tmpdir", "."));
        } catch (Throwable t) {
            sessionTmpDir = null;
        }

        // 记「启动时已存在」的基线：退出清理时这些一个都不许动
        if (sessionTmpDir != null) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(sessionTmpDir, IMGIO_TMP_GLOB)) {
                for (Path p : ds) {
                    try {
                        TMP_BASELINE.add(p.getFileName().toString());
                    } catch (Throwable ignored) {
                        // 单个取不到名字就跳过
                    }
                }
                LOG.info("[{}] ImageIO 临时文件基线：启动时已存在 {} 个（本次会话退出时不会碰它们）",
                        MOD_ID, TMP_BASELINE.size());
            } catch (Throwable ignored) {
                // 临时目录不可读就算了，绝不能影响启动
            }
        }

        // 注册退出清理：只删「本次会话新增」的
        try {
            Runtime.getRuntime().addShutdownHook(
                    new Thread(Lupai::cleanupSessionTmp, "lupai-tmp-cleanup"));
        } catch (Throwable t) {
            // 已经在 shutdown 中、或安全管理器拒绝 —— 都不该影响启动
            LOG.warn("[{}] 注册临时文件退出清理失败: {}", MOD_ID, t.toString());
        }

        // 后台维护：周期性重设 setUseCache(false) + 按总量兜底清理（压 MTR）
        startMaintenance();

        // 顺手清理「旧的」ImageIO 临时文件（+~JF*.tmp）。
        // 这个缓存是 JVM 全局的：除了我们自己的牌面写入，任何 mod 调 ImageIO.write 都会产生，
        // 所以光关掉自己那一路并不能保证不堆积。启动时把 24 小时前的删掉就够 ——
        // 只删旧的，正在被别的进程/本次会话使用的不会被碰。
        // ⚠ 这条与退出清理并存：退出清理防「本次会话产生的」，这条防「上次崩溃没来得及清的老文件」。
        try {
            java.nio.file.Path tmpDir = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir", "."));
            long cutoff = System.currentTimeMillis() - 24L * 3600L * 1000L;
            int removed = 0;
            long freed = 0;
            try (java.nio.file.DirectoryStream<java.nio.file.Path> ds =
                         java.nio.file.Files.newDirectoryStream(tmpDir, IMGIO_TMP_GLOB)) {
                for (java.nio.file.Path p : ds) {
                    try {
                        if (java.nio.file.Files.getLastModifiedTime(p).toMillis() >= cutoff) continue;
                        long size = java.nio.file.Files.size(p);
                        if (java.nio.file.Files.deleteIfExists(p)) {
                            removed++;
                            freed += size;
                        }
                    } catch (Throwable ignored) {
                        // 单个删不掉（被占用）就跳过，不影响启动
                    }
                }
            }
            if (removed > 0) {
                LOG.info("[{}] 清理了 {} 个旧的 ImageIO 临时文件，释放 {} MB",
                        MOD_ID, removed, freed / (1024 * 1024));
            }
        } catch (Throwable ignored) {
            // 临时目录不可读就算了，绝不能影响启动
        }

        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ModBlocks.register(bus);
        com.hzy.lupai.net.PosterNet.register();
        com.hzy.lupai.net.ArmNet.register();
        com.hzy.lupai.net.InfoScreenNet.register();
        com.hzy.lupai.net.ChevronNet.register();
        com.hzy.lupai.net.GantryNet.register();
        // 车流相位上报（C2S）：客户端每秒报一次，服务端存起来给灯和列车共用
        com.hzy.lupai.net.PhaseReportNet.register();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                com.hzy.lupai.command.PosterCommand::register);
        // 性能基准场景（只有 -Dlupai.bench=true 时才会启动，见 BenchHarness）
        if (com.hzy.lupai.debug.BenchHarness.ENABLED || com.hzy.lupai.debug.BenchHarness.CLEAN_ONLY) {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                    com.hzy.lupai.debug.BenchHarness::onServerTick);
        }
        // 客户端配置：红绿灯相位来源（原版四相位 / 跟随黑山车流）。模组列表里能直接点开改。
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(
                net.minecraftforge.fml.config.ModConfig.Type.CLIENT,
                com.hzy.lupai.config.LupaiConfig.SPEC, "lupai-client.toml");
        LOG.info("[{}] HZY Road Signs loaded", MOD_ID);
    }

    // ------------------------------------------------------------------ 后台维护

    /**
     * 起一个守护线程，每 {@link #MAINTENANCE_PERIOD_MS} 做两件事：
     * <ol>
     *   <li><b>重设 {@code ImageIO.setUseCache(false)}</b> —— 这是<b>唯一能对抗 MTR 覆盖</b>的办法。
     *       MTR 的 {@code mtr/Patreon} 会调 {@code setUseCache(true)}（或带缓存的版本），
     *       把这个 JVM 全局静态改回去；我们每 60 秒掰回来一次。成本就是一次静态字段赋值。</li>
     *   <li><b>按总量清理</b>（{@link #trimTmpByTotal()}）—— 数量 &gt; 200 或总量 &gt; 2 GB 时
     *       按 mtime 从旧到新删到阈值以下，保护最近 5 分钟内被改过的文件。</li>
     * </ol>
     * 守护线程（daemon）不会阻止 JVM 退出；整体 {@code catch (Throwable)}，绝不把游戏搞挂。
     */
    private static void startMaintenance() {
        if (maintenanceStarted) {
            return;
        }
        maintenanceStarted = true;
        try {
            // 启动时先按总量看一眼（万一上次崩溃残留把磁盘撑住了；没超阈值就立刻返回，成本一次目录遍历）
            try {
                trimTmpByTotal();
            } catch (Throwable ignored) {
                // 启动阶段清理失败不影响游戏
            }
            Thread t = new Thread(() -> {
                int tick = 0;
                while (true) {
                    try {
                        Thread.sleep(MAINTENANCE_PERIOD_MS);
                    } catch (InterruptedException ie) {
                        return;
                    }
                    // ① 压住 MTR：把全局 useCache 掰回 false（每 60 秒，成本=一次静态字段赋值）
                    try {
                        javax.imageio.ImageIO.setUseCache(false);
                    } catch (Throwable ignored) {
                        // ImageIO 不可用就算了
                    }
                    // ② 按总量兜底清理：每 5 个节拍（5 分钟）做一次 —— 目录遍历有成本，不必每 60 秒都跑
                    if (++tick % 5 == 0) {
                        try {
                            trimTmpByTotal();
                        } catch (Throwable ignored) {
                            // 清理失败绝不影响游戏
                        }
                    }
                }
            }, "lupai-tmp-maintenance");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
            LOG.info("[{}] ImageIO 临时文件维护线程已启动（每 {} 秒重设 useCache=false + 按总量兜底清理）",
                    MOD_ID, MAINTENANCE_PERIOD_MS / 1000);
        } catch (Throwable t) {
            LOG.warn("[{}] 启动临时文件维护线程失败: {}", MOD_ID, t.toString());
        }
    }

    /**
     * 按<b>总量</b>兜底清理 {@code +~JF*.tmp}。
     * <p>
     * 触发条件（任一满足）：文件数 &gt; {@link #MAX_TMP_COUNT}（200）或总量 &gt; {@link #MAX_TMP_BYTES}（2 GB）。
     * 动作：按 mtime <b>从旧到新</b>删，删到两个阈值都满足为止。
     * <p>
     * <b>保护</b>：mtime 在最近 {@link #PROTECT_WINDOW_MS}（5 分钟）内的不删 —— 可能正在写。
     * <p>
     * ⚠ 这与 {@link #cleanupSessionTmp()}（退出时只删本次会话新增）是**两套不同的判据**，互不冲突：
     * 那个保「不误删无关」，这个保「磁盘别被撑爆」。正常退出时两个都会跑，结果取并集。
     */
    private static void trimTmpByTotal() {
        Path dir = sessionTmpDir;
        if (dir == null) {
            return;
        }
        java.util.List<Path> files = new java.util.ArrayList<>();
        long total = 0L;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, IMGIO_TMP_GLOB)) {
            for (Path p : ds) {
                try {
                    total += Files.size(p);
                    files.add(p);
                } catch (Throwable ignored) {
                    // 单个取不到大小就跳过（不计入总量，也不参与删除）
                }
            }
        } catch (Throwable t) {
            return;   // 目录都读不了，没什么可做的
        }

        int count = files.size();
        if (count <= MAX_TMP_COUNT && total <= MAX_TMP_BYTES) {
            return;   // 没超阈值，什么都不做
        }

        // 按 mtime 旧 → 新排序（几千个元素的排序是毫秒级，不影响游戏）
        files.sort(new java.util.Comparator<Path>() {
            @Override
            public int compare(Path a, Path b) {
                return Long.compare(mtimeOf(a), mtimeOf(b));
            }
        });

        long protectAfter = System.currentTimeMillis() - PROTECT_WINDOW_MS;
        int removed = 0;
        long freed = 0L;
        for (Path p : files) {
            if (count <= MAX_TMP_COUNT && total <= MAX_TMP_BYTES) {
                break;   // 已经降到阈值以下
            }
            try {
                long mt = mtimeOf(p);
                if (mt < 0L || mt > protectAfter) {
                    continue;   // 最近 5 分钟内的不碰（可能正在写）
                }
                long size = Files.size(p);
                if (Files.deleteIfExists(p)) {
                    removed++;
                    freed += size;
                    total -= size;
                    count--;
                }
            } catch (Throwable ignored) {
                // 单个失败就跳过
            }
        }
        if (removed > 0) {
            LOG.info("[{}] 临时文件总量超阈值（>{}/{} GB），按 mtime 从旧到新清理了 {} 个，释放 {} MB；剩余 {} 个 / {} GB",
                    MOD_ID, MAX_TMP_COUNT, MAX_TMP_BYTES / (1024 * 1024 * 1024),
                    removed, freed / (1024 * 1024), count, total / (1024 * 1024 * 1024));
        }
    }

    /** 取 mtime（毫秒）；失败返回 -1。 */
    private static long mtimeOf(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (Throwable t) {
            return -1L;
        }
    }

    // ------------------------------------------------------------------ 退出清理

    /**
     * 退出时清理<b>本次会话新增</b>的 ImageIO 临时文件。
     * <p>
     * <b>三重保险</b>，任何一条不满足就不删：
     * <ol>
     *   <li><b>基线</b>：启动时已存在的文件名 → 跳过。这是「绝不误删无关文件」最硬的一条。</li>
     *   <li><b>mtime</b>：修改时间早于本次会话开始 → 跳过。防「基线之后、会话开始之前」的缝隙。</li>
     *   <li><b>独占</b>：{@code deleteIfExists} 对别的进程正独占的文件本来就会失败（Windows
     *       AccessDenied），自身就带占用保护。</li>
     * </ol>
     * <p>
     * ⚠ 退出阶段<b>绝不能抛异常</b>：整体包在 {@code catch (Throwable)} 里，静默失败即可
     * （最坏结果就是临时文件没清掉，由下次启动的「24 小时兜底」收尾）。
     */
    private static void cleanupSessionTmp() {
        // ⚠ 退出阶段 logback 通常已经关闭，LOG.info 会**静默丢失**（实测 latest.log 停在
        //   「All dimensions are saved」）。所以这里的结论必须落文件，否则无法验证到底跑没跑。
        writeCleanupRecord("退出清理开始：基线=" + TMP_BASELINE.size() + " 个");
        try {
            Path tmpDir = sessionTmpDir;
            if (tmpDir == null) {
                writeCleanupRecord("退出清理跳过：sessionTmpDir 为 null");
                return;
            }
            int removed = 0;
            long freed = 0;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(tmpDir, IMGIO_TMP_GLOB)) {
                for (Path p : ds) {
                    try {
                        String name = p.getFileName().toString();
                        // ① 启动前就存在的，不碰
                        if (TMP_BASELINE.contains(name)) continue;
                        // ② 不是本次会话产生的，不碰
                        if (Files.getLastModifiedTime(p).toMillis() < SESSION_START) continue;
                        // ③ 别的进程可能正在写 → deleteIfExists 失败即跳过
                        long size = Files.size(p);
                        if (Files.deleteIfExists(p)) {
                            removed++;
                            freed += size;
                        }
                    } catch (Throwable ignored) {
                        // 单个文件处理失败（被占用 / 权限 / 刚好被删）就跳过
                    }
                }
            }
            writeCleanupRecord("退出清理完成：删除 " + removed + " 个 / 释放 " + (freed / (1024 * 1024))
                    + " MB / 基线 " + TMP_BASELINE.size() + " 个未动");
            if (removed > 0) {
                LOG.info("[{}] 退出清理：删除本次会话产生的 {} 个 ImageIO 临时文件，释放 {} MB",
                        MOD_ID, removed, freed / (1024 * 1024));
            }
        } catch (Throwable t) {
            writeCleanupRecord("退出清理异常：" + t);
        }
    }

    /**
     * 把退出清理的结论落盘（{@code config/lupai/last-cleanup.txt}，追加）。
     * <p>
     * 为什么不只用 LOG：shutdown hook 执行时 logback 往往已经 shutdown，日志写不进去。
     * 落文件是唯一能在退出后事后核查的通道。
     * <p>
     * ⚠ 本工程没有共享源的 {@code com.hzy.lupai.api.GameDirs}，这里用 Forge 的
     * {@link FMLPaths#GAMEDIR}。
     */
    private static void writeCleanupRecord(String line) {
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve("config").resolve("lupai");
            Files.createDirectories(dir);
            String ts = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date());
            byte[] bytes = (ts + "  " + line + System.lineSeparator())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Files.write(dir.resolve("last-cleanup.txt"), bytes,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            // 连记录都写不了就算了，绝不影响退出
        }
    }
}
