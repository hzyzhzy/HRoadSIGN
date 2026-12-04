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
 *   <li><b>BlockEntity 里服务端算好的内容</b> —— 多人游戏的正路，全服一致；</li>
 *   <li>BE 为空（旧存档 / 服务端没数据）时，回退到客户端本地按坐标推算。</li>
 * </ol>
 * 绘制结果走 {@link SignCache}：首次生成后写盘，之后直接读缓存。
 */
public final class SignDataProvider {

    private static SmallSignPainter smallPainter;
    private static LargeSignPainter bigPainter;

    /** 内置 sign.ttf 的 base font —— 默认就用它，用户没选字体或选了本机没有的字体都回退到这里 */
    private static Font builtinFont;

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

    private SignDataProvider() {
    }

    // ---------------------------------------------------------------- 资源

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

    private static void ensureAssets() {
        if (smallPainter != null) return;
        Font font;
        try (InputStream fin = SignDataProvider.class.getResourceAsStream("/assets/lupai/font/sign.ttf")) {
            if (fin != null) {
                font = Font.createFont(Font.TRUETYPE_FONT, fin);
            } else {
                Lupai.LOG.error("字体缺失，回退系统字体");
                font = new Font("SansSerif", Font.PLAIN, 64);
            }
        } catch (Exception e) {
            Lupai.LOG.error("加载字体失败，回退系统字体", e);
            font = new Font("SansSerif", Font.PLAIN, 64);
        }
        builtinFont = font;
        smallPainter = new SmallSignPainter(font, font);
        bigPainter = new LargeSignPainter(font);
        smallTplEw = readRes("/assets/lupai/textures/sign/small_ew.png");
        smallTplNs = readRes("/assets/lupai/textures/sign/small_ns.png");
        bigBase = readRes("/assets/lupai/textures/sign/big_base.png");
    }

    // ---------------------------------------------------------------- 数据

    /** 客户端侧的数据目录候选（单人存档 + 全局） */
    public static boolean ensureLoaded() {
        List<Path> roots = new ArrayList<>();
        try {
            var sp = net.minecraft.client.Minecraft.getInstance().getSingleplayerServer();
            if (sp != null) {
                roots.add(sp.getWorldPath(LevelResource.ROOT).resolve("config").resolve("howtogo"));
            }
        } catch (Throwable ignored) {
        }
        roots.add(FMLPaths.GAMEDIR.get().resolve("config").resolve("howtogo"));
        return SignContent.ensureLoaded(roots);
    }

    // ------------------------------------------------------------ 贴图生成

    /** 小牌贴图：内容优先取 BE（服务端算的），为空再本地算 */
    public static BufferedImage smallTexture(SignBlockEntity be, String theme) {
        ensureAssets();
        if (smallPainter == null) return null;

        int facing = be.getFacing();
        String cn = be.getRoadName();
        String en = be.getRoadEn();
        // 东西向（0/2）用 ew 模板，南北向用 ns 模板
        boolean eastWest = (facing == 0 || facing == 2);

        if (cn == null || cn.isEmpty()) {
            if (!ensureLoaded()) return null;
            double x = be.getBlockPos().getX() + 0.5;
            double z = be.getBlockPos().getZ() + 0.5;
            SignContent.Small s = SignContent.smallAt(x, z, facing);
            cn = s.cn;
            en = s.en;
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
        String key = "small|L7|" + theme + "\u0001" + fCn + "\u0001" + fEn + "\u0001" + bCn
                + "\u0001" + bEn + "\u0001" + eastWest + "\u0001f" + be.getFontFamily();
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> sp.generate(tpl, fCn, fEn, bCn, bEn));
    }

