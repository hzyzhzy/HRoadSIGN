package com.hzy.lupai.data;

import com.hzy.lupai.Lupai;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 路牌内容推算（平台无关，服务端与客户端共用）。
 * <p>
 * 只负责「这个坐标上的路牌该显示什么」，不涉及贴图绘制。
 * 数据文件路径由调用方传入候选列表（服务端用服务端目录、客户端用客户端目录）。
 */
public final class SignContent {

    /** 常见路名的英文映射 */
    private static final Map<String, String> EN = new HashMap<>();

    static {
        EN.put("沿江南路", "Yanjiangnanlu Rd");
        EN.put("沿江北路", "Yanjiangbei Rd");
        EN.put("机场大道", "Jichang Ave");
        EN.put("解放西路", "Jiefangxi Rd");
        EN.put("解放东路", "Jiefangdong Rd");
        EN.put("东方红路", "Dongfanghong Rd");
        EN.put("东方红环岛", "Dongfanghong Ring");
        EN.put("迎宾路", "Yingbin Rd");
        EN.put("车站路", "Chezhan Rd");
        EN.put("车站北路", "Chezhanbei Rd");
        EN.put("人民西路", "Renminxi Rd");
        EN.put("人民东路", "Renming Rd(E)");
        EN.put("中山路", "Zhongshan Rd");
        EN.put("中心街", "Center St.");
        EN.put("御坂路", "Yuban Rd");
        EN.put("长湖环岛", "Changhu Ring");
        EN.put("民主路", "Minzhu Rd");
        EN.put("中央北路", "Zhongyangbei Rd");
        EN.put("中央南路", "Zhongyangnan Rd");
        EN.put("安岛路", "Andao Rd");
        EN.put("西二环", "West 2nd Ring");
        EN.put("西二环环岛", "West 2nd Ring");
        EN.put("新雨路", "Xingyu Rd");
        EN.put("南二环", "South 2nd Ring");
        EN.put("北二环", "North 2nd Ring");
        EN.put("东二环", "East 2nd Ring");
        EN.put("雨花大道", "Yuhua Ave");
        EN.put("幸福巷", "Xingfu Ln");
        EN.put("高穗大道", "Gaosui Ave");
        EN.put("世纪大道", "Century Ave");
        EN.put("政修路", "Zhengxiu Rd");
        EN.put("滨河路", "Binhe Rd");
        EN.put("黄远大道", "Huangyuan Ave.");
        EN.put("上湾大道", "Shangwan Ave");
    }

    /**
 * 牌面缓存版本 —— <b>不是常量</b>。
 * <p>
 * ⚠⚠ 它同时承担两件事：
 * <ol>
 *   <li>逻辑版本：改了取数规则就手动 +1（构建时那个数字）；</li>
 *   <li><b>数据版本</b>：路网文件被 HowToGo 改写（改名/加路）后，{@link #ensureLoaded}
 *       重载成功时会自动 +1。</li>
 * </ol>
 * 为什么必须自动 +1：玩家改路名<b>不会</b>改这个常量，而牌子的重算判据是
 * {@code getBuildVer() < BUILD_VER} —— 不改就会一直判定「已是最新」，
 * 卡顿恢复后牌面还是旧名字（实测就是这个现象）。
 */
public static final int BUILD_VER = 69;   // 69: 海报牌双面（整块牌外移 + 镜像另一侧 + 左右分别选图）

    /**
     * <b>路网数据版本</b> —— 和 {@link #BUILD_VER} 完全是两回事，别混。
     * <ul>
     *   <li>{@code BUILD_VER}：我们这边改了取数规则/槽位/朝向时<b>手工</b> +1，
     *       跟着 jar 一起发布，是「代码版本」；</li>
     *   <li>{@code dataRev}：<b>游戏里</b>玩家用 HowToGo 改了路名/加了路，路网文件被重写、
     *       重载成功后自动 +1，是「数据版本」。</li>
     * </ul>
     * 只用一个数会让「游戏里改了路名」和「我们发了新版」互相顶掉，分不清是谁变的。
     */
    private static volatile int dataRev = 0;

    /**
     * 牌面缓存标签 = 代码版本 + 数据版本（高 16 位 BUILD_VER，低 16 位 dataRev）。
     * <p>
     * ⚠⚠ 牌子的重算判据、客户端贴图缓存 key、渲染签名都<b>必须用它</b>。
     * 只用 BUILD_VER 的话，玩家在游戏里改路名不会动它，牌面永远判定「已是最新」，
     * 卡顿恢复后还是旧名字（实测就是这个现象）。
     */
    /** 「路网文件嗅探」的全局节流时间戳（毫秒）。几百块牌共用，不是每块牌各算各的。 */
    private static volatile long lastProbeMs = 0L;

    /**
     * 全局节流的嗅探闸门：<b>1 秒内只放行一次</b>。
     * <p>
     * ⚠⚠ 这个必须全局：之前把嗅探写在每块牌的 ticker 里，一个路口四五块牌 × 96 个路口
     * 就是几百次/16tick，而 findDataFile 的 TTL 只挡 2 秒 —— 实测日志出现
     * 「目录遍历缓存：未命中 56 次」，也就是真跑了 56 趟 Files.walk，卡顿就是这么来的。
     */
    public static boolean probeGate() {
        long now = System.currentTimeMillis();
        if (now - lastProbeMs < 1000L) return false;
        lastProbeMs = now;
        return true;
    }

    public static int cacheTag() {
        return (BUILD_VER << 16) | (dataRev & 0xFFFF);
    }

    public static final String[] DIR_CN = {"北", "东", "南", "西"};
    public static final String[] DIR_EN = {"N", "E", "S", "W"};

    private static RoadNet roadNet;
    private static List<JunctionFinder.Junction> junctions;
    private static String loadedFp = "";
    private static Path loadedFile;

    private SignContent() {
    }

