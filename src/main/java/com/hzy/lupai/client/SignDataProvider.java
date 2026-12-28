package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.cache.SignCache;
import com.hzy.lupai.data.JunctionFinder;
import com.hzy.lupai.data.SignContent;
import com.hzy.lupai.poster.PosterLibrary;
import com.hzy.lupai.render.LargeSignPainter;
import com.hzy.lupai.render.SmallSignPainter;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.imageio.ImageIO;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
  * 路牌贴图生成（客户端）。
  * <p>
  * 内容来源优先级：
  * <ol>
  * <li>BlockEntity 里服务端算好的内容 —— 多人游戏的正路，全服一致；</li>
  * <li>BE 为空（旧存档 / 服务端没数据）时，回退到客户端本地按坐标推算。</li>
  * </ol>
  * 绘制结果走 {@link SignCache}：首次生成后写盘，之后直接读缓存。
 */
public final class SignDataProvider {

    private static SmallSignPainter smallPainter;
    private static LargeSignPainter bigPainter;

    /** 内置 sign.ttf 的 base font —— 默认就用它，用户没选字体或选了本机没有的字体都回退到这里 */
    private static Font builtinFont;
    /** 交通 B 型字体（出口编号小牌的数字用），见 jtbz.ttf */
    private static Font bTypeFont;

    /**
      * 按字体族名缓存的 painter。
      * <p>
      * 以前 painter 是全局单例、字体写死 sign.ttf；现在每个牌子可以各用各的字体，
      * 所以按字体名缓存 —— 同一字体的所有牌子仍共用一份 painter，不会每个方块实体都新建。
     */
    private static final java.util.Map<String, LargeSignPainter> BIG_BY_FONT = new java.util.HashMap<>();
    private static final java.util.Map<String, SmallSignPainter> SMALL_BY_FONT = new java.util.HashMap<>();

    /**
      * 字体族名 → 实际 Font；本机没有这个字体就回退内置交通字体。
      * <p>
      * public 是因为灯杆路名牌也要用同一套字体（保证同一世界里牌子和路名牌字形一致）。
     */
    public static Font fontFor(String family) {
        ensureAssets();
        Font f = FontLibrary.get(family);
        return f != null ? f : builtinFont;
    }

    /** 交通 B 型字体（数字/编号用；jtbz.ttf）。供牌面编辑器把数字字符用 B 型加粗渲染。 */
    public static Font bTypeFont() {
        ensureAssets();
        return bTypeFont;
    }

    /** 取这个字体对应的大牌 painter（内置字体统一用 "" 作 key） */
    private static LargeSignPainter bigFor(String family) {
        ensureAssets();
        if (builtinFont == null) return null;
        String k = FontLibrary.get(family) == null ? "" : family;
        return BIG_BY_FONT.computeIfAbsent(k, x -> new LargeSignPainter(fontFor(x)));
    }

    private static SmallSignPainter smallFor(String family) {
        ensureAssets();
        if (builtinFont == null) return null;
        String k = FontLibrary.get(family) == null ? "" : family;
        return SMALL_BY_FONT.computeIfAbsent(k, x -> new SmallSignPainter(fontFor(x), fontFor(x)));
    }
    private static BufferedImage smallTplEw, smallTplNs, bigBase;
    /** 出口编号小牌底图（预制贴图：绿底白边 + 「出口」+ 白色椭圆，不带编号） */
    private static BufferedImage exitBadge;

    private SignDataProvider() {
    }

    // 资源

    private static BufferedImage readRes(String path) {
        try (InputStream in = SignDataProvider.class.getResourceAsStream(path)) {
            if (in == null) {
                Lupai.LOG.error("资源不存在: {}", path);
                return null;
            }
            return ImageIO.read(in);
        } catch (IOException e) {
            Lupai.LOG.error("读取资源失败: {}", path, e);
            return null;
        }
    }

    static synchronized void ensureAssets() {
        if (smallPainter != null) return;
        Font font = loadBuiltinFont();
        builtinFont = font;
        bTypeFont = loadBTypeFont();
        smallPainter = new SmallSignPainter(font, font);
        bigPainter = new LargeSignPainter(font);
        smallTplEw = readRes("/assets/lupai/textures/sign/small_ew.png");
        smallTplNs = readRes("/assets/lupai/textures/sign/small_ns.png");
        bigBase = readRes("/assets/lupai/textures/sign/big_base.png");
        exitBadge = readRes("/assets/lupai/textures/sign/exit_badge.png");
    }

