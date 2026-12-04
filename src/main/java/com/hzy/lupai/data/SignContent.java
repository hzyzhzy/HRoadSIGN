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

    /** 内容构建逻辑版本：改了朝向/槽位/取数规则就 +1，旧牌会自动重算 */
    public static final int BUILD_VER = 24;   // 24: 加 sameRoad 过滤（横穿/左右不再写当前道路）；旧牌子会按新逻辑重算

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
        // 1) 人工表最优先（译得最讲究），2) 内置/自定义拼音表兜底，3) 实在没有才原样返回
        String s = EN.get(cn);
        if (s == null || s.isEmpty()) s = RoadNames.lookup(cn);
        return fixAbbr(s != null ? s : cn);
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

    /** 在候选目录里找最新的 minecraft_overworld.json */
    public static Path findDataFile(List<Path> roots) {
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
        return best;
    }

    /** 确保数据已载入（数据变化会自动重载） */
    public static synchronized boolean ensureLoaded(List<Path> roots) {
        Path f = findDataFile(roots);
        if (f == null) {
            if (!"none".equals(loadedFp)) {
                loadedFp = "none";
                roadNet = null;
                junctions = null;
                loadedFile = null;
                Lupai.LOG.warn("未找到 howtogo 路网数据（候选目录 {} 个）", roots.size());
            }
            return false;
        }
        String fp = fingerprint(f);
        if (fp.equals(loadedFp) && roadNet != null) return true;
        try {
            roadNet = RoadNet.load(f);
            junctions = new JunctionFinder(roadNet).findAll();
            loadedFp = fp;
            loadedFile = f;
            Lupai.LOG.info("路网已载入：{} 节点 / {} 路段 / {} 路口  来源={}",
                    roadNet.nodes.size(), roadNet.segs.size(), junctions.size(), f);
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

    public static Small smallAt(double x, double z, int facing) {
        Small s = new Small();
        if (roadNet == null) return s;
        // 牌面朝南北（facing 0/2）→ 只取<b>南北向</b>的路名；朝东西（1/3）→ 只取东西向。
        // 不分类的话，站在丁字路口容易把横穿那条路的名字抓上来，南北/东西就混了。
        int wantAxis = (facing == 0 || facing == 2) ? 1 : 2;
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

    /** 大牌：取最近路口在该朝向的牌面 */
    public static JunctionFinder.Panel bigAt(double x, double z, int facing) {
        if (junctions == null || junctions.isEmpty()) return null;
        String want = DIR_CN[Math.floorMod(facing, 4)];
        // ① 优先取<b>100 格内</b>、并且有对应朝向牌面的最近路口 ——
        //    路口 100 格内必须有数据，这是硬要求；之前是先取全局最近的路口、
        //    再退而求其次用别的朝向，会出现「站在 A 路口却写出 B 路口的路名」。
        JunctionFinder.Junction best = null;
        JunctionFinder.Panel bestPanel = null;
        double bestD = Double.MAX_VALUE;
        for (JunctionFinder.Junction j : junctions) {
            double d = Math.hypot(j.x - x, j.z - z);
            if (d > 100 || d >= bestD) continue;
            for (JunctionFinder.Panel p : j.panels) {
                if (want.equals(p.heading)) {
                    bestD = d;
                    best = j;
                    bestPanel = p;
                    break;
                }
            }
        }
        if (bestPanel != null) return withDist(bestPanel, (int) Math.round(bestD));

        // ② 100 格内没有该朝向的牌面 → 放宽到 200 格，取最近的路口
        bestD = Double.MAX_VALUE;
        for (JunctionFinder.Junction j : junctions) {
            double d = Math.hypot(j.x - x, j.z - z);
            if (d <= 200 && d < bestD) {
                bestD = d;
                best = j;
            }
        }
        if (best == null) return null;
        for (JunctionFinder.Panel p : best.panels) {
            if (want.equals(p.heading)) return withDist(p, (int) Math.round(bestD));
        }
        return best.panels.isEmpty() ? null
                : withDist(best.panels.get(0), (int) Math.round(bestD));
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