    public static String en(String cn) {
        if (cn == null) return "";
        // 优先级（从高到低，越靠前越不能动）：
        //   1) 人工表 EN —— 译得最讲究，已上线的译名全靠它，必须最优先；
        //   2) roads_en.json（玩家自定义配置 → 内置表）—— 服主能在这里覆盖任意译名；
        //   3) 含「高速」的专用规则；
        //   4) ⚠ 通用拼音兜底（Pinyin）—— 见下面的注释，这是「新路名没英文行」的根治点；
        //   5) 实在没有才原样返回中文。
        String s = EN.get(cn);
        if (s == null || s.isEmpty()) s = RoadNames.lookup(cn);
        // ⚠ 高速公路名（如「G1 首都高速」）拼音表里没有，会一路落到「原样返回中文」，
        //   牌面英文行于是直接照抄中文。这里补一条专用规则。
        if (s == null || s.isEmpty()) {
            String expy = expresswayEn(cn);
            if (expy != null) return fixAbbr(expy);
        }
        // ⚠⚠ <b>通用拼音兜底：这是「新加的路名不会自动加英文行」的根治点。</b>
        //   根因：RoadNames.lookup 是<b>纯查表</b>（内置 roads_en.json 只有几十条硬编码路名），
        //   里面<b>没有任何汉字→拼音的规则</b>。玩家在 HowToGo 里新起一个路名，那个名字
        //   100% 不在表里 ⇒ lookup 返回 null ⇒ 以前直接落到 fixAbbr(cn) ⇒ 英文行照抄中文。
        //   现在中间插一层 Pinyin：逐字给拼音 + 把「路/街/巷/大道/高速…」翻成 Rd/St/Ln/Ave/Expy。
        //   它排在 1)2)3) 之后，所以任何已有正确译名都不会被它改写；
        //   玩家想修某条译名，写 config/lupai/roads_en.json 即可（那层更优先）。
        if (s == null || s.isEmpty()) {
            String py = Pinyin.convert(cn);
            // 与原文相同说明一个字都没认出来（全是表外汉字），那就还是原样返回，行为不变
            if (py != null && !py.isEmpty() && !py.equals(cn)) return fixAbbr(py);
        }
        return fixAbbr(s != null ? s : cn);
    }

    /** 高速公路名里那些不能靠拼音的音译词 */
    private static final java.util.Map<String, String> EXPY_NAME = new java.util.HashMap<>();

    static {
        EXPY_NAME.put("首都", "Capital");
    }

    /**
     * 「G1 首都高速」→ {@code G1 Capital Expy}、「某某高速」→ {@code Moumou Expy}。
     * <p>
     * 只处理含「高速」的名字；其余返回 null，交给原来的拼音表。
     */
    private static String expresswayEn(String cn) {
        if (cn == null || !cn.contains("高速")) return null;
        String core = cn.replace("高速公路", "").replace("高速", "").trim();
        if (core.isEmpty()) return "Expy";
        String code = "";
        String name = core;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^([A-Za-z]?\\d+)\\s*(.*)$").matcher(core);
        if (m.matches()) {
            code = m.group(1).toUpperCase();
            name = m.group(2).trim();
        }
        String en = name.isEmpty() ? "" : EXPY_NAME.get(name);
        if (en == null) en = name.isEmpty() ? "" : RoadNames.lookup(name);
        // ⚠ 同上：新起的高速名（如「G1 长隆高速」）在查表里必然没有，以前这里会丢名字、
        //   只剩一个「G1 Expy」。补一层通用拼音，名字就不会丢。
        if (en == null || en.isEmpty()) {
            String py = name.isEmpty() ? null : Pinyin.convert(name);
            if (py != null && !py.equals(name)) en = py;
        }
        if (en == null) en = "";
        StringBuilder sb = new StringBuilder();
        if (!code.isEmpty()) sb.append(code).append(' ');
        if (!en.isEmpty()) sb.append(en).append(' ');
        sb.append("Expy");
        return sb.toString().trim();
    }

    /** 道路类型缩写统一补句点：Jiefangxi Rd → Jiefangxi Rd.、Jichang Ave → Jichang Ave. */
    private static final java.util.regex.Pattern ABBR_P = java.util.regex.Pattern.compile(
            "\\b(Rd|Ave|St|Blvd|Expy|Hwy|Ln|Dr|Ct|Pl|Sq|Pkwy)\\b\\.?");

    public static String fixAbbr(String s) {
        if (s == null || s.isEmpty()) return "";
        return ABBR_P.matcher(s).replaceAll("$1.");
    }

    public static boolean isReady() {
        return roadNet != null && junctions != null;
    }

    public static Path dataFile() {
        return loadedFile;
    }

    // ---------------------------------------------------------------- 载入

    /** 在候选目录里找最新的 minecraft_overworld.json（不按世界匹配，兼容旧调用） */
    public static Path findDataFile(List<Path> roots) {
        return findDataFile(roots, null);
    }

    /**
     * 在候选目录里找路网文件。
     * <p>
     * <b>优先按「当前世界」匹配</b>：howtogo 每个 space 目录里有个 {@code .world} 文件，
     * 内容是它对应的世界标识（单人 {@code sp_<存档名>}、多人 {@code mp_<服务器地址>}）。
     * 用它和当前世界比对，命中就返回那一份。
     * <p>
     * ⚠ 以前是「递归扫所有 space、取修改时间最新的那份」，完全不看当前在哪个世界。
     * 结果是：存档里只有 {@code .world}、没有路网，模组却拿服务器那份去填牌 ——
     * 同一个世界时恰好对，换个地形不同的世界就整套指错。
     * 匹配不到才回退到「最新那份」（总比完全没有数据好）。
     *
     * @param worldKey 当前世界标识（{@code sp_xxx} / {@code mp_xxx}），null 表示不做匹配
     */
    /** 匹配失败的警告只打一次（ensureLoaded 每帧都调，否则日志会被刷爆——实测几百条） */
    private static String warnedWorldKey = null;

    // ─────────────────────────────────────────────────────────────────────────
    // ★ findDataFile 结果缓存 —— 这是「命名后卡顿」真正没被修掉的那一半
    //
    // ⚠⚠ 为什么必须缓存：这条代码以前<b>每次</b> ensureLoaded 都会完整跑一遍文件系统遍历：
    //   先 Files.walk(htg, 3) 搜出全部 .world 并逐个 Files.readString，
    //   匹配不上再 walk 一遍找 json、还要对每个 json 取一次 getLastModifiedTime。
    //   而 ensureLoaded 是「每块牌的 ticker / 每次算牌面 / 渲染线程回退路径」都会调的入口。
    //
    //   实测（docs/test-evidence/2026-12-12-2.log）：
    //     12 分钟里「路网按世界匹配成功」2001 条，同期「路网已载入」只有 <b>1 条</b>；
    //     另一段日志里更是 55397 条对 3 条。
    //   ⇒ 「已载入」没涨，说明<b>根本没有反复重载</b>（指纹一直相同，短路判断是生效的）。
    //     被反复调用的就是这条目录遍历本身。
    //   ⇒ 所以上一轮把日志限流、把 BUILD_VER 塞进失效判据，只是「闭上了嘴」：
    //     真正的磁盘遍历一次没少，卡顿照旧。这就是必须在这层解决的原因。
    //
    // TTL 取 2 秒：howtogo 保存路网是「改写同一个文件」，路径不变，
    //   mtime 变了下游 fingerprint() 照样会让 ensureLoaded 重载 —— 正确性不受影响。
    //   这 2 秒只影响「howtogo 新建了一个 space 目录」被发现的延迟，可以接受。
    // ─────────────────────────────────────────────────────────────────────────
    private static final long FILE_CACHE_MS = 2000L;
    private static String cachedFileKey;
    private static Path cachedFilePath;
    private static long cachedFileAt;