    /** 大牌贴图：内容优先取 BE（服务端 encode 的字符串），为空再本地算 */
    public static BufferedImage bigTexture(SignBlockEntity be, String theme) {
        ensureAssets();
        if (bigPainter == null || bigBase == null) return null;

        // 海报牌：牌面就是自定义图片，不走路网逻辑
        boolean isPoster = be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && sb.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER;
        if (isPoster || be.getPosterIndex() >= 0 || !be.getPosterName().isEmpty()) {
            Lupai.LOG.info("POSTER 诊断: isPoster={} block={} kind={} idx={} name='{}' lib={}",
                    isPoster, be.getBlockState().getBlock(),
                    (be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock s2
                            ? s2.kind() : "N/A"),
                    be.getPosterIndex(), be.getPosterName(), PosterLibrary.size());
            return posterTexture(be);
        }

        // 版本低于当前逻辑（旧存档/旧 jar 放的牌）→ 忽略 BE 里的旧内容，按新逻辑本地重算
        JunctionFinder.Panel p = be.getBuildVer() >= SignContent.BUILD_VER
                ? SignContent.decode(be.getLayoutJson()) : null;
        if (p == null) {
            // 没有路网数据 / 这块牌的位置不在任何路口 —— 用空模板（底图 + 方向字）画，
            // 不能用占位图，也不能返回 null：牌得是「能进去写字的那张底牌」。
            if (!ensureLoaded()) return emptyBigTexture(be, theme);
            double x = be.getBlockPos().getX() + 0.5;
            double z = be.getBlockPos().getZ() + 0.5;
            // 牌面朝哪个方向 = 来车在往反方向行驶，所以取「来车行驶方向」那一面
            p = SignContent.bigAt(x, z, Math.floorMod(be.getFacing() + 2, 4));
            if (p == null) return emptyBigTexture(be, theme);
        }

        final JunctionFinder.Panel panel = p;
        final int facing = be.getFacing();

        List<LargeSignPainter.Text> texts = new ArrayList<>();
        // 方向取的是「看这块牌的人在往哪走」：牌面朝北 → 来车向南 → 标「南」
        int dirIdx = Math.floorMod(facing + 2, 4);
        texts.add(new LargeSignPainter.Text("north",
                SignContent.DIR_CN[dirIdx] + " " + SignContent.DIR_EN[dirIdx], null));

        // 顶部主路名：**下一个路口**相交的路名（ahead[0]）
        if (!panel.ahead.isEmpty()) {
            JunctionFinder.Hit h0 = panel.ahead.get(0);
            texts.add(new LargeSignPainter.Text("top_name", h0.name, SignContent.en(h0.name)));
            texts.add(new LargeSignPainter.Text("top_dist",
                    "(" + fmtDist(h0.dist) + "m)", null));
        } else {
            texts.add(new LargeSignPainter.Text("top_name", panel.cross, SignContent.en(panel.cross)));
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
                    "(" + fmtDist(l0.dist) + "m)", null));
        }

        // 右侧：右转之后第一个交叉的路名
        if (!panel.right.isEmpty()) {
            JunctionFinder.Hit r0 = panel.right.get(0);
            texts.add(new LargeSignPainter.Text("right_name", r0.name, SignContent.en(r0.name)));
            texts.add(new LargeSignPainter.Text("right_dist",
                    "(" + fmtDist(r0.dist) + "m)", null));
        }

        // 底部白条：下下一个 + 下下下一个路口（ahead[1]、ahead[2]）
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 2 && i < panel.ahead.size(); i++) {
            JunctionFinder.Hit h = panel.ahead.get(i);
            if (sb.length() > 0) sb.append(' ');
            sb.append(h.name).append(' ').append(fmtDist(h.dist)).append('m');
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
        String key = "big|L24|" + theme + "|" + panel.current + "|" + panel.cross
                + "|" + panel.heading + "|" + fmtDist(panel.junctionDist)
                + "|" + describe(panel.ahead)
                + "|" + describe(panel.left) + "|" + describe(panel.right)
                + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode()
                + "|f" + be.getFontFamily();
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> bp.paint(bigBase, finalTexts));
    }

    /**
     * 没有路网数据时的<b>空模板</b>：用同一张 {@code bigBase} 底图，只写方向字，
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
        String key = "big|EMPTY2|" + theme + "|" + facing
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
            String en = t.en;
            if (!hasBar && hasChinese(raw)) {
                // 没写竖线但输入了中文：英文行按新中文重新转写
                en = com.hzy.lupai.data.SignContent.en(raw);
                // 只有「没写竖线」时旧的 xxx_en 才允许兜底
                if (overEn != null && !overEn.isEmpty()) en = overEn;
            }
            String[] se = splitPipe(raw, en);
            out.add(new LargeSignPainter.Text(t.slot, se[0], se[1]));
        }
        for (java.util.Map.Entry<String, String> e : ct.entrySet()) {
            if (used.contains(e.getKey()) || e.getValue() == null || e.getValue().isEmpty()) continue;
            // ⚠ name 类槽位的排版字号在 cnPt 上（sizePt 是 0），必须给它一个非 null 的 en
            //    才会走 drawBlock；否则会掉进 paint() 的单行分支、用 0 号字画成空白。
            String key = e.getKey();
            String val = e.getValue();
            boolean nameSlot = key.endsWith("_name");
            // ⚠ 这里也要拆竖线：自动没数据的槽位（left_name / right_name）正是走这条分支的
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
        ensureAssets();
        int cw = (bigBase != null) ? bigBase.getWidth() : 2268;
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;

        // ⚠ 不要回落到 at(0)：那会让「没选过图」的牌也显示库里第一张 ——
        //   表现出来就是「每放一块新海报牌都是之前的图片」。
        //   只有明确指定了名字或序号才取图，否则走占位牌面。
        PosterLibrary.Entry e = PosterLibrary.byName(be.getPosterName());
        if (e == null && be.getPosterIndex() >= 0) e = PosterLibrary.at(be.getPosterIndex());
        if (e == null) {
            // 图片库是空的：给一张占位牌面，别让整块牌子（连铁架）都不渲染
            String emptyKey = "poster|empty|" + cw + "x" + ch;
            final int fw = cw, fh = ch;
            return SignCache.getOrCreate(be.getBlockPos(), emptyKey, () -> emptyPoster(fw, fh));
        }

        final PosterLibrary.Entry entry = e;
        String key = "poster|L1|" + entry.fileName + "|" + cw + "x" + ch;
        return SignCache.getOrCreate(be.getBlockPos(), key, () -> PosterLibrary.fitToCanvas(entry.index, cw, ch));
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

    private static String fmtDist(int m) {
        return String.valueOf(roundDist(m));
    }

    private static String describe(List<JunctionFinder.Hit> hits) {
        StringBuilder sb = new StringBuilder();
        for (JunctionFinder.Hit h : hits) {
            sb.append(h.name).append(':').append(h.dist).append(';');
        }
        return sb.toString();
    }
}