    /**
      * 内置字体加载：先解压到 config/lupai/fonts/sign.ttf，再按 File 加载。
      * <p>
      * 绝对不能用 Font.createFont(int, InputStream)：JDK 的实现会把这个流
      * 整个复制到系统临时目录（%TEMP%\+~JF*.tmp），本机实测 1.20.1 Forge 每启动一次
      * 就多一个 2,093,036 B 的文件 —— 和 assets/lupai/font/sign.ttf 的字节数
      * 一模一样。客户端被强杀时 JVM 来不及清，会堆成 GB 级垃圾（历史峰值 12 GB / 45 GB）。
      * 改成 createFont(int, File) 后不产生任何临时文件。
      * <p>
      * 解压只在文件不存在或长度为 0 时做（幂等），所以正常情况每个玩家只会写一次。
     */
    private static Font loadBuiltinFont() {
        java.nio.file.Path fontFile = FMLPaths.CONFIGDIR.get()
                .resolve("lupai").resolve("fonts").resolve("sign.ttf");
        try {
            boolean ok = java.nio.file.Files.exists(fontFile) && java.nio.file.Files.size(fontFile) > 0;
            if (!ok) {
                java.nio.file.Files.createDirectories(fontFile.getParent());
                try (InputStream in = SignDataProvider.class.getResourceAsStream(FONT_RES)) {
                    if (in != null) {
                        java.nio.file.Files.copy(in, fontFile,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        ok = java.nio.file.Files.exists(fontFile)
                                && java.nio.file.Files.size(fontFile) > 0;
                    }
                }
            }
            if (ok) {
                return Font.createFont(Font.TRUETYPE_FONT, fontFile.toFile());
            }
            Lupai.LOG.error("字体缺失（{} 解压失败），回退系统字体", FONT_RES);
        } catch (Exception e) {
            Lupai.LOG.error("加载内置字体失败，回退系统字体", e);
        }
        return new Font("SansSerif", Font.PLAIN, 64);
    }

    /** 内置字体在 jar 里的路径 */
    private static final String FONT_RES = "/assets/lupai/font/sign.ttf";

    /** 交通 B 型字体在 jar 里的路径（编号数字用） */
    private static final String FONT_B_RES = "/assets/lupai/font/jtbz.ttf";

    /**
      * 加载交通 B 型字体（jtbz.ttf，只有 ASCII/数字）。
      * 和内置 A 型一样先解压到 config/lupai/fonts/ 再用 createFont(int, File)：
      * 避免 Font.createFont(int, InputStream) 的临时文件坑。
     */
    private static Font loadBTypeFont() {
        java.nio.file.Path fontFile = FMLPaths.CONFIGDIR.get()
                .resolve("lupai").resolve("fonts").resolve("jtbz.ttf");
        try {
            boolean ok = java.nio.file.Files.exists(fontFile)
                    && java.nio.file.Files.size(fontFile) > 0;
            if (!ok) {
                java.nio.file.Files.createDirectories(fontFile.getParent());
                try (InputStream in = SignDataProvider.class.getResourceAsStream(FONT_B_RES)) {
                    if (in != null) {
                        java.nio.file.Files.copy(in, fontFile,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        ok = java.nio.file.Files.exists(fontFile)
                                && java.nio.file.Files.size(fontFile) > 0;
                    }
                }
            }
            if (ok) return Font.createFont(Font.TRUETYPE_FONT, fontFile.toFile());
            Lupai.LOG.error("B 型字体缺失（{} 解压失败），编号回退内置字体", FONT_B_RES);
        } catch (Exception e) {
            Lupai.LOG.error("加载 B 型字体失败，编号回退内置字体", e);
        }
        return null;
    }

    // 数据

    /**
      * 客户端侧的路面探针（沥青定层）。
      * <p>
      * 必须是唯一静态实例：SignContent 用它判断「探针是否已装」，
      * 每次都 new 会导致反复重载整个路网。
      * <p>
      * SignContent 只认第一个设置它的探针（单人游戏里服务端通常先设），
      * 所以这里只是「服务端没设时的兜底」。
     */
    private static final JunctionFinder.SurfaceProbe CLIENT_PROBE = new JunctionFinder.SurfaceProbe() {
        @Override
        public boolean usable() {
            return net.minecraft.client.Minecraft.getInstance().level != null;
        }

        @Override
        public double roadY(int x, int z, double refY, int radius) {
            var lv = net.minecraft.client.Minecraft.getInstance().level;
            // 和 groundY 用同一个函数：路口高度用的是 lowestLevel（地面那层），
            // 牌子如果按「离牌子最近那层」取，多层沥青立交上两边会差几十格，
            // SIGN_LEVEL_TOL=25 一挡就筛空。语义统一成「路名牌认最下层」。
            return lv == null ? Double.NaN
                    : com.hzy.lupai.data.AsphaltProbe.nearestLevel(lv, x, z, refY, 128, radius);
        }

        @Override
        public double groundY(int x, int z, double refY, int radius) {
            var lv = net.minecraft.client.Minecraft.getInstance().level;
            return lv == null ? Double.NaN
                    : com.hzy.lupai.data.AsphaltProbe.lowestLevel(lv, x, z, refY, 128, radius);
        }
    };

    /**
      * 客户端侧的数据目录候选（单人存档 + 全局）。
      * <p>
      * 全局节流 1 秒。这个方法是渲染线程每帧被调用的（小牌贴图
      * smallTexture、大牌 bigTexture 都走它），而它内部要做
      * collectDataRoots + findDataFile（两趟 Files.walk）。
      * 实测「点小牌就卡」就是这么来的：一个路口四五块小牌，每帧几十趟目录遍历。
      * <p>
      * 节流期间直接返回「当前是否就绪」，语义不变（调用方只关心能不能取数据）。
     */
    public static boolean ensureLoaded() {
        // 1 秒内只真正检查一次文件；其余调用直接给就绪状态
        if (!SignContent.probeGate()) return SignContent.isReady();
        List<Path> roots = new ArrayList<>();
        String worldKey = null;
        try {
            var mc = net.minecraft.client.Minecraft.getInstance();
            var sp = mc.getSingleplayerServer();
            if (sp != null) {
                Path root = sp.getWorldPath(LevelResource.ROOT);
                roots.add(root.resolve("config").resolve("howtogo"));
                // 不能用 root.getFileName()：单人世界里 getWorldPath(ROOT) 可能返回 "."
                // （存档就在游戏目录下时），getFileName() 于是得到 "."，worldKey 变成 "sp_."，
                // 永远匹配不上，一直在「回退到最新一份」——实测日志里刷了几百条这个警告。
                // 存档名要用 getWorldData().getLevelName()，它就是 howtogo 里 .world 写的东西。
                String levelName = null;
                try {
                    levelName = sp.getWorldData().getLevelName();
                } catch (Throwable ignored) {
                }
                if (levelName != null && !levelName.isEmpty()) {
                    worldKey = "sp_" + levelName;
                } else {
                    worldKey = "sp_" + root.getFileName();
                }
            } else if (mc.getCurrentServer() != null) {
                String ip = mc.getCurrentServer().ip;
                int colon = ip.indexOf(':');
                if (colon > 0) ip = ip.substring(0, colon);
                worldKey = "mp_" + ip;
            }
        } catch (Throwable ignored) {
        }
        roots.add(FMLPaths.GAMEDIR.get().resolve("config").resolve("howtogo"));
        // 服务端没设探针时（比如专用服务器路径没走到）由客户端兜底，避免一直按牌子 y 判层
        SignContent.setSurfaceProbe(CLIENT_PROBE);
        // t13：把当前维度 id 传给数据源，howtogo-connect 共建时由内存路网（ServerRoads / RoadStore）优先供给
        String dimensionId = null;
        try {
            var lvl = net.minecraft.client.Minecraft.getInstance().level;
            if (lvl != null) dimensionId = lvl.dimension().location().toString();
        } catch (Throwable ignored) {
        }
        return SignContent.ensureLoadedForDimension(roots, worldKey, dimensionId);
    }

    // 贴图生成

    /** 小牌贴图：内容优先取 BE（服务端算的），为空再本地算 */
    public static BufferedImage smallTexture(SignBlockEntity be, String theme) {
        ensureAssets();
        if (smallPainter == null) return null;

        int facing = be.getFacing();
        String cn = be.getRoadName();
        String en = be.getRoadEn();
        // 布局由「牌子的物理朝向」决定，不能由「路的走向」决定。
        // 牌面左/右对应世界哪个方向，只取决于你从哪边看这块牌：
        // 朝南北的牌 → 牌面左右是东西 → 用 ew 模板
        // 朝东西的牌 → 牌面左右是南北 → 用 ns 模板
        // 上一版改成「跟着路的走向」，结果朝南的牌被画成南北布局，
        // 你从北往南看时「左边是东」却被印上「◄北」，方向就反了。
        // 路名仍然由 smallAt(..., facing) 按朝向筛选，两者本来就该一致。
        boolean eastWest = (facing == 0 || facing == 2);

        var region = com.hzy.lupai.block.RegionalSignBlock.style(be.getBlockState());
        if ((cn == null || cn.isEmpty()) && (region == null || !be.isManualEdit())) {
            if (!ensureLoaded() && region == null) {
                if (!be.isManualEdit()) return null;
                cn = en = "";
            } else {
                double x = be.getBlockPos().getX() + 0.5;
                double z = be.getBlockPos().getZ() + 0.5;
                SignContent.Small s = SignContent.smallAt(x, z, facing);
                cn = s.cn;
                en = s.en;
            }
        }

        if (region != null) {
            String a = be.isManualEdit() ? be.getCustomText().getOrDefault("small_front", "") : "";
            String b = be.isManualEdit() ? be.getCustomText().getOrDefault("small_back", "") : "";
            String baseCn = stripAux(cn == null ? "" : cn), baseEn = stripAuxEn(en == null ? "" : en);
            String key = String.join("\u0001", region.id, "v1", baseCn, baseEn, a, b, Integer.toString(facing), be.getFontFamily());
            return SignCache.getOrCreate(be.getBlockPos(), key, () -> com.hzy.lupai.render.RegionalSignPainter.paint(
                    region, baseCn, baseEn, a, b, facing, FontLibrary.get(be.getFontFamily())));
        }
        BufferedImage tpl = eastWest ? smallTplEw : smallTplNs;
        if (tpl == null) return null;

        // 手动编辑：正面 / 背面分别可覆盖（格式同大牌，支持「中文|English」）
        String backCn = cn, backEn = en;
        if (be.isManualEdit()) {
            var ct = be.getCustomText();
            String[] f = splitCnEn(ct.get("small_front"), cn, en);
            cn = f[0];
            en = f[1];
            String[] b = splitCnEn(ct.get("small_back"), cn, en);
            backCn = b[0];
            backEn = b[1];
        }

        // 小牌规则：一律不写「辅道 / 辅路」，英文也不写 Aux.
        cn = stripAux(cn);
        en = stripAuxEn(en);
        backCn = stripAux(backCn);
        backEn = stripAuxEn(backEn);

        final String fCn = cn;
        final String fEn = en;
        final String bCn = backCn;
        final String bEn = backEn;
        final SmallSignPainter sp = smallFor(be.getFontFamily());
        if (sp == null) return null;
        String key = "small|L8|" + theme + "\u0001" + fCn + "\u0001" + fEn + "\u0001" + bCn
                + "\u0001" + bEn + "\u0001" + eastWest + "\u0001f" + be.getFontFamily();
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> sp.generate(tpl, fCn, fEn, bCn, bEn));
    }

    /** 大牌贴图：内容优先取 BE（服务端 encode 的字符串），为空再本地算 */
    public static BufferedImage bigTexture(SignBlockEntity be, String theme) {
        return bigTexture(be, theme, 0);
    }

    /** @param side 0=左侧牌面 1=右侧镜像牌面（海报牌双面用） */
    public static BufferedImage bigTexture(SignBlockEntity be, String theme, int side) {
        ensureAssets();
        if (bigPainter == null || bigBase == null) return null;

        // 海报牌：牌面就是自定义图片，不走路网逻辑
        boolean isPoster = be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && (sb.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER
                    || sb.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER2);
        if (isPoster || be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            // 这行别每次 bigTexture 都打：bigTexture 会被渲染线程反复调用，
            // 一分钟能刷几百行（之前就是每帧刷屏）。只在第一次或改了图时打一条就够。
            return posterTexture(be, side);
        }

        // 版本低于当前逻辑（旧存档/旧 jar 放的牌）→ 忽略 BE 里的旧内容，按新逻辑本地重算
        JunctionFinder.Panel p = be.getBuildVer() >= SignContent.cacheTag()
                ? SignContent.decode(be.getLayoutJson()) : null;
        if (p == null) {
            // 没有路网数据 / 这块牌的位置不在任何路口 —— 用空模板（底图 + 方向字）画，
            // 不能用占位图，也不能返回 null：牌得是「能进去写字的那张底牌」。
            if (!ensureLoaded()) return emptyBigTexture(be, theme);
            double x = be.getBlockPos().getX() + 0.5;
            double z = be.getBlockPos().getZ() + 0.5;
            // 牌面朝哪个方向 = 来车在往反方向行驶，所以取「来车行驶方向」那一面
            // 层判据用探到的沥青层，不用牌子自己的 y ——
            // 路网里的 segment.y 不是世界高度（见 AsphaltProbe 的类注释）。
            // 和服务端保持完全一致：同一个函数（lowestLevel）+ 同样的扫描深度 128。
            // 以前这里是 nearestLevel + 48，两边的层语义和窗口都不一样，
            // 多层沥青或牌子挂得高时会得出不同的 y，牌面和路口就永远对不上。
            double roadY = com.hzy.lupai.data.AsphaltProbe.nearestLevel(
                    net.minecraft.client.Minecraft.getInstance().level,
                    be.getBlockPos().getX(), be.getBlockPos().getZ(),
                    be.getBlockPos().getY(), 128, 10);
            p = SignContent.bigAt(x, z, Math.floorMod(be.getFacing() + 2, 4),
                    Double.isNaN(roadY) ? be.getBlockPos().getY() : roadY);
            if (p == null) {
                com.hzy.lupai.Lupai.LOG.info(
                        "[lupai] 大牌无数据 pos={} facing={} want={} 路口数={}",
                        be.getBlockPos(), be.getFacing(),
                        SignContent.DIR_CN[Math.floorMod(be.getFacing() + 2, 4)],
                        SignContent.junctionCount());
                return emptyBigTexture(be, theme);
            }
            com.hzy.lupai.Lupai.LOG.info(
                    "[lupai] 大牌数据 pos={} facing={} 本路={} 菱形={} 前方={} 左={} 右={}",
                    be.getBlockPos(), be.getFacing(), p.current, p.cross,
                    p.ahead.isEmpty() ? "(空)" : p.ahead.get(0).name + "/" + p.ahead.get(0).dist,
                    p.left.isEmpty() ? "(空)" : p.left.get(0).name,
                    p.right.isEmpty() ? "(空)" : p.right.get(0).name);
        }

        final JunctionFinder.Panel panel = p;
        final int facing = be.getFacing();

        List<LargeSignPainter.Text> texts = new ArrayList<>();
        // 方向取的是「看这块牌的人在往哪走」：牌面朝北 → 来车向南 → 标「南」
        int dirIdx = Math.floorMod(facing + 2, 4);
        texts.add(new LargeSignPainter.Text("north",
                SignContent.DIR_CN[dirIdx] + " " + SignContent.DIR_EN[dirIdx], null));

        // 顶部主路名：下一个路口相交的路名（ahead[0]）+ 距离
        // 没有前方路口时不要回退到 cross：菱形那一格已经在显示 cross 了，
        // 回退会让牌面上同一个路名印两次，而且 cross 本来就没有距离可写
        // （只有 ahead 的 Hit 带距离），看起来就是「顶部写了路名但不写距离」。
        if (!panel.ahead.isEmpty()) {
            JunctionFinder.Hit h0 = panel.ahead.get(0);
            texts.add(new LargeSignPainter.Text("top_name", h0.name, SignContent.en(h0.name)));
            texts.add(new LargeSignPainter.Text("top_dist",
                    "(" + fmtDist(h0.dist) + ")", null));
        }

        // 中间菱形：当前路口交汇（横穿）的那条路。JunctionFinder 第 347 行已用 sameRoad
        // 把「同一物理路被拆段」的情况清成空，这里直接取，不再重复过滤。
        texts.add(new LargeSignPainter.Text("cross",
                panel.cross == null ? "" : panel.cross, null));

        // 左侧：左转之后第一个交叉的路名
        if (!panel.left.isEmpty()) {
            JunctionFinder.Hit l0 = panel.left.get(0);
            texts.add(new LargeSignPainter.Text("left_name", l0.name, SignContent.en(l0.name)));
            texts.add(new LargeSignPainter.Text("left_dist",
                    "(" + fmtDist(l0.dist) + ")", null));
        }

        // 右侧：右转之后第一个交叉的路名
        if (!panel.right.isEmpty()) {
            JunctionFinder.Hit r0 = panel.right.get(0);
            texts.add(new LargeSignPainter.Text("right_name", r0.name, SignContent.en(r0.name)));
            texts.add(new LargeSignPainter.Text("right_dist",
                    "(" + fmtDist(r0.dist) + ")", null));
        }

        // 底部白条：下下一个 + 下下下一个路口（ahead[1]、ahead[2]）
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 2 && i < panel.ahead.size(); i++) {
            JunctionFinder.Hit h = panel.ahead.get(i);
            if (sb.length() > 0) sb.append(' ');
            sb.append(h.name).append(' ').append(fmtDist(h.dist));
        }
        if (sb.length() > 0) {
            texts.add(new LargeSignPainter.Text("bottom", sb.toString(), null));
        }

        // 手动编辑过就用自定义文字覆盖（没有对应槽位的再补一个）
        final List<LargeSignPainter.Text> finalTexts = applyCustomText(be, texts);

        final LargeSignPainter bp = bigFor(be.getFontFamily());
        if (bp == null) return null;
        // LAYOUT 版本号进 key：改了版面/槽位必须换代，否则会命中旧缓存图，看到的永远是老布局
        // 字体也进 key：换字体同样必须换代，不然牌子纹理会一直是旧字体的
        //
        // 这里只能放 BUILD_VER（代码版本），不能放 cacheTag()（含 dataRev 数据版本）。
        // 原因：玩家改一个路名 → dataRev+1 → cacheTag 变 → 若 key 用了 cacheTag，
        // 则全世界每一块牌的贴图缓存 key 同时失效 ⇒ 全部重绘 2268×1513 + 重新上传 GPU，
        // 这就是「改完路名又卡了一次」的直接放大器（实测 fastmovelow record 到改名后
        // max=378.6ms、尖峰 177.1ms）。
        // 而「内容有没有变」其实已经由 key 里的 panel.current / panel.cross / ahead / left / right
        // 完整表达：只有被改名波及的那几块牌，paint 出来的内容才不同、key 才会变。
        // BUILD_VER 保留在 key 里，是为了「我们改了绘制代码但内容没变」时也能换代重画。
        String key = "big|L" + SignContent.BUILD_VER + "|" + theme + "|" + panel.current + "|" + panel.cross
                + "|" + panel.heading + "|" + fmtDist(panel.junctionDist)
                + "|" + describe(panel.ahead)
                + "|" + describe(panel.left) + "|" + describe(panel.right)
                + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode()
                + "|f" + be.getFontFamily();
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> bp.paint(bigBase, finalTexts));
    }

    /**
      * 没有路网数据时的空模板：用同一张 bigBase 底图，只写方向字，
      * 路名留空；手动编辑过的内容照常覆盖上去。
      * <p>
      * 这样牌面本身就是「可以进去写字的那张底牌」，而不是一张画死的占位图 ——
      * 右键进去填字、或者以后补上路网数据，牌面都会跟着变。
     */
    private static BufferedImage emptyBigTexture(SignBlockEntity be, String theme) {
        ensureAssets();
        final LargeSignPainter bp = bigFor(be.getFontFamily());
        if (bp == null || bigBase == null) return null;

        int facing = be.getFacing();
        int dirIdx = Math.floorMod(facing + 2, 4);
        List<LargeSignPainter.Text> texts = new ArrayList<>();
        texts.add(new LargeSignPainter.Text("north",
                SignContent.DIR_CN[dirIdx] + " " + SignContent.DIR_EN[dirIdx], null));

        final List<LargeSignPainter.Text> finalTexts = applyCustomText(be, texts);
        String key = "big|EMPTY" + SignContent.BUILD_VER + "|" + theme + "|" + facing
                + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode()
                + "|f" + be.getFontFamily();
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> bp.paint(bigBase, finalTexts));
    }

    /** 把「中文|English」拆成 {中文, 英文}；没有竖线就返回 {原文, fallbackEn} */
    private static String[] splitPipe(String raw, String fallbackEn) {
        if (raw == null) return new String[]{"", fallbackEn};
        int bar = raw.indexOf('|');
        if (bar < 0) return new String[]{raw.trim(), fallbackEn};
        return new String[]{raw.substring(0, bar).trim(), raw.substring(bar + 1).trim()};
    }

    private static boolean hasChinese(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) >= 0x4E00 && s.charAt(i) <= 0x9FFF) return true;
        }
        return false;
    }

    /**
      * 小牌的显示规则：不写「辅道 / 辅路」这种附属道路后缀，英文对应去掉 Aux. / Auxiliary。
      * 大牌不套这条规则（大牌版面本来就区分主路和辅路）。
     */
    /** 小牌/路名牌共用的规则：一律不写「辅道 / 辅路」 */
    public static String stripAux(String s) {
        if (s == null) return "";
        return s.replace("辅道", "").replace("辅路", "").trim();
    }

    public static String stripAuxEn(String s) {
        if (s == null) return "";
        String out = s.replaceAll("(?i)\\s*\\bAuxiliary\\b\\.?", " ")
                .replaceAll("(?i)\\s*\\bAux\\b\\.?", " ")
                .replaceAll("\\s{2,}", " ")
                .trim();
        return out.isEmpty() ? s : out;
    }

    /** 把「中文|English」拆成 {中文, 英文}；没有竖线就只换中文，英文沿用 fallback */
    private static String[] splitCnEn(String raw, String fallbackCn, String fallbackEn) {
        if (raw == null || raw.isEmpty()) return new String[]{fallbackCn, fallbackEn};
        int bar = raw.indexOf('|');
        if (bar < 0) return new String[]{raw.trim(), fallbackEn};
        return new String[]{raw.substring(0, bar).trim(), raw.substring(bar + 1).trim()};
    }

    /** 手动编辑的文字覆盖自动内容（按槽位对齐；自动那边没有的槽位补在后面） */
    private static List<LargeSignPainter.Text> applyCustomText(
            SignBlockEntity be, List<LargeSignPainter.Text> in) {
        if (!be.isManualEdit()) return in;
        var ct = be.getCustomText();
        if (ct.isEmpty()) return in;

        List<LargeSignPainter.Text> out = new ArrayList<>(in.size());
        java.util.Set<String> used = new java.util.HashSet<>();
        for (LargeSignPainter.Text t : in) {
            used.add(t.slot);
            String over = ct.get(t.slot);
            String overEn = ct.get(t.slot + "_en");    // 兼容旧数据
            if ((over == null || over.isEmpty()) && (overEn == null || overEn.isEmpty())) {
                out.add(t);
                continue;
            }
            // 输入框不限制语言：整串原样当中文行；
            // 想单独指定英文行就写成「中文|English」（竖线分隔，两个都能随便写）。
            String raw = (over == null || over.isEmpty()) ? t.cn : over;
            boolean hasBar = raw != null && raw.indexOf('|') >= 0;
            // 只有「双行槽位」（cnPt > 0：top_name / left_name / right_name）才有英文行的字号。
            // 单行槽位（cross 菱形 / bottom 白条 / *_dist，cnPt == 0、只有 sizePt）一旦被塞上
            // 非 null 的 en，LargeSignPainter.paint() 就会走 drawBlock()，而 drawBlock 用的是
            // cnPt(=0) 号字 —— JDK17 实测 deriveFont(0f) 不报错，但 getGlyphOutline 返回
            // 0×0 空轮廓，牌面上就是「这一块什么都不显示」（用户报的菱形/白条消失）。
            // 所以这里按槽位自身的属性决定要不要 en，而不是「有没有中文」。
            LargeSignPainter.Slot slot = LargeSignPainter.SLOTS.get(t.slot);
            boolean twoLine = slot != null && slot.cnPt > 0;
            String en = twoLine ? t.en : null;
            if (twoLine && !hasBar && hasChinese(raw)) {
                // 没写竖线但输入了中文：英文行按新中文重新转写
                en = com.hzy.lupai.data.SignContent.en(raw);
                // 只有「没写竖线」时旧的 xxx_en 才允许兜底
                if (overEn != null && !overEn.isEmpty()) en = overEn;
            }
            String[] se = splitPipe(raw, en);
            out.add(new LargeSignPainter.Text(t.slot, se[0], en == null ? null : se[1]));
        }
        for (java.util.Map.Entry<String, String> e : ct.entrySet()) {
            if (used.contains(e.getKey()) || e.getValue() == null || e.getValue().isEmpty()) continue;
            // name 类槽位的排版字号在 cnPt 上（sizePt 是 0），必须给它一个非 null 的 en
            // 才会走 drawBlock；否则会掉进 paint() 的单行分支、用 0 号字画成空白。
            String key = e.getKey();
            String val = e.getValue();
            boolean nameSlot = key.endsWith("_name");
            // 这里也要拆竖线：自动没数据的槽位（left_name / right_name）正是走这条分支的
            String[] se = splitPipe(val, nameSlot ? com.hzy.lupai.data.SignContent.en(val) : null);
            out.add(new LargeSignPainter.Text(key, se[0], nameSlot ? se[1] : null));
        }
        return out;
    }

    /**
      * 自定义图片牌面：优先按文件名找（跨服一致），找不到再按序号，最后退回第一张。
      * 画布尺寸跟大牌底图一致，缩放居中、留白填牌面蓝。
     */
    public static BufferedImage posterTexture(SignBlockEntity be) {
        return posterTexture(be, 0);
    }

    /**
      * 海报牌贴图。
      * @param side 0=左侧牌面（posterName），1=右侧镜像牌面（posterName2）
      * <p>
      * 右侧没选图（posterName2 为空）时返回 null，调用方会回退成左图 ——
      * 这样只选了左图的牌两面显示同一张，而不是右边空着/蓝底。
     */
    /** 把任意比例图片按 cover 方式裁切铺满 cw×ch 画布 */
    private static BufferedImage scaleCanvas(BufferedImage src, int cw, int ch) {
        BufferedImage out = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        double s = Math.max((double) cw / src.getWidth(), (double) ch / src.getHeight());
        int dw = (int) Math.round(src.getWidth() * s), dh = (int) Math.round(src.getHeight() * s);
        g.drawImage(src, (cw - dw) / 2, (ch - dh) / 2, dw, dh, null);
        g.dispose();
        return out;
    }

    public static BufferedImage posterTexture(SignBlockEntity be, int side) {
        ensureAssets();
        // 牌面高度像素不变，宽度按该侧的比例算（6:4=1.5 用原来的 2268，5:4/4:3 按 ch 推）
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;
        int ratioCode = be.getPosterRatio(side);
        int cw = ratioCode == 0 ? ((bigBase != null) ? bigBase.getWidth() : 2268)
                : Math.max(1, (int) Math.round(ch * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioCode)));

        String name = side == 1 ? be.getPosterName2() : be.getPosterName();
        int idx = side == 1 ? be.getPosterIndex2() : be.getPosterIndex();
        if (side == 1 && name.isEmpty() && idx < 0) return null;
        if (name != null && (name.startsWith("http://") || name.startsWith("https://"))) {
            BufferedImage remote = com.hzy.lupai.client.PosterRemote.get(name);
            if (remote == null) return null;
            return scaleCanvas(remote, cw, ch);
        }

        // 不要回落到 at(0)：那会让「没选过图」的牌也显示库里第一张 ——
        // 表现出来就是「每放一块新海报牌都是之前的图片」。
        // 只有明确指定了名字或序号才取图，否则走占位牌面。
        PosterLibrary.Entry e = PosterLibrary.byName(name);
        // 序号只在「没有文件名」的旧存档里兜底：posterIndex 是服务端按它自己图库算的序号，
        // 其他玩家的本地图库文件不一定一样多/次序不同，byName 找不到时回落 at(idx)
        // 会显示成完全不同的一张错图（看起来像同步了，其实张冠李戴）。
        if (e == null && name.isEmpty() && idx >= 0) e = PosterLibrary.at(idx);
        if (e == null && name != null && !name.isEmpty()) {
            try {
                java.nio.file.Path pf = PosterLibrary.dir().resolve(name);
                if (java.nio.file.Files.isRegularFile(pf)) {
                    BufferedImage raw = javax.imageio.ImageIO.read(pf.toFile());
                    if (raw != null) return scaleCanvas(raw, cw, ch);
                }
            } catch (Throwable ignored) { }
        }
        if (e == null) {
            // 跨玩家同步缺口：BE 已经把文件名同步过来了，但本地还没有这个文件
            // （别人刚上传的图、或自己还没拉过）→ 主动向服务端 Request，否则会一直停在占位。
            if (!name.isEmpty()) {
                com.hzy.lupai.net.PosterNet.ClientSync.requestMissing(name);
            }
            // 图片库是空的 / 图还没到：给一张占位牌面，别让整块牌子（连铁架）都不渲染
            String emptyKey = "poster|empty|" + cw + "x" + ch;
            final int fw = cw, fh = ch;
            return SignCache.getOrCreate(be.getBlockPos(), emptyKey, () -> emptyPoster(fw, fh));
        }

        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> PosterLibrary.fitToCanvas(entry.index, cw, ch));
    }

    /**
      * 龙门架海报牌用：按「发布文件名 + 目标宽高比」直接生成牌面贴图（不依赖 SignBlockEntity）。
      * 画布高度沿用大牌底图高度（保证清晰度一致），宽度按比例推；找不到图时给占位牌面。
     */
    public static BufferedImage posterTextureFor(String name, float aspect) {
        ensureAssets();
        if (name != null && (name.startsWith("http://") || name.startsWith("https://"))) {
            // 直链图片：直接在线取（异步缓存），加载中返回 null（先不画牌面）
            return com.hzy.lupai.client.PosterRemote.get(name);
        }
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;
        int cw = Math.max(1, (int) Math.round(ch * aspect));
        PosterLibrary.Entry e = PosterLibrary.byName(name == null ? "" : name);
        if (e == null) {
            if (name != null && !name.isEmpty()) {
                com.hzy.lupai.net.PosterNet.ClientSync.requestMissing(name);
            }
            return emptyPoster(cw, ch);
        }
        return PosterLibrary.fitToCanvas(e.index, cw, ch);
    }

    /** 安全区（相对小牌底图整幅，来自用户给的安全区示意图红框） */
    private static final float EXIT_SAFE_X0 = 0.464f;
    private static final float EXIT_SAFE_X1 = 0.870f;
    private static final float EXIT_SAFE_Y0 = 0.229f;
    private static final float EXIT_SAFE_Y1 = 0.774f;

    /**
      * 出口编号小牌的贴图（1024x512）：预制底图 + 编号数字（按安全区规则：字高顶满、超宽只压宽）。
      * 编号为空 → 返回 null（该侧不显示小牌）。
     */
    public static BufferedImage exitBadgeTexture(SignBlockEntity be, int side) {
        return exitBadgeTextureFor(be.getExitCode(side));
    }

    /**
      * 龙门架出口编号小牌用：按编号直接生成（与路牌海报牌同一套底图 + B 型交通字体 + 安全区规则）。
      * 编号为空 → 返回 null（不显示小牌）。
     */
    public static BufferedImage exitBadgeTextureFor(String code) {
        ensureAssets();
        if (code == null) return null;
        code = code.trim();
        if (code.isEmpty()) return null;
        BufferedImage base = exitBadge;
        if (base == null) return null;
        BufferedImage img = new BufferedImage(base.getWidth(), base.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(base, 0, 0, null);
        int sx = Math.round(base.getWidth() * EXIT_SAFE_X0);
        int sy = Math.round(base.getHeight() * EXIT_SAFE_Y0);
        int sw = Math.max(1, Math.round(base.getWidth() * (EXIT_SAFE_X1 - EXIT_SAFE_X0)));
        int sh = Math.max(1, Math.round(base.getHeight() * (EXIT_SAFE_Y1 - EXIT_SAFE_Y0)));
        drawExitNumber(g, code, sx, sy, sw, sh);
        g.dispose();
        return img;
    }

    /**
      * 把出口编号画进安全区（sx,sy,sw,sh）：
      * - 字高顶满安全区高度（sh）
      * - 宽度超过安全区 → 只压缩字宽（横向 scale），高度不变
      * - 字体用模组默认的 sign.ttf（fontFor("")）
     */
    private static void drawExitNumber(java.awt.Graphics2D g, String code,
                                       int sx, int sy, int sw, int sh) {
        // 数字字体：交通 B 型（jtbz.ttf）；没有就回退默认字体
        java.awt.Font f = bTypeFont != null ? bTypeFont : fontFor("");
        if (f == null) return;
        java.awt.font.FontRenderContext frc =
                new java.awt.font.FontRenderContext(null, true, true);
        java.awt.font.GlyphVector gv = f.deriveFont(200f).createGlyphVector(frc, code);
        java.awt.Shape outline = gv.getOutline();
        java.awt.geom.Rectangle2D b = outline.getBounds2D();
        if (b.getWidth() <= 0 || b.getHeight() <= 0) return;
        // B 型字体偏细 → 填 + 描边加粗。
        // 先按「字高 - 描边宽」缩放：填完再描一圈，总高正好 = 安全区高（顶满）。
        float strokeW = Math.max(1f, sh * 0.028f);   // 用户嫌太粗，0.055 → 0.028
        double sY = (sh - strokeW) / b.getHeight();
        double sX = sY;
        double maxW = Math.max(1.0, sw - strokeW);
        if (b.getWidth() * sX > maxW) sX = maxW / b.getWidth();   // 超宽只压字宽
        double drawW = b.getWidth() * sX;
        double drawH = b.getHeight() * sY;
        double dx = sx + (sw - drawW) / 2.0 - b.getX() * sX;
        double dy = sy + (sh - (drawH + strokeW)) / 2.0 - b.getY() * sY;
        java.awt.Shape scaled = java.awt.geom.AffineTransform
                .getTranslateInstance(dx, dy)
                .createTransformedShape(
                        java.awt.geom.AffineTransform.getScaleInstance(sX, sY)
                                .createTransformedShape(outline));
        g.setColor(new java.awt.Color(0x007936));
        g.fill(scaled);
        g.setStroke(new java.awt.BasicStroke(strokeW, java.awt.BasicStroke.CAP_ROUND,
                java.awt.BasicStroke.JOIN_ROUND));
        g.draw(scaled);
    }

    /** 空图库占位牌面：牌面蓝底 + 一行提示 */
    private static BufferedImage emptyPoster(int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new java.awt.Color(27, 78, 169));
        g.fillRect(0, 0, w, h);
        g.setColor(java.awt.Color.WHITE);
        g.setFont(new Font("SansSerif", Font.BOLD, Math.max(28, h / 14)));
        String line = "把 png/jpg 放进 config/lupai/posters/";
        int tw = g.getFontMetrics().stringWidth(line);
        g.drawString(line, (w - tw) / 2, h / 2);
        g.dispose();
        return out;
    }

    /** 距离只精确到十位：143 → 140，165 → 170（路牌本来就不该报个位数） */
    public static int roundDist(int m) {
        int v = Math.round(m / 10.0f) * 10;
        return Math.max(10, v);
    }

    /**
      * 距离文本，自带单位：1000 以内给「350m」，1000 以上给「2.0km」/「12km」。
      * <p>
      * 以前这里只返回数字、由调用方再拼 "m"，所以 2000m 永远显示成 2000m，
      * 再远也不会变成 km。
     */
    private static String fmtDist(int m) {
        int v = roundDist(m);
        if (v < 1000) return v + "m";
        float km = v / 1000.0f;
        if (Math.abs(km - Math.round(km)) < 0.05f) return Math.round(km) + "km";
        return String.format("%.1fkm", km);
    }

    private static String describe(List<JunctionFinder.Hit> hits) {
        StringBuilder sb = new StringBuilder();
        for (JunctionFinder.Hit h : hits) {
            sb.append(h.name).append(':').append(h.dist).append(';');
        }
        return sb.toString();
    }
}