    /**
     * 诊断计数：findDataFile 命中缓存的次数（= 省掉的目录遍历次数）。
     * <p>
     * ⚠ 加这个是为了让「改到底有没有生效」变成可量化的：以前只看「路网按世界匹配成功」
     * 那条日志，而它被限流后，反复遍历就<b>完全不可见</b>了 —— 用户只能说"还是卡"。
     * 现在每次真正重载路网时打一行，命中数多少一眼就能看出遍历被拦掉了多少次。
     */
    private static final java.util.concurrent.atomic.AtomicLong FILE_CACHE_HITS =
            new java.util.concurrent.atomic.AtomicLong();
    /** 真正跑完整遍历（未命中）的次数 */
    private static final java.util.concurrent.atomic.AtomicLong FILE_CACHE_MISS =
            new java.util.concurrent.atomic.AtomicLong();

    /** 记下本次 findDataFile 的结果，供 2 秒内的下一次调用直接复用 */
    private static Path rememberFile(String key, Path p) {
        cachedFileKey = key;
        cachedFilePath = p;
        cachedFileAt = System.currentTimeMillis();
        return p;
    }

    public static Path findDataFile(List<Path> roots, String worldKey) {
        // 缓存 key 由「世界标识 + 候选目录列表」组成：roots 只有服务端/客户端两种组合，toString 稳定
        String cacheKey = (worldKey == null ? "" : worldKey) + '\u0001' + roots;
        if (cacheKey.equals(cachedFileKey)
                && System.currentTimeMillis() - cachedFileAt <= FILE_CACHE_MS) {
            FILE_CACHE_HITS.incrementAndGet();
            // 命中：只剩一次 stat（远比 walk 便宜）。缓存的是「没找到」时也返回 null，同样省掉遍历。
            if (cachedFilePath == null) return null;
            if (Files.isRegularFile(cachedFilePath)) return cachedFilePath;
        }
        FILE_CACHE_MISS.incrementAndGet();
        if (worldKey != null && !worldKey.isEmpty()) {
            for (Path htg : roots) {
                if (htg == null || !Files.isDirectory(htg)) continue;
                try (Stream<Path> s = Files.walk(htg, 3)) {
                    for (Path w : s.filter(x -> x.getFileName().toString().equals(".world")).toList()) {
                        String content;
                        try {
                            content = Files.readString(w).trim();
                        } catch (IOException e) {
                            continue;
                        }
                        if (!content.equals(worldKey)) continue;
                        Path json = w.getParent().resolve("minecraft_overworld.json");
                        if (Files.isRegularFile(json)) {
                            // ⚠ 只在「真的换了世界」时打一次：这条以前每次调用都打，
                            //   一旦上层反复重载（见 setSurfaceProbe 的注释），
                            //   它就把日志刷成每秒几十条，反而掩盖了真正的问题。
                            if (!worldKey.equals(lastLoggedWorldKey)) {
                                lastLoggedWorldKey = worldKey;
                                Lupai.LOG.info("路网按世界匹配成功：{} -> {}", worldKey, json);
                            }
                            // 命中结果进缓存（含 worldKey），避免下一次又重新 walk 一遍
                            return rememberFile(cacheKey, json);
                        }
                    }
                } catch (IOException e) {
                    Lupai.LOG.warn("按世界匹配路网失败: {}", htg);
                }
            }
            if (!worldKey.equals(warnedWorldKey)) {
                warnedWorldKey = worldKey;
                Lupai.LOG.warn("没有与当前世界匹配的路网（world={}），回退到最新一份", worldKey);
            }
        }
        Path best = null;
        long bestTime = Long.MIN_VALUE;
        for (Path htg : roots) {
            if (htg == null || !Files.isDirectory(htg)) continue;
            try (Stream<Path> s = Files.walk(htg, 3)) {
                for (Path p : s.filter(x -> x.getFileName().toString()
                        .equals("minecraft_overworld.json")).toList()) {
                    long t = Files.getLastModifiedTime(p).toMillis();
                    if (t > bestTime) {
                        bestTime = t;
                        best = p;
                    }
                }
            } catch (IOException e) {
                Lupai.LOG.warn("扫描 howtogo 数据失败: {}", htg);
            }
        }
        // 回退路径也要缓存：以前这条路同样每次都被走一遍（两趟 walk + 每个 json 一次 stat）
        return rememberFile(cacheKey, best);
    }

    /** 确保数据已载入（数据变化会自动重载） */
    public static synchronized boolean ensureLoaded(List<Path> roots) {
        return ensureLoaded(roots, null);
    }

    /** 确保数据已载入；worldKey 非空时优先用「与当前世界匹配」的那份路网 */
    public static synchronized boolean ensureLoaded(List<Path> roots, String worldKey) {
        return ensureLoaded(roots, worldKey, surfaceProbe);
    }

    /**
     * 路面高度探针（由服务端在载入前装上，见 {@code SignBlock}）。
     * 装了之后每个路口的真实高度会用<b>沥青层</b>重算 —— 路网的 node.y 不是世界高度。
     */
    private static JunctionFinder.SurfaceProbe surfaceProbe;

    /**
     * 当前 {@code junctions} 是用哪一版逻辑算出来的。
     * <p>
     * ⚠ 这是「改了取数逻辑但牌面不变」的根治点之一：路网文件没动时指纹不变，
     * 光靠指纹会把旧的路口数据一直当成有效的。逻辑版本一变必须重建。
     */
    private static int loadedBuildVer = -1;

    /** 上次打过「路网按世界匹配」日志的 worldKey（防刷屏） */
    private static String lastLoggedWorldKey;

    /**
     * 「渲染线程发现路网文件变了，但不允许就地重载」的挂起标记。
     * <p>
     * ⚠⚠ 为什么必须挂起：实测日志（03:23 起那份 latest.log）里，
     * 改名保存 03:31:10.592 → 路网重载 03:31:57.180，而这整段
     * {@code RoadNet.load(969 节点/1089 路段) + JunctionFinder.findAll(96 路口)} 是
     * <b>在 Render thread 上同步跑完的</b>：「前方诊断」126 条 100% 落在 Render thread，
     * 时间戳从 03:28:36.637 拖到 03:29:21.827（约 45 秒），期间渲染线程连每秒一次的
     * fastmovelow 尖峰日志都出不来 —— 主线程被这一个循环占死，
     * 玩家看到的就是「改完路名又卡住」。
     * <p>
     * 正确分工：渲染线程只负责「发现变了」，把重载挂起；
     * 由服务端 ticker（{@code SignBlock} 里）在 Server thread 上真正执行。
     */
    private static final java.util.concurrent.atomic.AtomicBoolean PENDING_RELOAD =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** 服务端线程取一次「有没有挂起的重载」（原子消费：多块牌同时问只有一个拿到 true） */
    public static boolean consumePendingReload() {
        return PENDING_RELOAD.compareAndSet(true, false);
    }

    /** 当前线程是不是客户端渲染线程（服务端 / 离线环境返回 false） */
    private static boolean onRenderThread() {
        try {
            return net.minecraft.client.Minecraft.getInstance().isSameThread();
        } catch (Throwable ignored) {
            // 专用服务器 / JunctionDump 这类离线环境根本没有 Minecraft 类
            return false;
        }
    }



    /** 装上路面探针；<b>只认第一次</b>（见注释），并且强制重载以重算路口高度 */
    public static synchronized void setSurfaceProbe(JunctionFinder.SurfaceProbe probe) {
        // ⚠⚠ <b>只认第一次，之后一律忽略。</b>
        //   单人游戏里客户端（SignDataProvider）和服务端（SignBlock）都会调到这里，
        //   而两者的 Level 不是同一个对象。允许替换的话两边会互相顶掉，
        //   每顶一次 loadedFp 就被清空 → 整个路网重载 → 卡顿，而且牌面会在
        //   「客户端算的那份」和「服务端算的那份」之间来回跳。
        //   先设置的那个固定下来（通常是服务端，它先算牌子内容）。
        // ⚠ 允许「可用的新探针」顶掉「不可用的旧探针」：
        //   只认第一次会导致先装上一个拿不到 Level 的空探针，之后永远装配不上。
        //   但只要旧探针还能用就不换 —— 客户端和服务端互相顶掉会反复重载整个路网。
        if (probe == null) return;
        // ★★★ 同一个实例【必须】直接返回，什么都不做。
        //   ⚠⚠ 这是「每秒重载路网二三十次、游戏卡死」的真因：
        //     SignBlock.fillContent 每次算牌面都会调 setSurfaceProbe(PROBE)，
        //     而 SignDataProvider 那边也会调 setSurfaceProbe(CLIENT_PROBE)。
        //     如果探针那一刻 usable() 恰好是 false（Level 还没拿到），
        //     下面就会把 loadedFp 清空 —— 于是<b>每一次</b>调用都强制重建整个路网
        //     （95 个路口 + 沥青探测），日志里「路网按世界匹配成功」刷了几百条，
        //     帧时间直接飙到 1087 ms。
        //     实例没变就说明「还是同一个探针」，重置缓存毫无意义。
        if (probe == surfaceProbe) return;
        if (surfaceProbe != null && surfaceProbe.usable()) return;
        // ⚠⚠ 新探针自己也不可用时，别顶替。
        //   否则会出现「服务端探针 usable=false、客户端探针 usable=false」的时段里，
        //   两边这次调我顶你、下次调你顶我 ⇒ 每一次 setSurfaceProbe 都把 loadedFp 清空
        //   ⇒ 之后每一次 ensureLoaded 都真的重载整个路网（969 节点 / 96 路口 + 沥青探测）。
        //   顶掉一个不可用的探针没有任何收益（都只会返回 NaN），所以直接不动。
        if (!probe.usable()) return;
        surfaceProbe = probe;
        loadedFp = null;        // 强制下一次 ensureLoaded 重建 junctions
    }

    /** 是否已装有路面探针（诊断用：没有就说明还在按牌子 y 判层） */
    public static boolean hasSurfaceProbe() {
        return surfaceProbe != null;
    }

    /**
     * 取路口<b>当下</b>的真实路面高度。
     * <p>
     * ⚠⚠ <b>关键：路口高度必须「用的时候现探」，不能在路网加载时一次性算完。</b>
     *   {@code findAll()} 是对<b>整张路网</b>（95 个路口）一次跑完的，那一刻服务端只有
     *   玩家周围几十个 chunk 加载着 —— 绝大多数路口根本探不到沥青，只能退回路网的 y，
     *   而那个 y 是 MTR 的路径层、毫无参考价值。
     *   真正有意义的时机是「放牌子 / 算某一面牌」：那时牌子脚下的区块一定是加载的，
     *   它邻近的路口也就探得到。
     * <p>
     * 探不到（区块仍未加载）时退回 {@code j.y}（路网值或加载时探到的值）。
     */
    /**
     * 「路口坐标 → 实时路面高度」缓存。
     * <p>
     * 必须有：{@code bigAt} 会把 200 格内的候选路口全过一遍，若每个都现场探一次沥青
     * （最坏 169 列 × 130 层）就是每块牌几十万次读方块。沥青层不会变，探到一次就够。
     */
    private static final java.util.concurrent.ConcurrentHashMap<Long, Double> LIVE_Y =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 「这个路口刚才探过、但探不到」的负缓存：(路口坐标 → 记录时刻)。
     * <p>
     * ⚠⚠ 为什么必须有：{@link #liveJunctionY} 原来在 {@code groundY} 返回 NaN 时
     * <b>只 return、不缓存</b>（注释说"下次区块可能已加载"）。问题是
     * {@code bigAt} 会把附近<b>全部</b>候选路口都问一遍，而远处那些路口的区块通常根本没加载 ⇒
     * 每次都 NaN ⇒ <b>每次都重探</b>（{@code lowestLevel} 是 6 格半径 = 13×13 列 × 128 层
     * ≈ 2.1 万次读方块，乘以未加载的路口数）。
     * 于是「算一块牌」的实际开销远大于 LIVE_Y 缓存设计时的预期 —— 缓存对"探得到"的路口有效，
     * 对"探不到"的那批完全失效，而后者往往占多数。
     * <p>
     * 解法是给 NaN 也记一笔，短暂时间内不重探（3 秒）：既止住同一批算牌里的重复扫描，
     * 又能在区块真正加载后几秒内自动恢复成"探得到"。
     */
    private static final java.util.concurrent.ConcurrentHashMap<Long, Long> LIVE_Y_MISS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 探不到的负缓存保留多久（毫秒）：太短等于没缓存，太长会影响区块加载后的自愈 */
    private static final long LIVE_Y_MISS_MS = 3000L;

    private static double liveJunctionY(JunctionFinder.Junction j) {
        if (j == null) return 0;
        if (surfaceProbe == null) return j.y;
        long key = ((long) j.x << 32) ^ (j.z & 0xffffffffL);
        Double got = LIVE_Y.get(key);
        if (got != null) return got;
        // 探不到也缓存一小会儿，避免 bigAt 每轮都把这些未加载的路口重扫一遍
        Long miss = LIVE_Y_MISS.get(key);
        if (miss != null && System.currentTimeMillis() - miss < LIVE_Y_MISS_MS) return j.y;
        double y = surfaceProbe.groundY(j.x, j.z, j.rawY, 6);
        if (Double.isNaN(y)) {
            LIVE_Y_MISS.put(key, System.currentTimeMillis());
            return j.y;                       // 这次探不到，退回路网 y；3 秒内不再重探
        }
        LIVE_Y_MISS.remove(key);
        LIVE_Y.put(key, y);
        return y;
    }

    /** 确保数据已载入（数据变化会自动重载），并用给定探针重算路口高度 */
    public static synchronized boolean ensureLoaded(List<Path> roots, String worldKey,
                                                    JunctionFinder.SurfaceProbe probe) {
        return ensureLoaded(roots, worldKey, probe, null);
    }

    /**
     * 带「当前维度 id」的入口（供 howtogo-connect 共建模式的按维度内存路网路由用）。
     * 旧的两参 / 三参入口原样保留（dimensionId = null）。
     */
    public static synchronized boolean ensureLoadedForDimension(List<Path> roots, String worldKey,
                                                                String dimensionId) {
        return ensureLoaded(roots, worldKey, surfaceProbe, dimensionId);
    }

    /** t13：内存路网（htg ServerRoads.LIVE → howtogo RoadStore）优先；都不可用时回退原文件路径。 */
    public static synchronized boolean ensureLoaded(List<Path> roots, String worldKey,
                                                    JunctionFinder.SurfaceProbe probe, String dimensionId) {
        // ★ 内存路网优先（howtogo-connect 共建模式不再写本地 json）
        HowtogoBridge.Snapshot mem = HowtogoBridge.snapshot(dimensionId);
        Path f = null;
        String fp;
        if (mem != null) {
            fp = mem.fingerprint;
        } else {
            f = findDataFile(roots, worldKey);
            if (f == null) {
                if (!"none".equals(loadedFp)) {
                    loadedFp = "none";
                    roadNet = null;
                    junctions = null;
                    loadedFile = null;
                    Lupai.LOG.warn("未找到 howtogo 路网数据（候选目录 {} 个，内存路网源不可用）", roots.size());
                }
                return false;
            }
            fp = fingerprint(f);
        }
        if (probe == null) probe = surfaceProbe;
        // ⚠⚠ <b>BUILD_VER 必须参与缓存失效。</b>
        //   以前短路只看「路网文件指纹」（= 文件大小 + 修改时间），于是：
        //   bump 了 BUILD_VER、改了取数逻辑，可路网 json 一个字节没动 ⇒ 指纹相同 ⇒
        //   <b>junctions 不会重建</b> ⇒ 重算出来的还是旧内容，只是被标上了新的 buildVer。
        //   更糟的是客户端一看 buildVer 是最新的，就连「本地重算」这条退路也不走了。
        //   所以这里加一道：逻辑版本变了，路口数据必须整个重建。
        if (fp.equals(loadedFp) && roadNet != null && probe == surfaceProbe
                && loadedBuildVer == BUILD_VER) {
            return true;
        }
        // ★★ 渲染线程<b>不许</b>在这里做重载。
        //
        // 实测（03:23 起那份 latest.log）：改名保存 03:31:10.592 之后，
        // RoadNet.load(969 节点/1089 路段) + JunctionFinder.findAll(96 路口) 在 Render thread
        // 同步跑完 —— 「前方诊断」126 条 100% 落在 Render thread、时间戳从 03:28:36.637
        // 拖到 03:29:21.827（约 45 秒），期间连每秒一次的 fastmovelow 尖峰日志都出不来。
        // 玩家感受到的就是「改完路名整段卡住」。
        //
        // 现在已经「用旧数据继续渲染」，把重载挂起；由 SignBlock 的服务端 ticker
        // （Server thread）调用 consumePendingReload() 后再真正重载。
        // 条件里要求 junctions != null：首次进世界没有旧数据可顶，只能就地加载
        // （那时玩家本来就在加载界面，趁早算完反而更好）。
        if (junctions != null && roadNet != null && onRenderThread()) {
            PENDING_RELOAD.set(true);
            return true;
        }
        try {
            roadNet = mem != null ? mem.net : RoadNet.load(f);
            JunctionFinder finder = new JunctionFinder(roadNet);
            if (probe != null) finder.setSurfaceProbe(probe);
            junctions = finder.findAll();
            // ⚠⚠ 路口整套换掉了，实时高度缓存必须一起清空。
            //   以前 LIVE_Y 只增不清，于是：换世界 / howtogo 重写路网导致 junctions 重建后，
            //   同样的 (x,z) 还命中旧世界探到的 y —— 表现为牌面选层错乱（写到头顶高架那层的路名）。
            //   性能上不用担心：清空只会让「下一块牌」把附近几个路口各重探一次，
            //   而这次重建本身（RoadNet.load + 96 路口 findAll）已经是最重的操作，多探几次可忽略。
            LIVE_Y.clear();
            LIVE_Y_MISS.clear();
            // ⚠ 沥青探测缓存<b>不无条件清</b>：只有换了世界才该清（坐标语义变了）。
            //   改名导致的这次重载若也清掉，findAll() 又要把 96 个路口从头探一遍 ——
            //   那正是「改完路名卡 45 秒」的来源。noteWorld() 内部按 worldKey 判断。
            AsphaltProbe.noteWorld(worldKey);
            // ★ 路网内容变了（HowToGo 改名/加路）→ 版本 +1，让所有牌面失效重算。
        //   放在这里（而不是 setSurfaceProbe）是因为只有「真的换了数据」才该全量重算。
        dataRev++;
        loadedFp = fp;
            loadedFile = f;
            surfaceProbe = probe;
            loadedBuildVer = BUILD_VER;
            int recomputed = 0;
            for (JunctionFinder.Junction j : junctions) {
                if (Math.abs(j.y - j.rawY) > 0.5) recomputed++;
            }
            Lupai.LOG.info("路网已载入：{} 节点 / {} 路段 / {} 路口  来源={}",
                    roadNet.nodes.size(), roadNet.segs.size(), junctions.size(),
                    mem != null ? mem.source : String.valueOf(f));
            Lupai.LOG.info("[lupai] 路口高度：{} 个用沥青重算过 / 共 {} 个（探针={}）",
                    recomputed, junctions.size(),
                    probe == null ? "未装" : "已装");
            // ★ 可观测性：这次重载为止，目录遍历被缓存拦掉了多少次。
            //   没有这一行的话，「findDataFile 还在被反复调用」这件事在日志里是完全不可见的
            //   （匹配日志已经限流），只能靠玩家说"还是卡"来猜。
            Lupai.LOG.info("[lupai] 目录遍历缓存：命中 {} 次 / 未命中 {} 次（命中 = 省掉一趟 Files.walk）",
                    FILE_CACHE_HITS.get(), FILE_CACHE_MISS.get());
            return true;
        } catch (Exception e) {
            Lupai.LOG.error("载入路网失败", e);
            roadNet = null;
            junctions = null;
            loadedFp = "err";
            return false;
        }
    }

    public static String fingerprint(Path f) {
        if (f == null || !Files.exists(f)) return "none";
        try {
            return Files.size(f) + "-" + Files.getLastModifiedTime(f).toMillis();
        } catch (IOException e) {
            return "err";
        }
    }

    // ------------------------------------------------------------ 内容推算

    /** 小牌内容 */
    public static final class Small {
        public String cn = "未知道路";
        public String en = "Unknown Rd";
        /** 背面那块牌（朝向反方向）的路名 */
        public String cnBack = "未知道路";
        public String enBack = "Unknown Rd";
        public boolean eastWest = true;      // 东西走向用蓝底模板
    }

    /** 小牌：取最近的有名路段（正面），背面取反方向的最近路段 */
    public static Small smallAt(double x, double z) {
        return smallAt(x, z, 0);
    }

    /**
     * 灯杆路名牌（挂在红绿灯横杆上那块）的路名。
     * <p>
     * ⚠⚠ <b>语义和小路牌（{@link #smallAt}）正好相反。</b>
     * 小路牌是<b>侧立</b>在路边的：牌面朝南北 ⇒ 它服务的是沿东西向开的车 ⇒ 取东西向那条路。
     * 而灯杆上的路名牌是<b>顺着道路走向</b>挂的：牌面朝哪个方向，就显示那个方向的本路名。
     * <pre>
     *   小路牌 : 朝南北(0/2) → 取东西向(axis=2)   朝东西(1/3) → 取南北向(axis=1)
     *   灯杆牌 : 朝南北(0/2) → 取南北向(axis=1)   朝东西(1/3) → 取东西向(axis=2)   ← 相反
     * </pre>
     * ⚠ 以前这里直接调 {@code smallAt}，于是灯杆牌写的是「和挂的方向垂直」那条路 ——
     * 明明挂在南北向路的上方，牌上却是东西向那条路的名字。
     */
    public static Small roadNameAt(double x, double z, int facing) {
        Small s = new Small();
        if (roadNet == null) return s;
        int wantAxis = (facing == 0 || facing == 2) ? 1 : 2;
        RoadNet.Seg seg = roadNet.nearestNamedSeg(x, z, 60, roadNet, wantAxis);
        if (seg == null) seg = roadNet.nearestNamedSeg(x, z, 60, roadNet, 0);
        if (seg == null) return s;
        s.cn = seg.name;
        s.en = en(seg.name);
        RoadNet.Node a = roadNet.node(seg.from), b = roadNet.node(seg.to);
        if (a != null && b != null) {
            s.eastWest = Math.abs(b.x - a.x) >= Math.abs(b.z - a.z);
        }
        return s;
    }

    public static Small smallAt(double x, double z, int facing) {
        Small s = new Small();
        if (roadNet == null) return s;
        // ⚠⚠ 小牌是<b>侧立</b>在路边的：牌面朝哪边，说明它服务的车流是<b>垂直</b>于那个方向跑的。
        //    牌面朝南/北（facing 0/2）→ 立在<b>东西向</b>道路旁、给沿东西向开的车看 →
        //        牌面左右是东西、该取<b>东西向</b>那条路（axis=2）
        //    牌面朝东/西（facing 1/3）→ 立在<b>南北向</b>道路旁 →
        //        牌面左右是南北、该取<b>南北向</b>那条路（axis=1）
        //    ⚠ 这里以前写反了（朝南北却取南北向），于是牌面左右印着东西、
        //      写的却是南北向那条路的名字 —— 就是「方向反了」的直接来源。
        int wantAxis = (facing == 0 || facing == 2) ? 2 : 1;
        RoadNet.Seg seg = roadNet.nearestNamedSeg(x, z, 60, roadNet, wantAxis);
        // 该走向上没有有名路段 → 退回「不限走向」，总比空牌好
        if (seg == null) seg = roadNet.nearestNamedSeg(x, z, 60, roadNet, 0);
        if (seg == null) return s;
        s.cn = seg.name;
        s.en = en(seg.name);
        RoadNet.Node a = roadNet.node(seg.from), b = roadNet.node(seg.to);
        if (a != null && b != null) {
            s.eastWest = Math.abs(b.x - a.x) >= Math.abs(b.z - a.z);
        }
        // 背面：从牌子往反方向偏移一点再找最近路段（找不到就沿用正面）
        double[] back = backOffset(facing, 24);
        RoadNet.Seg segBack = roadNet.nearestNamedSeg(x + back[0], z + back[1], 160, roadNet, wantAxis);
        if (segBack == null) segBack = roadNet.nearestNamedSeg(x + back[0], z + back[1], 160, roadNet, 0);
        if (segBack != null && segBack.name != null && !segBack.name.isEmpty()) {
            s.cnBack = segBack.name;
            s.enBack = en(segBack.name);
        } else {
            s.cnBack = s.cn;
            s.enBack = s.en;
        }
        return s;
    }

    /** facing: 0 北 1 东 2 南 3 西 → 反方向的单位偏移 */
    private static double[] backOffset(int facing, double dist) {
        return switch (Math.floorMod(facing, 4)) {
            case 1 -> new double[]{-dist, 0};    // 朝东 → 背面朝西
            case 2 -> new double[]{0, -dist};    // 朝南 → 背面朝北
            case 3 -> new double[]{dist, 0};     // 朝西 → 背面朝东
            default -> new double[]{0, dist};    // 朝北 → 背面朝南
        };
    }

    /** 诊断：列出 (x,z) 附近的路口及其牌面朝向，用来查「牌子放下去不出数据」。 */
    public static String dumpJunctions(double x, double z, double radius) {
        if (junctions == null) return "路口数据未加载";
        StringBuilder sb = new StringBuilder("路口总数=" + junctions.size());
        int shown = 0;
        for (JunctionFinder.Junction j : junctions) {
            double d = Math.hypot(j.x - x, j.z - z);
            if (d > radius) continue;
            shown++;
            sb.append("\n  (").append(Math.round(j.x)).append(',').append(Math.round(j.z))
                    .append(") 距离=").append(Math.round(d)).append(" 牌面=").append(j.panels.size());
            for (JunctionFinder.Panel p : j.panels) {
                sb.append(" [").append(p.heading)
                        .append(" 本=").append(p.current == null ? "" : p.current)
                        .append(" 横=").append(p.cross == null ? "" : p.cross)
                        .append(" 前=").append(p.ahead.isEmpty() ? "-" : p.ahead.get(0).name)
                        .append(" 左=").append(p.left.isEmpty() ? "-" : p.left.get(0).name)
                        .append(" 右=").append(p.right.isEmpty() ? "-" : p.right.get(0).name)
                        .append(']');
            }
        }
        if (shown == 0) sb.append("\n  ").append((int) radius).append(" 格内没有成功生成的路口");
        // 再列出「有候选路口、但生成不出牌面」的组 —— 这才是「明明有路口却查不到」的真相
        int emptyShown = 0;
        for (int[] g : JunctionFinder.EMPTY_GROUPS) {
            double d = Math.hypot(g[0] - x, g[1] - z);
            if (d > radius) continue;
            emptyShown++;
            sb.append("\n  [无牌面] (").append(g[0]).append(',').append(g[1])
                    .append(") 距离=").append(Math.round(d))
                    .append(" 节点数=").append(g[2]).append(" 有名路数=").append(g[3]);
        }
        if (emptyShown > 0) {
            sb.append("\n  以上 ").append(emptyShown).append(" 组：路口在数据里存在，但 buildPanels 生不出牌面");
        }
        return sb.toString();
    }

    /**
     * 找灯杆该认的那个路口，返回 {@code {x, z}}；找不到返回 null。
     * <p>
     * 用的就是大牌那套判据（{@link #bigAt} 同一个循环），所以<b>路牌和红绿灯认的是同一个路口</b>——
     * 不会再出现「牌子指着这个路口、灯却按另一个路口的相位变色」。
     * 区别只有一点：这里不要求路口有该朝向的牌面（灯杆可能在没有大牌的路口），
     * 所以只要路口在前进方向上、且距离够近就认。
     */
    public static double[] nearestJunction(double x, double z, int facing) {
        return nearestJunction(x, z, facing, Double.NaN);
    }

    /** 诊断用：路口数与 SIGN_LEVEL_TOL（给 /lupai diag 用） */
    public static int junctionTotal() {
        return junctions == null ? 0 : junctions.size();
    }

    public static double signLevelTol() {
        return SIGN_LEVEL_TOL;
    }

    /**
     * 诊断用：列出离 (x,z) 最近的几个路口，<b>不筛层</b>，带上「路网原始 y → 实际用的 y」。
     * 这样 {@code /lupai diag} 能直接看出沥青重算有没有生效。
     */
    public static List<JunctionFinder.Junction> nearestFew(double x, double z, int count) {
        if (junctions == null) return List.of();
        List<JunctionFinder.Junction> copy = new ArrayList<>(junctions);
        copy.sort(java.util.Comparator.comparingDouble(j -> Math.hypot(j.x - x, j.z - z)));
        return copy.size() > count ? copy.subList(0, count) : copy;
    }

    /** 灯杆认路口；signY 有效时只认同层的路口（地面灯杆不认头顶高架路口） */
    public static double[] nearestJunction(double x, double z, int facing, double signY) {
        if (junctions == null || junctions.isEmpty()) return null;
        double[] dir = facingDir(facing);
        JunctionFinder.Junction best = null;
        double bestD = Double.MAX_VALUE;
        for (JunctionFinder.Junction j : junctions) {
            double dx = j.x - x;
            double dz = j.z - z;
            double d = Math.hypot(dx, dz);
            if (d > 100 || d >= bestD) continue;
            if (!Double.isNaN(signY) && Math.abs(liveJunctionY(j) - signY) > SIGN_LEVEL_TOL) continue;
            if (!inFront(dx, dz, d, dir)) continue;
            bestD = d;
            best = j;
        }
        if (best == null) return null;
        return new double[]{best.x, best.z};
    }

    /** 诊断用：当前认出来的路口数量 */
    public static int junctionCount() {
        return junctions == null ? 0 : junctions.size();
    }

    /**
     * 判定「路口与牌子同层」的高度容差（格）。
     * <p>
     * 牌子方块的 y 和路网记录的路面 y 天然差几格（牌挂在杆上），实测地面牌 y=72、
     * 地面路口 y=82，差 10；而高架路口 y=137，差 65。取 25 能稳稳分开两者。
     * <p>
     * ⚠ 不按高度筛会出大问题：实测牌子 (149,-653) 地面 y=72，
     * 平面距离最近的是 <b>y=137 的高架路口 node236（44 格）</b>，
     * 真正该用的地面路口 node283（51 格）反而更远 ——
     * 结果整块牌取的全是高架那一层的路（前方空、左右是幸福巷/中心街）。
     */
    private static final double SIGN_LEVEL_TOL = 25.0;

    /** 大牌：取最近路口在该朝向的牌面（不筛高度，兼容旧调用） */
    public static JunctionFinder.Panel bigAt(double x, double z, int facing) {
        return bigAt(x, z, facing, Double.NaN);
    }

    /** 大牌：取最近路口在该朝向的牌面；signY 有效时只认同层的路口 */
    public static JunctionFinder.Panel bigAt(double x, double z, int facing, double signY) {
        if (junctions == null || junctions.isEmpty()) return null;
        String want = DIR_CN[Math.floorMod(facing, 4)];
        double[] dir = facingDir(facing);
        // ① 优先取<b>100 格内、在牌面前方</b>、并且有对应朝向牌面的最近路口 ——
        //    路口 100 格内必须有数据，这是硬要求；之前是先取全局最近的路口、
        //    再退而求其次用别的朝向，会出现「站在 A 路口却写出 B 路口的路名」。
        // ⚠ 必须判方向：只按直线距离取「最近」，牌子朝西时会把东边（背后）那个路口的数据
        //   印上去 —— 表现就是「明明还没到路口，却显示了下一个路口的名字」，
        //   而且距离只有十几米。
        JunctionFinder.Junction best = null;
        JunctionFinder.Panel bestPanel = null;
        double bestD = Double.MAX_VALUE;
        boolean bestHasData = false;
        for (JunctionFinder.Junction j : junctions) {
            double dx = j.x - x;
            double dz = j.z - z;
            double d = Math.hypot(dx, dz);
            if (d > 100) continue;
            // ⚠ 只认同层路口：地面牌不能取高架路口的数据（见 SIGN_LEVEL_TOL 注释）
            if (!Double.isNaN(signY) && Math.abs(liveJunctionY(j) - signY) > SIGN_LEVEL_TOL) continue;
            if (!inFront(dx, dz, d, dir)) continue;
            for (JunctionFinder.Panel p : j.panels) {
                if (!want.equals(p.heading)) continue;
                // ⚠ 不能只挑最近的路口：主辅路并行/立交时，最近那个路口的路名大半是「××辅路」
                //   和一堆无名段，panel 拼不出菱形和前方；隔两格的才是真正的主路口。
                //   所以「已经有有内容的候选」时，不让「更近但没内容」的顶掉它。
                boolean hasData = (p.cross != null && !p.cross.isEmpty())
                        || (p.ahead != null && !p.ahead.isEmpty());
                if (bestPanel != null) {
                    if (bestHasData && !hasData) continue;
                    if (bestHasData == hasData && d >= bestD) continue;
                    if (!bestHasData && hasData && d > 200) continue;
                }
                bestD = d;
                best = j;
                bestPanel = p;
                bestHasData = hasData;
                break;
            }
        }
        if (bestPanel != null) return withDist(bestPanel, (int) Math.round(bestD));

        // ② 100 格内前方没有该朝向的牌面 → 放宽到 200 格，同样只认前方
        // ⚠⚠ <b>这里也必须筛层。</b>以前只判了距离和方向，一个 {@code j.y} 判断都没有：
        //   于是 ① 段因为「层不符」筛空之后，② 段会把「200 格内前方最近的路口」无条件返回 ——
        //   而那恰好就是改动之前的那个答案。结果就是「改了取数逻辑，牌面一字未变」，
        //   而且不留任何痕迹，从外部完全看不出是「生效了但被这里覆盖」还是「压根没生效」。
        //   宁可返回 null（客户端画空模板），也不要静默给出错层的数据。
        bestD = Double.MAX_VALUE;
        int skippedByLevel = 0;
        JunctionFinder.Panel best2 = null;
        for (JunctionFinder.Junction j : junctions) {
            double dx = j.x - x;
            double dz = j.z - z;
            double d = Math.hypot(dx, dz);
            if (d > 200 || d >= bestD) continue;
            if (!Double.isNaN(signY) && Math.abs(liveJunctionY(j) - signY) > SIGN_LEVEL_TOL) {
                skippedByLevel++;
                continue;
            }
            if (!inFront(dx, dz, d, dir)) continue;
            // ⚠⚠ <b>必须真有这个朝向的面板，不能靠 panels.get(0) 兜底。</b>
            //   实测 (886,-610) 地面路口只有「东/南/北」三个面板（往西那条腿属于高架层），
            //   于是朝西的牌子匹配不到「西」，最后退到 panels.get(0) = 东向面板 ——
            //   东西两块牌内容一模一样，就是这么来的。
            JunctionFinder.Panel hit = null;
            for (JunctionFinder.Panel p : j.panels) {
                if (want.equals(p.heading)) {
                    hit = p;
                    break;
                }
            }
            if (hit == null) continue;
            bestD = d;
            best = j;
            best2 = hit;
        }
        if (best2 != null) return withDist(best2, (int) Math.round(bestD));

        // ③ 最后兜底：<b>不限层</b>，但仍然要求「有该朝向的面板」。
        //   宁可返回 null（客户端画空模板），也不要拿别的朝向凑数 ——
        //   那会让东/西两块牌的版面完全一样，比空着更难排查。
        bestD = Double.MAX_VALUE;
        JunctionFinder.Panel best3 = null;
        for (JunctionFinder.Junction j : junctions) {
            double dx = j.x - x;
            double dz = j.z - z;
            double d = Math.hypot(dx, dz);
            if (d > 200 || d >= bestD) continue;
            if (!inFront(dx, dz, d, dir)) continue;
            JunctionFinder.Panel hit = null;
            for (JunctionFinder.Panel p : j.panels) {
                if (want.equals(p.heading)) {
                    hit = p;
                    break;
                }
            }
            if (hit == null) continue;
            bestD = d;
            best = j;
            best3 = hit;
        }
        if (best3 == null) {
            Lupai.LOG.info("[lupai] 大牌无可用面板 pos=({},{}) 朝向={} signY={} 跳过异层路口={} 个",
                    (int) x, (int) z, want, Math.round(signY), skippedByLevel);
            return null;
        }
        if (!Double.isNaN(signY)) {
            Lupai.LOG.info("[lupai] 大牌层兜底 pos=({},{}) signY={} 命中路口y={} 距={} 跳过同层路口={} 个",
                    (int) x, (int) z, Math.round(signY), Math.round(best.y),
                    Math.round(bestD), skippedByLevel);
        }
        return withDist(best3, (int) Math.round(bestD));
    }

    /**
     * 路口是否在牌面的前进方向上。
     * <p>
     * 允许约 ±57°（dot &gt; 0.55）：路口多半在斜前方，卡太死会什么都找不到；
     * 但必须排除背后 —— 背后那个路口的名字一旦印到牌上，就是「还没到路口却写着下个路口」。
     * <p>
     * 距离极近（&lt; 1 格，牌子就压在路口节点上）时方向算不出来，按"在前方"处理，
     * 否则这种位置的牌子会一块都出不来。
     */
    private static boolean inFront(double dx, double dz, double d, double[] dir) {
        if (d < 1.0) return true;
        double dot = (dx * dir[0] + dz * dir[1]) / d;
        return dot > 0.55;
    }

    /** facing → 前进方向单位向量：0 北(-Z) 1 东(+X) 2 南(+Z) 3 西(-X) */
    private static double[] facingDir(int facing) {
        return switch (Math.floorMod(facing, 4)) {
            case 1 -> new double[]{1.0, 0.0};    // 东
            case 2 -> new double[]{0.0, 1.0};    // 南
            case 3 -> new double[]{-1.0, 0.0};   // 西
            default -> new double[]{0.0, -1.0};  // 北
        };
    }

    /** 复制一份 panel 并写上「牌到路口的距离」，不要改 junctions 里的共享对象 */
    private static JunctionFinder.Panel withDist(JunctionFinder.Panel src, int dist) {
        JunctionFinder.Panel p = new JunctionFinder.Panel();
        p.heading = src.heading;
        p.deg = src.deg;
        p.current = src.current;
        p.cross = src.cross;
        p.junctionDist = dist;
        p.ahead = src.ahead;
        p.left = src.left;
        p.right = src.right;
        return p;
    }

    /** 把大牌内容压成一段可存 NBT 的紧凑字符串 */
    public static String encode(JunctionFinder.Panel p) {
        if (p == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(p.current).append('\u0001')
                .append(p.cross).append('\u0001')
                .append(p.heading).append('\u0001')
                .append(p.junctionDist).append('\u0001')
                .append(hits(p.ahead)).append('\u0001')
                .append(hits(p.left)).append('\u0001')
                .append(hits(p.right));
        return sb.toString();
    }

    private static String hits(List<JunctionFinder.Hit> hs) {
        StringBuilder sb = new StringBuilder();
        for (JunctionFinder.Hit h : hs) {
            if (sb.length() > 0) sb.append('\u0002');
            sb.append(h.name).append(':').append(h.dist);
        }
        return sb.toString();
    }

    /** 还原大牌内容 */
    public static JunctionFinder.Panel decode(String s) {
        if (s == null || s.isEmpty()) return null;
        String[] f = s.split("\u0001", -1);
        if (f.length < 7) return null;
        JunctionFinder.Panel p = new JunctionFinder.Panel();
        p.current = f[0];
        p.cross = f[1];
        p.heading = f[2];
        try {
            p.junctionDist = Integer.parseInt(f[3]);
        } catch (NumberFormatException ignored) {
            p.junctionDist = 0;
        }
        p.ahead = parseHits(f[4]);
        p.left = parseHits(f[5]);
        p.right = parseHits(f[6]);
        return p;
    }

    private static List<JunctionFinder.Hit> parseHits(String s) {
        List<JunctionFinder.Hit> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String part : s.split("\u0002")) {
            int i = part.lastIndexOf(':');
            if (i < 0) continue;
            try {
                out.add(new JunctionFinder.Hit(part.substring(0, i),
                        Integer.parseInt(part.substring(i + 1))));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }
}
