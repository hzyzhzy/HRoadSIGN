package com.hzy.lupai.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 从 howtogo 路网推算「每个路口、每个驶离方向该显示什么牌」。
 * 算法与 Python 版 junctions.py 一致：
 * <ul>
 *   <li>关联 2 条以上有名道路的节点视为路口节点；</li>
 *   <li>按 y 差 ≤14、xz 距离 ≤95 聚类成同一个路口；</li>
 *   <li>每个驶离方向一块牌：横跨路 = 方位最接近垂直的出口；
 *       左右 = 沿横跨路 ±90° 方向；前方 = 沿本路直行依次遇到的交叉路名。</li>
 * </ul>
 */
public final class JunctionFinder {

    /** 噪声路名（服务区、匝道之类），不参与牌面 */
    /**
     * 沿无名连接段穿透收集路名时，允许走的最大总长（格）。
     * <p>
     * 无名连接段是路口内部的短连接（实测多在 5~40 格），连穿 4 跳也不该走到几百米外。
     * 不封顶就会顺着一条长无名段跑到远处另一个路口，把那里的路名当成「本路口前方」，
     * 而且距离还会被算得很近。
     */
    private static final double PROBE_MAX_PATH = 80;

    /**
     * 两个节点相距多少格以内算「同一个路口」，触点被并查集合并。
     * <p>
     * ⚠ 曾经是 95 格，把 (-516,62)（解放西路 × 机场大道）和 (-516,134)（沿江南路 × 机场大道）
     * 这两个相距 72 格的<b>不同路口</b>并成了一个，于是牌面里混进 220 格外的沿江南路。
     * 45 格足够合并真正的多节点路口（实测节点间距 10~30 格）。
     */
        /** 短于这个长度的「路名变化」当作标注错误，直接跨过去（不记改名） */
    private static final double SHORT_SEG_IGNORE = 60.0;

private static final double JUNCTION_MERGE_DIST = 45.0;

    
    /**
     * 匿名连接段的长度上限（格），超出的不当作路口内部连接
     * <p>
     * 无名连接段是路口内部把两条路接起来的小段，实测多在 5~40 格。
     * 一条 900 多格的无名段显然是「还没命名的一条真实道路」，不是路口内部连接 ——
     * 拿它去穿透，会把几百米外的另一条路当成本路口的一条腿。
     * 实测：(-516,660) 处一条 920 格的无名段（雨花大道的地面层）穿透到西端后，
     * 把 920 格外的「政修路」算成了这个地面丁字口的出口（off=920）。
     */
    private static final double MAX_NONAME_HOP_LEN = 60;

    private static final String[] NOISE = {
            "服务区", "收费站", "互通", "辅路", "立交桥", "停车场", "高架"
    };
    private static final String[] DIRS = {"北", "东", "南", "西"};

    public static final class Hit {
        public final String name;
        public final int dist;      // 累计米数

        public Hit(String name, int dist) {
            this.name = name;
            this.dist = dist;
        }
    }

    public static final class Panel {
        public String heading;      // 北/东/南/西
        public int deg;
        public String current;      // 本路
        public String cross;        // 横跨路（顶部主路名）
        /** 牌子到该路口的直线距离（米），用于显示「解放西路 (229m)」这种 */
        public int junctionDist;
        public List<Hit> ahead = new ArrayList<>();
        public List<Hit> left = new ArrayList<>();
        public List<Hit> right = new ArrayList<>();
    }

    /**
     * 路面高度探针：给一个平面坐标，返回「那里实际的路面在哪一层」。
     * <p>
     * 路网里的 {@code node.y} <b>不是世界高度</b>（howtogo 那套是 MTR 的路径层，和地形无关），
     * 所以路口自己的高度也必须到世界里探。
     * <p>
     * 由 {@code com.hzy.lupai.data.AsphaltProbe} 提供实现；离线工具（JunctionDump）
     * 不设探针，此时一切保持原样（用路网 y），方便纯数据回归。
     */
    public interface SurfaceProbe {
        /**
         * @param radius 中心点没沥青时，最多往外找几圈（路口腿中点在路面上，3 圈足够；
         *               路牌挂在路边，需要 10 圈）
         * @return 该坐标附近路面所在 y；探不到返回 {@link Double#NaN}
         */
        double roadY(int x, int z, double refY, int radius);

        /**
         * 该位置<b>最低</b>的那层路面（地面层）。路口高度重算用它 ——
         * 语义是「上层的高架不在路口，路名牌认最下层」。
         */
        double groundY(int x, int z, double refY, int radius);

        /**
         * 这个探针现在能不能用（比如还没拿到 Level 就不能）。
         * <p>
         * {@code SignContent.setSurfaceProbe} 用它决定「要不要让新探针顶掉旧的」：
         * 只认第一次会导致「先装上一个拿不到 Level 的空探针，之后永远装配不上」。
         */
        default boolean usable() {
            return true;
        }
    }

    private SurfaceProbe surfaceProbe;

    /** 装上路面探针：之后 {@link #findAll()} 会用真实沥青层重算每个路口的高度 */
    public void setSurfaceProbe(SurfaceProbe probe) {
        this.surfaceProbe = probe;
    }

    public static final class Junction {
        public final List<String> names = new ArrayList<>();
        public int x, z;
        /** 路口所在高度（多节点平均）。牌面按「同层」挑路口用，见 SignContent.bigAt */
        public double y;
        /** 路网原始高度（重算之前的 y），诊断用：对比它和 {@link #y} 就知道沥青重算生效没有 */
        public double rawY;
        public final List<Integer> nodes = new ArrayList<>();
        public final List<Panel> panels = new ArrayList<>();
    }

    private final RoadNet net;
    private final Map<Integer, List<RoadNet.Seg>> nodeSegs = new HashMap<>();

    /**
     * 诊断：候选路口组生成不出牌面的（x, z, 节点数, 有名路数）。
     * 用 {@code /lupai junction} 才能看到 —— 正式结果里这些组不会出现在 junctions 里。
     */
    public static final java.util.List<int[]> EMPTY_GROUPS = new java.util.ArrayList<>();

    public JunctionFinder(RoadNet net) {
        this.net = net;
        for (RoadNet.Seg s : net.segs) {
            nodeSegs.computeIfAbsent(s.from, k -> new ArrayList<>()).add(s);
            nodeSegs.computeIfAbsent(s.to, k -> new ArrayList<>()).add(s);
        }
    }

    private static boolean isNoise(String n) {
        if (n == null || n.isEmpty()) return true;
        for (String k : NOISE) {
            if (n.contains(k)) return true;
        }
        return false;
    }

    /**
     * 是不是同一条物理路的不同段。
     * <p>
     * 路网里一条路常被拆成「人民东路」「人民西路」若干段，名字不同但其实是同一条路。
     * 判断「左侧第一个路口」时如果只按字面去重，就会把本路的下一段当成交叉路 ——
     * 牌面上就出现了「左边第一个路口 = 当前道路名」这种明显错误。
     */
    public static boolean sameRoad(String a, String b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        // ⚠ 主路与它的辅路/辅道是<b>两条不同的路</b>，绝不能互相认成同一条。
        //   因为 {@link #roadBase} 会把「辅路」当后缀删掉，
        //   「高穗大道辅路」和「高穗大道」的主体名都是「高穗」，于是被判成同一条。
        //   后果实测：drive 从主路可以无条件转进辅路，再沿辅路一路反向开几百米
        //   （trace：高穗大道辅路 从东头走到 x=1），最终在西侧撞上中央北路 ——
        //   牌面上就是「往东走的前方 / 南向牌面的左栏 = 中央北路」这种明显反方向的结果。
        //   辅路是贴主路平行的另一条路（常常还是反向的），不是主路的延续。
        if (isAux(a) != isAux(b)) return false;
        String ba = roadBase(a), bb = roadBase(b);
        return !ba.isEmpty() && ba.equals(bb);
    }

    /** 是不是主路的辅路 / 辅道 / 匝道 —— 这类名字里带着主路名，但它是独立的一条路 */
    private static boolean isAux(String n) {
        return n.contains("辅路") || n.contains("辅道") || n.contains("匝道");
    }

    /** 环岛不是「一条路的名字」，它是路口的圆形车道 —— 牌面上不该出现「××环岛」 */
    private static boolean isRingName(String n) {
        return n != null && n.contains("环岛");
    }

    /** 去掉方位词与道路后缀，得到「主体名」用于判断同一条路 */
    private static String roadBase(String n) {
        String s = n.replace("东", "").replace("西", "").replace("南", "").replace("北", "")
                .replace("中", "").replace("辅路", "").replace("辅道", "");
        // ⚠ 「××环岛」不是另一条路，它就是那条路在路口处绕的一圈。
        //   不把「环岛」当后缀删掉，「西二环环岛」和「西二环」就成了两条不同的路：
        //   牌面上「前方」会写成「西二环 108m」—— 而本路本来就是西二环，
        //   等于告诉司机「前面 108 米到你自己这条路」。实测 (-1640,319) 四个环岛面板全中。
        for (String suf : new String[]{"环岛", "大道", "大街", "公路", "道路", "路", "街", "道", "桥", "巷", "胡同"}) {
            if (s.endsWith(suf)) {
                s = s.substring(0, s.length() - suf.length());
                break;
            }
        }
        return s.trim();
    }

    /** 从命中列表里去掉与当前道路同名/同主体的条目 */
    /**
     * 左 / 右那两栏要显示什么。
     * <p>
     * 优先用「拐过去之后沿线的第一个交叉口」（exit.hits）；
     * 如果那条路沿线没有交叉口（很常见：一条支路直通到底），
     * 就退回<b>这条路自己的名字</b> —— 现实里的指路牌也是这么写的，
     * 写「左转 学院街」而不是留空。
     * <p>
     * 两种情况下都不用本路名（同一条路被拆成多段时，绕回来会变成「左转 人民西路」）。
     */
    private static List<Hit> exitList(Exit e, String road, int off) {
        List<Hit> h = removeRoad(e.hits, road);
        // ⚠ 和「前方」用同一套阈值：距离 < MIN_AHEAD_DIST 的是本路口的内部短段/本路分段，
        //   不能算成「左转/右转后的第一个路口」。之前只过滤了前方，左右两栏会把
        //   10 米外那条同名短段印上去。
        // ⚠ 判断用的是「从<b>路口中心</b>起算」的距离（dist + off），不是从出口节点起算的。
        List<Hit> near = new ArrayList<>(h.size());
        for (Hit hit : h) {
            int d = hit.dist + off;
            if (d < MIN_AHEAD_DIST) continue;
            near.add(new Hit(hit.name, d));
        }
        if (!near.isEmpty()) {
            // ⚠ 必须按距离升序：drive() 是按节点收集的，顺序不保证由近到远。
            //   不排序时左右栏会取到 400m 外的路，而 185m 那条被排在后面 ——
            //   表现就是「左转明明先到中心街，牌上却写中央北路 400m」。
            near.sort(java.util.Comparator.comparingInt(hh -> hh.dist));
            return near;
        }
        // ⚠ 不要在这里伪造一条「本路名 + 距离 0」的条目：
        //   加上「从路口中心起算」的偏移之后，那个 0 会变成十几米，
        //   牌面上就出现了「左转 XX路 10m」这种假数据 —— 50m 以内根本不是下一个路口。
        //   宁可留空，也不能印一个不存在的距离。
        return new ArrayList<>();
    }
    private static List<Hit> removeRoad(List<Hit> hits, String road) {
        if (hits == null) return new ArrayList<>();
        List<Hit> out = new ArrayList<>(hits.size());
        for (Hit h : hits) {
            if (!sameRoad(h.name, road)) out.add(h);
        }
        return out;
    }
    private static String dirName(double deg) {
        return DIRS[(int) (((deg + 45) % 360) / 90)];
    }

    private static double degBetween(double ax, double az, double bx, double bz) {
        double dx = bx - ax, dz = bz - az;
        return (Math.toDegrees(Math.atan2(dx, -dz)) + 360) % 360;
    }

    /** 沿 seg 从 startNode 一直往前开，收集遇到的交叉路名（最多 4 个，去重） */
    private List<Hit> drive(int startNode, RoadNet.Seg seg, int limit, String exclude) {
        String cur = seg.name;
        // ⚠ 当前正在走的这条段的 y —— 判断「同层」只能拿它跟别的<b>段</b>比，
        //   绝不能拿节点 y：节点 236 报 137，而它挂的地面连接段只有 82（见 LEVEL_FILTER_ENABLED）。
        double curSegY = seg.y;
        List<Hit> hits = new ArrayList<>();
        Set<Integer> visited = new HashSet<>();
        visited.add(seg.id);

        RoadNet.Node prev = net.node(startNode);
        int node = seg.other(startNode);
        RoadNet.Node nd = net.node(node);
        if (prev == null || nd == null) return hits;
        double vx = nd.x - prev.x, vz = nd.z - prev.z;
        double cum = Math.hypot(vx, vz);
        // 当前段的起点节点与「该起点处的累计距离」，供扫描段中间交叉用
        RoadNet.Node segFrom = prev;
        double segStartCum = 0;
        int ringRun = 0;      // 连续走了几段「环岛」，用于限制不要绕圈
        /** 累计转过多少度：超过 180° 说明已经在走反方向（绕环线/绕圈），必须停 */
        double totalTurn = 0;
        /**
         * 途中改过几次路名。
         * <p>
         * ⚠ 这是「北二环与 G1 首都高速根本没交叉，牌面却写出 1.5 公里外的 G1」的根治。
         *   {@code roadBase} 会把方位词删掉，「北二环 / 南二环 / 东二环 / 西二环」于是
         *   全被认成同一条路（base 都是「二环」），drive 沿整条环线绕圈，
         *   绕到东二环那头才撞上 G1 —— 而北二环跟它压根不相交。
         * <p>
         *   真路改名是「××西路 → ××中路 → ××东路」这种 1~2 次；
         *   环线一圈要变 3~4 次（北→东→南→西）。超过 2 次就当作「已经不是在走同一条路」。
         */
        int nameChanges = 0;
        double ringVx = 0, ringVz = 0;   // 进入环岛时的行驶方向（用来判断「是否已绕到对侧」）
        double ringLen = 0;
        boolean prevRing = false;

        for (int step = 0; step < limit; step++) {
            // 当前节点与前进方向：下面收集岔路时要按方向过滤
            RoadNet.Node cn0 = net.node(node);
            double vn0 = Math.hypot(vx, vz);
            if (TRACE_DRIVE) {
                System.out.printf("    [drive] L=%-8s from=(%.0f,%.0f) step=%d node=%d (%d,%d) y=%.0f cum=%.0f cur=%s segY=%.0f%n",
                        exclude, prev.x, prev.z, step, node,
                        cn0 == null ? 0 : (int) cn0.x, cn0 == null ? 0 : (int) cn0.z,
                        cn0 == null ? 0 : cn0.y, cum, cur, curSegY);
            }
            // ★ 几何补漏：刚走过的那一段（segFrom → cn0）中间可能被别的路平面穿过，
            //   但<b>路网没在交点建节点</b>（实测本服「雨花大道 × 车站路」：
            //   车站路节点在 x=822，而雨花大道那段是 x=577→1000 的长直段，中间无节点）。
            //   只按节点遍历会把整条车站路漏掉，牌面上就是「左转找不到车站路」。
            if (segFrom != null) {
                scanSegmentCrossings(segFrom, cn0, cur, exclude, hits, segStartCum, curSegY);
            }
            // 本节点周边交叉路
            for (RoadNet.Seg s2 : nodeSegs.getOrDefault(node, List.of())) {
                if (visited.contains(s2.id)) continue;
                // ⚠ <b>节点级的腿不按 y 筛层</b>：这里遍历的段全部<b>挂在这个节点上</b>，
                //   共享节点就是真连通（howtogo 表达层的方式就是「有没有共享节点」——
                //   高架从地面路口上方穿过时，两边根本不共享节点，压根进不到这个循环里）。
                //   而本服的段 y 标注很不可靠：实测 G1 首都高速在市区实际只有 84，
                //   却被标成 96/137；机场大道同一条路被标成 92/130/137/148。
                //   拿这种 y 去筛层，结果是「明明连通的地面交叉被当成不同层而丢失」——
                //   实测解放西路东端接机场大道（共享节点），机场大道就是因为差 38 格
                //   被这条过滤吃掉，牌面前方永远是空的。
                //   ⚠ 几何补漏（scanSegmentCrossings）仍然按 y 筛：那里两边<b>不</b>共享节点，
                //     只有平面相交，才是真正需要区分「高架压过去」的场合。
                // ⚠ 只收「不在反方向」的路段：
                //   一个节点上挂着好几个路段，其中可能有朝我们<b>身后</b>去的那条
                //   （就是刚才走过那条路的另一端）。把它当成「前方路口」印上去，
                //   就会出现「完全在反方向的路名出现在前方」。
                if (cn0 != null && vn0 > 1e-9) {
                    RoadNet.Node fn2 = net.node(s2.other(node));
                    if (fn2 != null) {
                        double dx2 = fn2.x - cn0.x, dz2 = fn2.z - cn0.z;
                        double dn2 = Math.hypot(dx2, dz2);
                        if (dn2 > 1e-9) {
                            double dot2 = (dx2 * vx + dz2 * vz) / (dn2 * vn0);
                            if (dot2 < -0.3) continue;   // 明显朝后 → 不算前方路口
                        }
                    }
                }
                String n2 = s2.name;
                if (!n2.isEmpty() && !n2.equals(cur) && !sameRoad(n2, exclude) && !isNoise(n2) && !isRingName(n2)) {
                    boolean dup = false;
                    for (Hit h : hits) if (h.name.equals(n2)) { dup = true; break; }
                    if (!dup) hits.add(new Hit(n2, (int) Math.round(cum)));
                } else if (n2.isEmpty()) {
                    // 无名连接段：看它的对端。
                    // ⚠ 必须<b>多跳</b>穿透，不能只看一跳：本服南向那个路口再往前是<b>环岛</b>，
                    //   环岛内部一整圈全是无名段（160,-971 那一圈），只穿一跳等于
                    //   「环岛外面接的几条路一条都找不到」→ 前方/左右全空。
                    int far = s2.other(node);
                    RoadNet.Node fn = net.node(far);
                    RoadNet.Node nn = net.node(node);
                    if (fn == null || nn == null) continue;
                    double d2 = Math.hypot(fn.x - nn.x, fn.z - nn.z);
                    for (Hit h3 : probeNamedRoads(far, cur, 4)) {
                        String n3 = h3.name;
                        if (n3.equals(cur) || isNoise(n3) || isRingName(n3)) continue;
                        boolean dup = false;
                        for (Hit h : hits) if (h.name.equals(n3)) { dup = true; break; }
                        // 距离 = 到当前节点的累计 + 到穿透入口那一段 + 穿透路径真实长度
                        if (!dup) hits.add(new Hit(n3, (int) Math.round(cum + d2 + h3.dist)));
                    }
                }
            }
            // 选下一条往前走的路：<b>只允许沿当前道路直行</b>。
            // ⚠ 以前是 dot > 0.3（偏 72° 内都算往前）+ 允许跨路名继续，
            //   那等于在路口会左转/右转寻路 —— 底部白条于是会列出
            //   「从这条路口拐出去、甚至绕到反方向」的路名，和牌面语义不符。
            //   现在：必须几乎同向（dot > 0.9 ≈ 25° 内），且路名必须相同
            //   （或同一物理路被拆段，用 sameRoad 认；无名连接段允许）。
            RoadNet.Seg best = null;
            double bestScore = -2;
            RoadNet.Node cn = net.node(node);
            if (cn == null) break;
            double vn = Math.hypot(vx, vz);
            if (vn < 1e-9) break;
            // ★ 当前节点是不是「真路口」
            //   用户定的判据：drive 只负责「沿着一条路往前走」—— 中途改名完全允许
            //   （××西路 → ××东路，甚至整条路换个名字，都还是同一条路），
            //   但绝不许借「方向大致相同」拐到另一条路上去，也不用限制距离。
            //   几何上区分「改名点」和「真路口」只有一个可靠依据：
            //   真路口一定挂着一条方向明显偏开的<b>有名</b>路段；
            //   改名点 / 普通弯道那里，除了继续往前的那一条，没有任何别的方向。
            //   ⚠ 以前没有这一判据，只要下一条段 dot > 0.9（≈25° 内）就无条件续名，
            //     于是缓弯 + 改名可以一路「合法」串到完全不相干的路上。
            boolean nodeIsCrossing = false;
            for (RoadNet.Seg s2 : nodeSegs.getOrDefault(node, List.of())) {
                if (s2.name.isEmpty()) continue;            // 无名连接段不代表路口
                if (sameRoad(s2.name, cur)) continue;       // 本路自己不算
                if (LEVEL_FILTER_ENABLED && Math.abs(s2.y - curSegY) > SAME_LEVEL_TOL) continue;
                RoadNet.Node fn2 = net.node(s2.other(node));
                if (fn2 == null) continue;
                double dx2 = fn2.x - cn.x, dz2 = fn2.z - cn.z;
                double dn2 = Math.hypot(dx2, dz2);
                if (dn2 < 1e-9) continue;
                double dot2 = (dx2 * vx + dz2 * vz) / (dn2 * vn);
                if (dot2 < 0.7) { nodeIsCrossing = true; break; }   // 夹角 > 45° ⇒ 这里是路口
            }
            for (RoadNet.Seg s2 : nodeSegs.getOrDefault(node, List.of())) {
                if (visited.contains(s2.id)) continue;
                int far = s2.other(node);
                RoadNet.Node fn = net.node(far);
                if (fn == null) continue;
                double dx = fn.x - cn.x, dz = fn.z - cn.z;
                double dn = Math.hypot(dx, dz);
                if (dn < 1e-9) continue;
                double dot = (dx * vx + dz * vz) / (dn * vn);
                boolean sameName = s2.name.isEmpty() ? false
                        : (s2.name.equals(cur) || sameRoad(s2.name, cur));
                boolean segIsRing = s2.name.contains("环岛") && dn <= RING_SEG_MAX;
                boolean curIsRing = cur.contains("环岛");
                double score;
                if (false && curIsRing && !segIsRing && !s2.name.isEmpty()) {
                    // 暂时停用：这套「必须绕到对侧才出环岛」的判据实测会把右栏算错
                    // （右=中心街/185，而正确值是沿江南路/950），解放西路也没因此取到。
                    // 回退到下面「环岛段低优先级 + 改名延续」的组合，先保住左右栏正确。
                    double ox = fn.x - cn.x, oz = fn.z - cn.z;
                    double ol = Math.hypot(ox, oz);
                    double outDot = (ol > 1e-9 && ringLen > 1e-9)
                            ? (ox * ringVx + oz * ringVz) / (ol * ringLen) : 1;
                    if (outDot > -0.3) continue;
                    if (dot < -0.5) continue;
                    score = 3.0 + dot * 0.001;
                } else if (sameName) {
                    // ⚠ 同一条路（或同一物理路被拆段）→ <b>无条件跟着走</b>：
                    //   路本身拐弯（弯道、曲线、甚至大角度）都不算「转弯」，
                    //   这正是用户要的「本路拐弯仍算直行」。
                    //   只挡掉完全掉头（dot 很负）这种末端折返的情况。
                    if (dot < -0.5) continue;
                    score = 2.0 + dot * 0.001;      // 同路永远优先于无名连接段
                } else if (s2.name.isEmpty()) {
                    // 无名连接段：必须是几乎正对着的（≈25° 内），否则就是拐进别的路了
                    if (dot <= 0.9) continue;
                    score = dot;
                } else {
                    // 不同路名的岔路：
                    //   · 明显拐弯（dot 小）→ 停，那是真交叉口；
                    //   · 几乎完全同向（dot > 0.9 ≈ 25°）→ 视为「这条路在中途换了名字」，
                    //     继续往前走，否则 drive 到第一个同名变化处就断，底部白条永远只有一条；
                    //   · 环岛段 → 环岛的行车段方向本来就是斜的（实测 136°/226°，与正南差 44°），
                    //     不放行就穿不过环岛，环岛另一侧的路（如人民东路）永远取不到。
                    // ⚠ 环岛判定额外要求「这一段本身很短」（RING_SEG_MAX）：真正的环岛是由
                    //   若干短段拼成的；如果一条叫「××环岛」的段长达几百格，那多半是名字被
                    //   标在了环岛外的引道上，放行会把整条引道当成环岛硬穿过去。
                    // ⚠ 连续环岛段也限 3 段，避免在环里绕圈。
                    if (segIsRing && ringRun < RING_MAX_SEGS) {
                        if (dot < -0.3) continue;
                        // ⚠ 得分必须<b>低于</b>「正常往前走的段」（改名延续 dot≈1.0）。
                        //   用 1.0 时环岛会压过出口：实测到环岛北侧的 node242 后，
                        //   又选了环岛段继续绕，step=5 回到起点 node240，随后段数用尽而停 ——
                        //   「前方」就永远卡在环岛这一侧。
                        score = 0.5 + dot * 0.001;
                    } else {
                        if (dot <= 0.9) continue;
                        // ★ 真路口：不同名的路一律视为「从这里拐出去」⇒ drive 到此为止。
                        //   只有在「这个节点上没有任何偏开的路」时（纯改名点 / 缓弯），
                        //   才允许把 dot > 0.9 的同向段当成同一条路的下一段继续走。
                        if (nodeIsCrossing) continue;
                        score = dot;
                    }
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = s2;
                }
            }
            if (best == null) break;
            // ⚠ 环岛段<b>不接管「本路」这个名字</b>。环岛是「穿过路口的过程」，不是一条路。
            //   以前让它接管，环岛绕完 cur 就变成「××环岛」，出口那条真正的路因为名字不同
            //   再也认不回来 —— trace 实测：cur=东方红路 → cur=东方红环岛，之后整条链都在
            //   环岛里打转，环岛另一侧（解放西路那条方向）永远取不到。
            //   保持 cur 不变后，出环岛时接回同名路会走 sameName 分支（得分 2.0），
            //   高于继续绕环岛（0.5），自然从对侧出去。
            if (!best.name.isEmpty() && !best.name.contains("环岛")) {
                if (!best.name.equals(cur)) {
                    // ⚠ 很短的一段换了名字 ⇒ 多半是路网标注错误，当噪音直接跨过去，不算「改名」。
                    //   实测 (1136,-463)→(1136,-448) 只有 15 格，却被标成「南二环」，
                    //   夹在北二环和东二环中间。把它当一次象限跨越计，会让路径提前停住，
                    //   于是走不到东二环 × 雨花大道（(1136, 660~833)）那个真实交叉。
                    double segLen = 0;
                    RoadNet.Node f2 = net.node(best.other(node));
                    if (f2 != null && cn != null) {
                        segLen = Math.hypot(f2.x - cn.x, f2.z - cn.z);
                    }
                    if (segLen > 0 && segLen < SHORT_SEG_IGNORE) {
                        if (TRACE_DRIVE) {
                            System.out.printf("    [drive] 短段改名 %s → %s（%.0f格），当噪音跳过%n",
                                    cur, best.name, segLen);
                        }
                        // 不改 cur、不计次数
                    } else if (++nameChanges > 2) {
                        if (TRACE_DRIVE) {
                            System.out.printf("    [drive] 路名已改 %d 次（%s），判定在绕圈，停止 cum=%.0f%n",
                                    nameChanges, best.name, cum);
                        }
                        break;
                    } else {
                        cur = best.name;
                    }
                }
            }
            // 记录「进入环岛」那一刻的行驶方向（只在第一段环岛时记一次）
            boolean bestIsRing = best.name.contains("环岛") && !prevRing;
            if (bestIsRing) {
                ringVx = vx;
                ringVz = vz;
                ringLen = Math.hypot(vx, vz);
            }
            prevRing = best.name.contains("环岛");
            ringRun = best.name.contains("环岛") ? ringRun + 1 : 0;
            // 换段时同步层次基准（无名连接段在这里也会把 curSegY 带过去，
            // 于是「高架 → 匝道 → 地面」能一路走通，而不是停在匝道口）
            curSegY = best.y;
            visited.add(best.id);
            int far = best.other(node);
            RoadNet.Node fn = net.node(far);
            if (fn == null) break;
            segStartCum = cum;      // 下一段的起点就是当前节点处的累计距离
            segFrom = cn;
            double nvx = fn.x - cn.x;
            double nvz = fn.z - cn.z;
            // ★ 累计偏转：只沿「这一条路往前走」才算直行，拐太多了就不是同一条路。
            //   ⚠ 这是「沿北二环开 1.5 公里撞上 G1 首都高速」的根治。
            //   因为 roadBase 会把方位词删掉，「北二环 / 南二环 / 东二环 / 西二环」被认成同一条路，
            //   drive 于是沿着整条环线绕了一整圈，最后在西二环那头收集到 G1 ——
            //   而北二环跟 G1 压根没有交叉。
            //   用户定的判据是「沿着一条路走、不偏离」，不限制距离，但**不许绕**：
            //   累计转过 180° 就已经走到反方向去了，直接停。
            double prevLen = Math.hypot(vx, vz);
            double newLen = Math.hypot(nvx, nvz);
            if (prevLen > 1e-9 && newLen > 1e-9) {
                double dot = (vx * nvx + vz * nvz) / (prevLen * newLen);
                double turn = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, dot))));
                totalTurn += turn;
                if (totalTurn > 180.0) {
                    if (TRACE_DRIVE) {
                        System.out.printf("    [drive] 累计偏转 %.0f° > 180°，停止（cur=%s cum=%.0f）%n",
                                totalTurn, cur, cum);
                    }
                    break;
                }
            }
            vx = nvx;
            vz = nvz;
            cum += Math.hypot(vx, vz);
            node = far;
        }
        return hits.size() > 6 ? hits.subList(0, 6) : hits;
    }

    /**
     * 几何补漏：在一段路（a → b）中间找「平面穿过它、但路网没在交点建节点」的其它道路。
     * <p>
     * 实测本服就存在这种数据缺陷：「雨花大道」东向的节点链是
     * {@code 324 → 482 → 577 → 1000 → 1045 → …}，而「车站路」的节点在 <b>x=822</b>（z=660）——
     * 正好落在那条 {@code 577→1000} 的长直段<b>内部</b>，两边都不共享节点。
     * 纯按节点遍历的 {@link #drive} 会整条漏掉车站路，牌面表现就是
     * 「左转明明有车站路，却取不到」。
     * <p>
     * 判定：两条线段在平面内真正相交（交点参数 t、u 都严格落在 (0,1) 内），
     * 且同层、非本路、非无名。与端点重合的段跳过 —— 那种是节点级交叉，
     * 上面的节点遍历已经处理过，重复会印两次。
     */
    private void scanSegmentCrossings(RoadNet.Node a, RoadNet.Node b, String cur, String exclude,
                                      List<Hit> hits, double baseCum, double curSegY) {
        if (a == null || b == null) return;
        double dx1 = b.x - a.x, dz1 = b.z - a.z;
        double len1 = Math.hypot(dx1, dz1);
        if (len1 < 1e-6) return;
        for (RoadNet.Seg s : net.segs) {
            String nm = s.name;
            if (nm.isEmpty() || isNoise(nm) || isRingName(nm)) continue;
            if (nm.equals(cur) || sameRoad(nm, exclude)) continue;
            // ⚠ 这里<b>必须</b>筛同层，而且必须用「当前段 y」比：
            //   本方法是按<b>平面几何相交</b>找路的 —— 高架从地面路正上方穿过时，
            //   两者在平面上确实相交，但上下并不相通。不筛就会在牌面上写
            //   「前方 200m 地面那条路」，那正是「立交被当成路口」。
            //
            // ⚠⚠ 但 <b>y 不可靠</b>（它是 MTR 的路径层）：实测人民东路
            //   (1102,-288)→(1362,-288) 标成 y=137，而它实际就是地面那条东西向公路，
            //   与东二环（y≈89）相差 48 格 —— 纯按 y 筛会把这条真实交叉整个丢掉，
            //   表现就是「东二环往南走了 300 米，人民东路没进前方」。
            //   所以：y 差超限时再用<b>沥青层</b>判一次，真不同层才丢。
            if (LEVEL_FILTER_ENABLED && Math.abs(s.y - curSegY) > SAME_LEVEL_TOL) {
                boolean reallyDifferent = true;
                if (surfaceProbe != null) {
                    RoadNet.Node pa = net.node(s.from), pb = net.node(s.to);
                    if (pa != null && pb != null) {
                        double ya = surfaceProbe.groundY(
                                (int) Math.round((pa.x + pb.x) / 2), (int) Math.round((pa.z + pb.z) / 2),
                                s.y, 3);
                        double yb = surfaceProbe.groundY(
                                (int) Math.round((a.x + b.x) / 2), (int) Math.round((a.z + b.z) / 2),
                                curSegY, 3);
                        if (!Double.isNaN(ya) && !Double.isNaN(yb)) {
                            reallyDifferent = Math.abs(ya - yb) > 5;
                        }
                    }
                }
                if (reallyDifferent) continue;
            }
            // 共享端点的段属于节点级交叉，已由上面的节点收集处理
            if (s.from == a.id || s.to == a.id || s.from == b.id || s.to == b.id) continue;
            RoadNet.Node p = net.node(s.from), q = net.node(s.to);
            if (p == null || q == null) continue;
            double dx2 = q.x - p.x, dz2 = q.z - p.z;
            double den = dx1 * dz2 - dz1 * dx2;
            if (Math.abs(den) < 1e-9) continue;                    // 平行
            double t = ((p.x - a.x) * dz2 - (p.z - a.z) * dx2) / den;
            double u = ((p.x - a.x) * dz1 - (p.z - a.z) * dx1) / den;
            // 交点必须落在<b>我们行驶的这一段内部</b>（留 2% 边距，挡掉角点擦碰）；
            // 另一条路则允许端点落在这里 —— 本服「车站路」就是端点(822,660)垂直顶在
            // 雨花大道上（T 型连接但两边没建共享节点），要求 u 也停在内部会把它漏掉。
            if (t <= 0.02 || t >= 0.98) continue;
            if (u < -0.02 || u > 1.02) continue;
            int dist = (int) Math.round(baseCum + t * len1);
            boolean dup = false;
            for (Hit h : hits) {
                if (h.name.equals(nm)) { dup = true; break; }
            }
            if (!dup) hits.add(new Hit(nm, dist));
        }
    }

    /** 从「××辅路 / ××辅道 / ××环岛」剥出主路名；不是这几种返回 null */
    private static String mainRoadOf(String name) {
        if (name == null || name.isEmpty()) return null;
        // ⚠ 「环岛」也要剥：环岛是路口本身，不是一条可以印在「本路」上的路名。
        //   不剥的话会出现「本路＝西二环环岛」这种面板，而现实里的指路牌不会这么写。
        for (String suf : new String[]{"辅路", "辅道", "环岛"}) {
            if (name.endsWith(suf)) {
                String main = name.substring(0, name.length() - suf.length()).trim();
                if (!main.isEmpty()) return main;
            }
        }
        return null;
    }

    /**
     * 从一个节点出发，沿<b>无名连接段</b>多跳穿透，收集沿途找到的有名路名。
     * <p>
     * 为什么需要：本服南向那个路口往前是一个<b>环岛</b>，环岛内部一整圈全是无名段
     * （`node238` 一圈 160,-971 附近）。只穿一跳的话，环岛外接的路一条都取不到，
     * 牌面上就是「前方 / 左 / 右 全空」。
     *
     * @param maxHops 最多穿几跳无名段（环岛一般 2~3 跳）
     */
    /**
     * 从一个节点出发，沿<b>无名连接段</b>多跳穿透，收集沿途找到的有名路名<b>和真实路径长度</b>。
     * <p>
     * 为什么需要：本服南向那个路口往前是一个<b>环岛</b>，环岛内部一整圈全是无名段
     * （`node238` 一圈 160,-971 附近）。只穿一跳的话，环岛外接的路一条都取不到，
     * 牌面上就是「前方 / 左 / 右 全空」。
     * <p>
     * ⚠ 必须<b>带距离</b>返回。以前只返回路名，调用方一律用「cum + 第一跳长度」当距离，
     * 于是 4 跳之外、几百米外捞到的路名全被记成很近的距离 ——
     * 牌面实测就是「右=中心街/185」，而中心街真实位置在 569 米外、
     * 而且还在<b>反方向</b>（它是沿穿透路径绕到对侧才捞到的）。
     * <p>
     * ⚠ 穿透总长也要封顶：无名连接段是路口内部的短连接，4 跳走不了几百米。
     * 不封顶就会顺着一条长无名段跑到很远的路口，把那里的路名当成「本路口前方」。
     *
     * @param maxHops 最多穿几跳无名段（环岛一般 2~3 跳）
     */
    private List<Hit> probeNamedRoads(int startNode, String excludeName, int maxHops) {
        List<Hit> out = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        java.util.ArrayDeque<double[]> q = new java.util.ArrayDeque<>();
        q.add(new double[]{startNode, 0, 0});
        seen.add(startNode);
        while (!q.isEmpty()) {
            double[] cur = q.poll();
            int nid = (int) cur[0];
            int hop = (int) cur[1];
            double walked = cur[2];
            RoadNet.Node base = net.node(nid);
            for (RoadNet.Seg s : nodeSegs.getOrDefault(nid, List.of())) {
                String nm = s.name;
                if (nm.isEmpty() || isNoise(nm)) continue;
                if (sameRoad(nm, excludeName)) continue;
                RoadNet.Node fn = net.node(s.other(nid));
                double segLen = (base != null && fn != null)
                        ? Math.hypot(fn.x - base.x, fn.z - base.z) : 0;
                int dist = (int) Math.round(walked + segLen);
                boolean dup = false;
                for (Hit h : out) {
                    if (h.name.equals(nm)) { dup = true; break; }
                }
                if (!dup) out.add(new Hit(nm, dist));
            }
            if (hop + 1 >= maxHops) continue;
            for (RoadNet.Seg s : nodeSegs.getOrDefault(nid, List.of())) {
                if (!isNoise(s.name)) continue;         // 只沿无名段继续走
                int far = s.other(nid);
                if (!seen.add(far)) continue;
                RoadNet.Node fn = net.node(far);
                double add = (base != null && fn != null)
                        ? Math.hypot(fn.x - base.x, fn.z - base.z) : 0;
                double w2 = walked + add;
                if (w2 > PROBE_MAX_PATH) continue;      // 穿透总长封顶
                q.add(new double[]{far, hop + 1, w2});
            }
        }
        return out;
    }

    /** 单个路口组的出口列表 */
    private static final class Exit {
        int node;
        RoadNet.Seg seg;
        double deg;
        String road;
        List<Hit> hits;
    }

    private List<Exit> junctionExits(List<Integer> nids) {
        Set<Integer> idSet = new HashSet<>(nids);
        List<Exit> out = new ArrayList<>();
        Set<Integer> done = new HashSet<>();
        for (int nid : nids) {
            RoadNet.Node n = net.node(nid);
            if (n == null) continue;
            for (RoadNet.Seg s : nodeSegs.getOrDefault(nid, List.of())) {
                if (done.contains(s.id)) continue;
                int far = s.other(nid);
                if (idSet.contains(far)) continue;      // 路口内部短段
                RoadNet.Node fn = net.node(far);
                if (fn == null) continue;
                RoadNet.Seg use = s;
                RoadNet.Node farNode = fn;
                // 长无名段按「共线推断」拿到的路名（null = 不适用）
                String inferredName = null;
                // 出口「真正的起点节点」：没穿透时就是路口节点；穿透后是远端的那个节点，
                // 因为 hop 段挂在它上面。
                // ⚠ 这里以前一律传 nid，导致 drive(nid, hop) 里 hop.other(nid) 找不到 nid
                //   （hop 的两个端点都不是它），other() 退回 from —— drive 于是从错误的一端
                //   出发、方向整个反过来：实测 node280 的南向出口被 drive 成一路往北走到 -971，
                //   于是「前方」永远是空。
                int exitNode = nid;
                if (isNoise(s.name)) {
                    double segLen = Math.hypot(fn.x - n.x, fn.z - n.z);
                    boolean longUnnamed = s.name.isEmpty() && segLen > MAX_NONAME_HOP_LEN;
                    if (longUnnamed) {
                        String col = nameOfCollinearSeg(s, null);
                        if (!col.isEmpty()) inferredName = col;
                    }
                    if (inferredName != null) {
                        // ⚠ 长无名段不是「路口内部的连接段」，而是<b>还没命名的一条真实道路</b>。
                        //   两边都不能走极端：
                        //   · 拿它穿透 → 会捞到几百米外的路名（实测 920 格外的「政修路」
                        //     被算成了这个地面丁字口的一条出口，off=920）；
                        //   · 直接丢掉 → 靠它才有第二条腿的路口会凑不够 2 条腿，
                        //     整块牌都不出（实测丢了 4 个路口：(9391,6731)(9319,6731)
                        //     (-5219,-3632)(-1436,660)）。
                        //   正解：它<b>本身</b>就是这个路口的一条腿，名字按「共线推断」取 ——
                        //   同一条直线上的最近有名段（本服 z=660 那条线往东 517 格是「雨花大道」）。
                        //   ⚠ 共线也推不出名字时<b>不能丢弃</b>，否则靠它才有第二条腿的路口会整块牌都不出
                        //     （实测 (-5219,-3632)：两条 145/183 格的无名段，推不出名字，
                        //      丢弃后 exits=0 → 不出牌）。那种情况退回下面的穿透逻辑。
                        use = s;
                        farNode = fn;
                    } else {
                    // 无名连接段（路口内部拿空名字接出去的那种）：穿透到对端，
                    // 用对端那条有名段代表这个出口。以前这里直接 continue，
                    // 整条腿就被吞掉了 —— 表现是「这个路口一块牌都不出」。
                    RoadNet.Seg hop = null;
                    // ⚠ 穿透时必须挑「与进入方向最一致」的那条有名段，不能只取第一个非 noise 段。
                    //   实测 node280 的南向腿是一条短无名段，穿透到 node236 后如果随便抓一条，
                    //   会抓到往<b>北</b>的段，于是 drive 一路往北走到 -1013 的死胡同，
                    //   「前方」永远取不到环岛以南的路（人民东路/解放西路）。
                    double bdx = fn.x - n.x, bdz = fn.z - n.z;
                    double bl = Math.hypot(bdx, bdz);
                    double bestDotH = -2;
                    for (RoadNet.Seg s3 : nodeSegs.getOrDefault(far, List.of())) {
                        if (s3.id == s.id) continue;
                        if (idSet.contains(s3.other(far))) continue;
                        if (isNoise(s3.name)) continue;
                        RoadNet.Node hf = net.node(s3.other(far));
                        if (hf == null) continue;
                        double hx = hf.x - n.x, hz = hf.z - n.z;
                        double hl = Math.hypot(hx, hz);
                        double dotH = (bl > 1e-9 && hl > 1e-9) ? (hx * bdx + hz * bdz) / (hl * bl) : 0;
                        if (dotH > bestDotH) {
                            bestDotH = dotH;
                            hop = s3;
                        }
                    }
                    if (hop == null) {
                        // ⚠ 穿透不到有名路时，如果这条噪声段<b>自己是有名字的</b>（如「××辅路」），
                        //   就用它自己代表这条腿，不要直接丢弃。
                        //   实测 node283（y=82 地面）四条腿是「东方红路 / 无名 / 无名 / 高穗大道辅路」，
                        //   辅路被当噪声丢掉后只剩 1 条腿 → exits.size()<2 → 整个路口不出牌，
                        //   表现就是「牌子就在路口旁边，却一点数据都没有」。
                        //   显示的「辅路」字样由 SignDataProvider.stripAux 剥掉，牌面写「××大道」。
                        if (s.name.isEmpty()) continue;
                        use = s;
                        farNode = fn;
                    } else {
                        use = hop;
                        farNode = net.node(hop.other(far));
                        if (farNode == null) continue;
                        exitNode = far;      // hop 挂在 far 上，drive 必须从 far 出发
                    }
                    }   // end else：短无名段走穿透
                }
                // ⚠ 这里<b>不筛</b>同层（见 JUNCTION_LEVEL_FILTER）：一个路口上挂的段
                // 本来就可能是跨层的（高架路口同时连着地面匝道），而 howtogo 用
                // 无名连接段把这件事显式表达出来了。共享节点 = 真连通；
                // 高架从地面路口上方穿过时两边不共享节点，根本进不来。
                if (JUNCTION_LEVEL_FILTER && Math.abs(use.y - n.y) > SAME_LEVEL_TOL) continue;
                done.add(s.id);
                Exit e = new Exit();
                e.node = exitNode;
                e.seg = use;
                // 方向：必须和 drive() 用<b>同一个起点</b>来算。
                // ⚠ 穿透过的出口，drive 是从 exitNode 出发的；如果这里仍拿原路口节点 n 算方位，
                //   会出现「记的方位是东、drive 实际往西」—— 左栏于是取到反方向那条路的交叉
                //   （实测左栏写出「中央北路 400m」，而中央北路在路口右边）。
                RoadNet.Node degBase = net.node(exitNode);
                double bx = degBase != null ? degBase.x : n.x;
                double bz = degBase != null ? degBase.z : n.z;
                e.deg = degBetween(bx, bz, farNode.x, farNode.z);
                // ⚠ 辅路要认主路：路网里「高穗大道辅路」这类是主路的辅道，
                //   牌面上不该出现「××辅路」。剥掉后缀直接用主路名，
                //   drive() 的排除名也用主路名（沿途同名主路段才不会又被当成交叉口）。
                String nmUse = use.name;
                if (nmUse.isEmpty() && inferredName != null) nmUse = inferredName;
                String main = mainRoadOf(nmUse);
                e.road = main != null ? main : nmUse;
                // ⚠ 同一路名 + 相近方位只保留一个出口（多节点路口会把同一批路枚举多次）。
                //   ⚠ 必须用<b>路名完全相同</b>判断，不能用 sameRoad：
                //     sameRoad 比的是「去掉方位词后的主体名」，于是
                //     「中央北路」和「中央南路」会被当成同一条路 —— 去重后整条右转栏消失。
                boolean dupExit = false;
                Exit replaced = null;
                for (Exit old : out) {
                    if (old == e) continue;
                    if (!old.road.equals(e.road)) continue;
                    double ddeg = Math.abs(((old.deg - e.deg + 540) % 360) - 180);
                    if (ddeg < 25) {
                        dupExit = true;
                        // ⚠ 同一方向的主路和辅路会被 mainRoadOf 剥成<b>同一个路名</b>，在这里撞车。
                        //   必须让<b>主路出口</b>胜出。理由（实测）：
                        //   辅路出口的 drive 是沿辅路自己往前跑的 —— 辅路和主路平行，
                        //   常有一段几百米长、中间没有节点，于是主路和附近所有路都被
                        //   scanSegmentCrossings 当成「横穿路」一次性收进来，距离全挤在同一个数上。
                        //   拿着这份数据当「本路东行」，左右栏就变成了几百米外完全无关的路名
                        //   （实测：南向东方红路的左栏写「中央北路 400m」，而中央北路在反方向）。
                        if (isAux(old.seg.name) && !isAux(use.name)) {
                            replaced = old;
                        }
                        break;
                    }
                }
                if (replaced != null) {
                    out.remove(replaced);       // 主路出口取代辅路出口
                } else if (dupExit) {
                    continue;
                }
                // ⚠ 出口段 / 出发节点 / 方位必须同源，三者错位就会「记的方位是东、drive 往西走」。
                //   出发端必须取「<b>离路口最近的那一端</b>」：
                //   seg295 是 (516)->(160)，from 是 516（远端），从它出发等于从东头往西走 —— 方向整个反了。
                //   实测这就是「左栏（应该往东）却取到西侧中央北路 400m」的真凶。
                RoadNet.Node useA = net.node(use.from), useB = net.node(use.to);
                int driveStart;
                if (useA != null && useB != null) {
                    double dA = Math.hypot(useA.x - n.x, useA.z - n.z);
                    double dB = Math.hypot(useB.x - n.x, useB.z - n.z);
                    driveStart = (dA <= dB) ? use.from : use.to;
                } else {
                    driveStart = exitNode;
                }
                RoadNet.Node startNd = net.node(driveStart);
                // ⚠ farNode 必须取「这条段的另一端」。
                //   原来用 hop.other(far)，当 far 不是该段端点时 other() 退回 from，
                //   于是 farNode 可能和 driveStart 是<b>同一个点</b>，方位角算成 0/乱值，
                //   左右栏就按错的方位分边 —— 实测「中央北路（西侧 266°）被写进左栏」。
                RoadNet.Node farNd = net.node(driveStart == use.from ? use.to : use.from);
                if (farNd == null) farNd = farNode;
                farNode = farNd;
                if (startNd != null && farNd != null) {
                    e.deg = degBetween(startNd.x, startNd.z, farNd.x, farNd.z);
                }
                e.node = driveStart;
                e.hits = drive(driveStart, use, 120, e.road);
                out.add(e);
            }
        }
        return out;
    }

    /**
     * 前方显示的最小距离。
     * <p>
     * 同一条物理道路经常被拆成多段、各段名字不同（如「人民东路」接「人民西路」）。
     * 如果沿本路直行遇到的第一个"交叉路"距离小于这个值，说明那其实是本路的下一段命名，
     * 不是真正的交叉路口 —— 不显示它，直接跳到下一个。
     */
    public static final int MIN_AHEAD_DIST = 50;

    /**
     * 过滤「前方」的交叉路：从路口中心起算 < {@link #MIN_AHEAD_DIST} 的一律丢掉。
     * <p>
     * ⚠ 逐条过滤，不要只丢第一条。阈值语义是「50 米以内都不算下一个路口」——
     *   只丢第一条时，路口密集地段会把「刚好卡在 40 米」的第二、三条也印上去，
     *   牌面就出现「明明还没到路口，却写着几十米」的情况。
     * ⚠ 调用前必须已按距离排序。
     */
    private static List<Hit> filterAhead(List<Hit> hits) {
        List<Hit> out = new ArrayList<>();
        if (hits == null) return out;
        for (Hit h : hits) {
            if (h.dist < MIN_AHEAD_DIST) continue;
            out.add(h);
        }
        return out;
    }

    /**
     * 「同一层」的高度容差（格）。
     * <p>
     * ⚠ <b>已不再用于任何筛选</b>，原因见 {@link #LEVEL_FILTER_ENABLED}。
     * 保留这个常量只为说明本服 howtogo 的分层确实是
     * 71/74、82~84、88~93、96、106、130、137（相邻层差 6~10 格）。
     */
    private static final double SAME_LEVEL_TOL = 5.0;

    /**
     * 菱形兜底搜索（{@code findPerpendicularRoad}）允许的层差（格）。
     * <p>
     * 比 {@link #SAME_LEVEL_TOL} 宽：那是「沿路往前走时，旁边这条算不算同层路口」的判据，
     * 而这里是「菱形为空时的最后一道兜底」，宁可认下一条同属地面、但 y 标得差十几格的路，
     * 也不该让菱形空着。
     * <p>
     * 实测 (-1640,319) 西二环环岛 × 新雨路：新雨路地面 y=74、路口段 y=92，差 18 格，
     * 但地图上就是同一个平交十字路口（新雨路高架从上面穿过）。用 5 格容差会把
     * 新雨路判死，菱形于是空白 —— 而这条路正是牌面该写的横穿路。
     */
    private static final double CROSS_LEVEL_TOL = 20.0;

    /** 环岛段的最大长度（格）：超过这个值的「××环岛」段多半是标在引道上的，不能当环岛硬穿 */
    private static final double RING_SEG_MAX = 100.0;
    /** 最多连续走几段环岛段（用来穿过环岛，不是绕圈）。实测东方红环岛一圈 4 段，取 6 有余量 */
    private static final int RING_MAX_SEGS = 6;
    /** 诊断开关：-Dlupai.trace=true 时把 drive() 走过的每一步打到 stdout */
    private static final boolean TRACE_DRIVE = Boolean.getBoolean("lupai.trace");

    /**
     * 「同层才认」这个筛选是否启用（用于 {@code drive} / {@code scanSegmentCrossings} /
     * {@code findPerpendicularRoad}）—— <b>启用</b>，但比较基准换成了<b>段 y</b>。
     * <p>
     * 踩过的坑（记录清楚免得再犯）：
     * <ol>
     *   <li>howtogo 的 {@code y} <b>不是世界高度</b>。实测「G1 首都高速」报 y=137，
     *       而它存档里的路面在 y=70~83。</li>
     *   <li><b>节点 y 和它挂着的段 y 互相矛盾</b>：节点
     *       {@code 236 = (160,137,-610)} 上面挂的「高穗大道」段 y=137，
     *       但两条通向地面的无名连接段 y=<b>82</b>，差 55 格。</li>
     *   <li>原实现用 {@code abs(段.y - 节点.y) > 5} 判「不同层」，于是那两条腿被
     *       当成「地下的路」扔掉 ⇒ 没有侧向出口 ⇒ 菱形空、前方/左右全空 ⇒
     *       牌子上只剩一个光秃秃的十字加菱形图案。</li>
     * </ol>
     * <b>结论：段 y 之间是可比的（它是这条路自己的层次属性），节点 y 不能拿来比。</b>
     * 所以 {@code junctionExits} 不再筛（跨层连接由无名段显式表达，那是匝道，真算路口），
     * 而沿路寻路时必须筛 —— 否则高架正下方穿过一条地面路，会被写成「前方 200m XXX路」。
     */
    private static final boolean LEVEL_FILTER_ENABLED = true;

    /**
     * {@code junctionExits} 里「出口必须与节点同层」这个筛选 —— <b>关闭</b>。
     * <p>
     * 理由：一个路口上挂的段本来就可能是<b>不同层</b>的（高架路口同时连着地面匝道），
     * 而 howtogo 用「无名连接段」把这件事<b>显式</b>表达出来了
     * （高架段 y=137 → 无名段 y=82 → 地面段 y=74）。
     * 按 y 把这些连接判死，等于把数据里明明连着的路当作不存在。
     * <p>
     * 这里不筛不会把「上下完全不相交的路」算成路口 —— 因为
     * {@code junctionExits} 只枚举<b>挂在该节点上</b>的段，共享节点就是真连通；
     * 高架从地面路口<b>上方穿过</b>时两边不共享节点，根本进不来。
     */
    private static final boolean JUNCTION_LEVEL_FILTER = false;
    /** 横穿路兜底搜索半径（格）：路口自身取不到时，在这么大范围内找一条垂直方向的路 */
    private static final double CROSS_SEARCH_RADIUS = 100.0;
    /** 「大致垂直」容差（度）：路段走向与当前行驶方向偏离 90° 不超过这个值 */
    private static final double CROSS_PERP_TOL = 35.0;

    /**
     * 横穿路兜底：路口自身没有可用的横穿出口（丁字口 / 岔路无名 / 只剩本路绕回来）时，
     * 在路口 <b>100 格</b>内找一条「<b>有名字</b> + 走向<b>大致垂直于当前行驶方向</b>」的路。
     * <p>
     * ⚠ 只认有名段：无名连接段（含「辅路 / 互通」这类噪声名）印到菱形里等于空白。
     * ⚠ 只认垂直走向：不垂直的就是本路的延伸或平行辅路，印上去会让菱形显示成「本路自己」。
     * ⚠ 必须排除本路（同主体名）：一条路自己拐弯时，100 格内会搜到它自己的另一段。
     */
    private String findPerpendicularRoad(double cx, double cz, double headingDeg, String selfRoad,
                                         double selfSegY, Set<Integer> jnids) {
        RoadNet.Seg best = null;
        double bestD = CROSS_SEARCH_RADIUS;
        for (RoadNet.Seg s : net.segs) {
            if (s.name.isEmpty()) continue;
            // ⚠ 高速不能当「路口横穿路」：高速在平面图上经常<b>正压在</b>地面道路上方，
            //   离得还比真正的横穿路近得多。实测 (-516,660) 那个地面路口，
            //   G1 首都高速的高架段离 1 格、真正的雨花大道在 517 格外。
            //   靠名字排除高速，比靠「是否共享节点」可靠 —— 后者会把本该认的地面路一起误杀。
            if (s.name.contains("高速")) continue;
            if (isNoise(s.name) || isRingName(s.name)) continue;
            // ⚠ 兜底搜索的层容差比 SAME_LEVEL_TOL 宽：这里是「菱形为空」的最后一道兜底，
            //   宁可把一条同属地面、但 y 标得差十几格的路认下来，也不该让菱形空着。
            //   实测 (-1640,319) 西二环环岛 × 新雨路：新雨路地面 y=74、路口段 y=92，
            //   差 18 格 —— 它们在地图上是同一个平交十字路口（新雨路高架从上面过）。
            //   用 5 格的容差会把新雨路判死，菱形于是空白。
            if (LEVEL_FILTER_ENABLED && Math.abs(s.y - selfSegY) > CROSS_LEVEL_TOL) continue;
            if (selfRoad != null && !selfRoad.isEmpty() && sameRoad(s.name, selfRoad)) continue;
            RoadNet.Node a = net.node(s.from), b = net.node(s.to);
            if (a == null || b == null) continue;
            double segDeg = degBetween(a.x, a.z, b.x, b.z);
            double rel = Math.abs(((segDeg - headingDeg + 180) % 360 + 360) % 360 - 180);
            if (Math.abs(rel - 90) > CROSS_PERP_TOL) continue;
            double d = RoadNet.distToSeg(cx, cz, a.x, a.z, b.x, b.z);
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        if (best != null) {
            if (TRACE_DRIVE) {
                System.out.printf("  [cross-backup] center=(%.0f,%.0f) heading=%.0f self=%s selfY=%.0f -> '%s' (d=%.0f)%n",
                        cx, cz, headingDeg, selfRoad, selfSegY, best.name, bestD);
            }
            return best.name;
        }
        if (TRACE_DRIVE) {
            System.out.printf("  [cross-backup] center=(%.0f,%.0f) heading=%.0f self=%s selfY=%.0f -> (无候选) jnids=%s%n",
                    cx, cz, headingDeg, selfRoad, selfSegY, jnids);
        }
        // ★ 路口的横穿腿是<b>无名</b>段时，按「共线」去找它真正的名字。
        //   本服实测：z=660 这条东西向的路，x<1 一段是<b>无名</b>的（雨花大道的地面层，
        //   压在 G1 高架下面），x>=1 才叫「雨花大道」—— 同一条路只是分段命名。
        //   共享节点里挑那条「与无名段共线」的段，用它的名字，牌面才写得出「雨花大道」。
        if (jnids != null) {
            for (int nid : jnids) {
                for (RoadNet.Seg s : nodeSegs.getOrDefault(nid, List.of())) {
                    if (!s.name.isEmpty()) continue;
                    String nm = nameOfCollinearSeg(s, selfRoad);
                    if (nm.isEmpty() || isNoise(nm) || isRingName(nm)) continue;
                    RoadNet.Node a = net.node(s.from), b = net.node(s.to);
                    if (a == null || b == null) continue;
                    double segDeg = degBetween(a.x, a.z, b.x, b.z);
                    double rel = Math.abs(((segDeg - headingDeg + 180) % 360 + 360) % 360 - 180);
                    if (Math.abs(rel - 90) > CROSS_PERP_TOL) continue;
                    return nm;
                }
            }
        }
        return "";
    }

    /**
     * 无名段「按共线去找名字」：在路网里找与它<b>同一条直线、同方向</b>的最近有名段，
     * 返回那个路名；找不到返回空串。
     */
    private String nameOfCollinearSeg(RoadNet.Seg s, String selfRoad) {
        RoadNet.Node a = net.node(s.from), b = net.node(s.to);
        if (a == null || b == null) return "";
        double len = Math.hypot(b.x - a.x, b.z - a.z);
        if (len < 1e-6) return "";
        double ux = (b.x - a.x) / len, uz = (b.z - a.z) / len;
        String best = "";
        double bestD = 1e9;
        for (RoadNet.Seg o : net.segs) {
            String nm = o.name;
            if (nm.isEmpty() || isNoise(nm) || isRingName(nm)) continue;
            // ⚠ 高速不能当「路口横穿路」。高速在平面图上经常<b>正压在</b>地面道路上方，
            //   两者共线、而且高架离得更近 —— 实测 (-516,660) 这个地面路口，
            //   G1 首都高速的高架段（z=659）比真正的雨花大道（z=660，但往东 517 格才命名）
            //   近了 500 格，不排除它，菱形就会印成「G1 首都高速」，
            //   而这个地面路口真正该写的是压在它下面的雨花大道。
            if (nm.contains("高速")) continue;
            if (selfRoad != null && !selfRoad.isEmpty() && sameRoad(nm, selfRoad)) continue;
            RoadNet.Node p = net.node(o.from), q = net.node(o.to);
            if (p == null || q == null) continue;
            double ol = Math.hypot(q.x - p.x, q.z - p.z);
            if (ol < 1e-6) continue;
            // 同向 / 反向都算同一条线（|叉积|=0 即平行）
            double cross = (q.x - p.x) / ol * uz - (q.z - p.z) / ol * ux;
            if (Math.abs(cross) > 0.02) continue;
            // 点到直线的距离必须很小，才算真正在同一条线上
            double off = Math.abs((p.x - a.x) * uz - (p.z - a.z) * ux);
            if (off > 6.0) continue;
            double dist = Math.hypot(p.x - a.x, p.z - a.z);
            if (dist < bestD) {
                bestD = dist;
                best = nm;
            }
        }
        return best;
    }

    /**
     * 「路口中心 → 该出口所在节点」的平面距离（取整，方块数）。
     * <p>
     * {@code drive()} 是以出口所在节点为原点累加路段长度的；而牌面语义是
     * 「从<b>这个路口</b>往前开 N 米到下一个交叉口」，起算点必须是路口中心。
     * 多节点路口（一条路在路口被拆成 2~3 个节点）里，那个节点离中心有几米到十几米，
     * 不补这段，牌上的距离会系统性偏小，50m 的「是不是下一个路口」判断也会错。
     */
    private int offsetOf(Exit exit, double cx, double cz) {
        if (exit == null) return 0;
        RoadNet.Node n = net.node(exit.node);
        if (n == null) return 0;
        return (int) Math.round(Math.hypot(n.x - cx, n.z - cz));
    }

    private List<Panel> buildPanels(List<Integer> nids) {
        List<Exit> exits = junctionExits(nids);
        List<Panel> panels = new ArrayList<>();
        // 路口中心（横穿路兜底搜索的圆心 + 判断同层用的高度）
        double cx = 0, cz = 0, cy = 0;
        int cc = 0;
        for (int nid : nids) {
            RoadNet.Node n = net.node(nid);
            if (n != null) {
                cx += n.x;
                cz += n.z;
                cy += n.y;
                cc++;
            }
        }
        if (cc > 0) {
            cx /= cc;
            cz /= cc;
            cy /= cc;
        }
        final double junctionY = cy;
        // ⚠ 门槛从 3 降到 2：丁字口（3 条腿）里只要有一条腿是「辅路/互通」这种噪声段
        //   且穿透不到有名路，那条腿会被 junctionExits 丢掉，剩 2 条腿 → 以前直接返回空，
        //   表现就是「牌子放在路口，怎么都不自动填充」。
        //   2 条腿的路口（主路 + 一条岔路）本身也值得出一块牌，宁可有牌也别空着。
        if (exits.size() < 2) return panels;
        for (Exit e : exits) {
            // 相对方位：<0 左 / >0 右（以「驶出方向」e.deg 为 0°，即沿本路继续走的方向）
            // ⚠ 菱形 = 本路口<b>交汇</b>的那条横穿路 → 必须取<b>侧向</b>出口(|rel|≈90°)。
            //   以前取的是「正对面」(rel≈180°)，而正对面恰恰是<b>本路自己</b>的延续段，
            //   被 sameRoad 清成空字符串 → 菱形变成「当前路名」或干脆空白。
            Exit x = null;
            double bestAbs = 1e9;
            for (Exit o : exits) {
                if (o == e) continue;
                double rel = ((o.deg - e.deg + 180) % 360 + 360) % 360 - 180;
                double d = Math.abs(Math.abs(rel) - 90);
                // 只认「确实在侧向」的出口：偏离 90° 超过容差的（正前/正后方向）都不算横穿路
                if (d > CROSS_PERP_TOL) continue;
                if (d < bestAbs) { bestAbs = d; x = o; }
            }

            // 左右：必须落在 ±45°~±135° 的扇区内才算「左/右」。
            // ⚠ 以前是 `rel < -20` 就算左、`rel > 20` 就算右，没有上限 ——
            //   于是正后方 170° 的路、正前方 30° 的路都会被塞进左右栏，
            //   表现就是「完全不在那个方向的路名出现在左/右」。
            // ⚠ 左右两栏必须<b>沿菱形那条横穿路</b>分两个方向，不能只按「方位接近 ±90」挑出口。
            //   十字路口左转和右转上的是<b>同一条</b>横穿路（就是菱形里写的那条），
            //   左右栏 = 沿它往左/往右各自遇到的第一个交叉。
            //   以前这里不限路名，结果挑了「中心街」「中央北路」这两条腿本身，
            //   于是左栏写成「沿中心街 400m 的中央北路」—— 完全不是那个意思。
            String crossRoad = (x != null) ? x.road : "";
            Exit left = null, right = null;
            double bl = 1e9, br = 1e9;
            for (Exit o : exits) {
                if (o == e) continue;
                if (crossRoad.isEmpty() || !sameRoad(o.road, crossRoad)) continue;
                double rel = ((o.deg - e.deg + 180) % 360 + 360) % 360 - 180;
                if (rel <= -45 && rel >= -135) {
                    double d = Math.abs(rel + 90);
                    if (d < bl) { bl = d; left = o; }
                } else if (rel >= 45 && rel <= 135) {
                    double d = Math.abs(rel - 90);
                    if (d < br) { br = d; right = o; }
                }
            }
            Panel p = new Panel();
            p.heading = dirName(e.deg);
            p.deg = (int) Math.round(e.deg);
            p.current = e.road;
            // 横穿路也不能是本路（同一物理路绕回来）
            p.cross = (x == null || sameRoad(x.road, e.road)) ? "" : x.road;
            // 兜底：路口自身没有可用的横穿出口 → 在 100 格内找「有名 + 大致垂直」的路。
            // ⚠ 必须在 dedupe() 之前完成：dedupe 按「本路 → 横穿 → 前方 → 左 → 右」保序去重，
            //   横穿路名先进 used，左右两栏就<b>不会</b>再印同一个路名。
            if (p.cross.isEmpty()) {
                p.cross = findPerpendicularRoad(cx, cz, e.deg, e.road, e.seg.y, new HashSet<>(nids));
            }
            // 距离统一从<b>路口中心</b>起算（drive() 本身是从出口所在节点起算的，
            // 多节点路口里那个节点离中心有几米，不补这段距离牌面就会偏小）。
            int offE = offsetOf(e, cx, cz);
            int offL = offsetOf(left, cx, cz);
            int offR = offsetOf(right, cx, cz);

            List<Hit> aheadRaw = removeRoad(e.hits, e.road);
            List<Hit> aheadShift = new ArrayList<>(aheadRaw.size());
            for (Hit h : aheadRaw) aheadShift.add(new Hit(h.name, h.dist + offE));
            // ⚠ 先按距离排序、再过滤：阈值语义是「从路口中心起算 50m 内都不是下一个路口」，
            //   顺序不单调时只跳第一条会漏掉后面的近距离条目。
            aheadShift.sort(java.util.Comparator.comparingInt(h -> h.dist));
            p.ahead = filterAhead(aheadShift);
            if (TRACE_DRIVE) {
                StringBuilder raw = new StringBuilder();
                for (Hit h : e.hits) raw.append(h.name).append('/').append(h.dist).append(' ');
                System.out.printf("  [panel %s] deg=%d road=%s node=%d off=%d ahead=[%s] raw=[%s]%n",
                        p.heading, Math.round(e.deg), e.road, e.node, offE,
                        p.ahead.isEmpty() ? "(空)" : p.ahead.get(0).name,
                        raw.toString().trim());
            }
            // 诊断：前方为空时，把 drive() 的原始结果打出来，看清是哪一步吃掉的
            if (p.ahead.isEmpty()) {
                StringBuilder raw = new StringBuilder();
                for (Hit h : e.hits) raw.append(h.name).append('/').append(h.dist).append(' ');
                try {
                    com.hzy.lupai.Lupai.LOG.info(
                            "[lupai] 前方诊断 node={} deg={} road={} off={} raw=[{}]",
                            e.node, Math.round(e.deg), e.road, offE,
                            raw.length() == 0 ? "(drive无结果)" : raw.toString().trim());
                } catch (Throwable ignored) {
                    // 离线跑（无游戏环境）时没有 Logger，忽略
                }
            }
            // ⚠ 必须按距离升序：drive() 是在每个节点收集「该节点周边的路」，
            //   同一路口的多条岔路距离相同、而且不同节点的收集顺序不保证单调，
            //   不排序就会出现「340m 排在 350m 后面」这种明显矛盾。
            p.ahead.sort(java.util.Comparator.comparingInt(h -> h.dist));
            // 左右两栏不能和「直行」或「正对面」重复。
            // 同一条路在路口分叉（直行和右转其实都上中心街）时，之前会把同一个路名
            // 在牌面不同位置各印一次，看起来像"本路的路名跑到左右下个路口去了"。
            String aheadName = p.ahead.isEmpty() ? null : p.ahead.get(0).name;
            // ⚠ 左/右栏写的是「转弯过去那条路本身」，不是「那条路沿线遇到的第一个交叉」。
            //   以前取的是 exitList() 的第一项，于是站在东方红路朝南看，
            //   左转明明是中心街，左栏却写「中央北路 400m」（那是沿中心街 400m 才碰到的路）。
            //   距离沿用该方向的第一个交叉距离，让人知道拐过去多远还有路口。
            // 左/右栏 = 「转弯之后，沿那条路走遇到的第一个交叉路」（含距离）。
            // ⚠ 曾经改成直接写「转弯那条路本身」，结果两栏全空（那条腿的 road 在
            //   dedupe 里被 current/cross 吃掉时就没有名字了），所以保持原语义。
            // 左/右栏：直接从「菱形那条路」的两个方向的出口取，不再经过 left/right 中间变量。
            // 中间变量那条路已经错过三次（会捞到路口其它腿），这里直接按 crossRoad 过滤最稳。
            p.left = new ArrayList<>();
            p.right = new ArrayList<>();
            if (x != null && x.road != null && !x.road.isEmpty() && !sameRoad(x.road, e.road)) {
                for (Exit o : exits) {
                    if (o == e) continue;
                    // ⚠ 左右栏要沿「菱形那条横穿路」的两个方向找交叉。
                    //   但同一条物理路在路口两侧常常换了名字（实测 (886,-610)：
                    //   西边叫「高穗大道」、东边叫「北二环」），只按 sameRoad 筛会把
                    //   整半边路排掉 —— 表现就是「右栏什么都没有」。
                    //   所以再放一条：与菱形那条腿<b>几乎正对</b>（反向共线）的，也认作同一条路。
                    if (!sameRoad(o.road, x.road)) {
                        double relToCross = ((o.deg - x.deg + 180) % 360 + 360) % 360 - 180;
                        if (Math.abs(relToCross) < 145) continue;
                    }
                    double rel = ((o.deg - e.deg + 180) % 360 + 360) % 360 - 180;
                    int oOff = offsetOf(o, cx, cz);
                    if (TRACE_DRIVE) {
                        StringBuilder oh = new StringBuilder();
                        for (Hit hh : exitList(o, e.road, oOff)) oh.append(hh.name).append('/').append(hh.dist).append(' ');
                        System.out.printf("  [L/R] panel=%s deg=%.0f cur=%s cross=%s | side=%s o.deg=%.0f o.road=%s o.node=%d oOff=%d list=[%s]%n",
                                p.heading, e.deg, e.road, x.road,
                                (rel < 0 ? "左" : "右"), o.deg, o.road, o.node, oOff, oh.toString().trim());
                    }
                    if (rel < -40 && rel >= -140 && p.left.isEmpty()) {
                        p.left = exitList(o, e.road, oOff);
                    } else if (rel > 40 && rel <= 140 && p.right.isEmpty()) {
                        p.right = exitList(o, e.road, oOff);
                    }
                }
            }
            // 统一去重：本路 → 菱形（横穿） → 前方 → 左 → 右，同一路名只保留第一次出现。
            // 之前只让左右两栏不比前方/菱形重复，但左栏和右栏之间、栏内多条之间
            // 仍可能印同一个名字（一条路在路口分出一左一右两支时很常见）。
            dedupe(p);
            panels.add(p);
        }
        return panels;
    }

    /**
     * 统一去重：本路 → 菱形（横穿） → 前方 → 左 → 右，同一路名只保留第一次出现。
     * <p>
     * 一条路在路口分出一左一右两支、或者直行与右转其实上同一条路时，
     * 之前会在牌面不同位置各印一次（左栏也中过这个招，不只是右栏）。
     * 按上面的优先级整块牌只留第一次出现的位置。
     */
    private static void dedupe(Panel p) {
        Set<String> used = new HashSet<>();
        markUsed(used, p.current);
        markUsed(used, p.cross);
        p.ahead = keepDistinct(p.ahead, used);
        p.left = keepDistinct(p.left, used);
        p.right = keepDistinct(p.right, used);
    }

    private static void markUsed(Set<String> used, String name) {
        if (name == null || name.isEmpty()) return;
        used.add(roadBase(name));
    }

    private static List<Hit> keepDistinct(List<Hit> hits, Set<String> used) {
        if (hits == null || hits.isEmpty()) return hits;
        List<Hit> out = new ArrayList<>();
        for (Hit h : hits) {
            if (h.name == null || h.name.isEmpty()) continue;
            if (!used.add(roadBase(h.name))) continue;   // 该路名已经出现过
            out.add(h);
        }
        return out;
    }

    /**
     * 某个节点「有效的有名路名集合」。
     * <p>
     * 遇到无名连接段（含「辅路 / 互通 / 高架 / 立交桥」这类 NOISE 名字）会<b>穿透到对端</b>，
     * 把对端那条有名路也算进来。
     * <p>
     * ⚠ 这个算法必须<b>两处共用</b>：路口识别（{@link #findAll} 第一步）和生成牌面前的
     * 复检。之前只有前者穿透、后者直接读 {@code s.name}，于是像
     * 「高穗大道 / 无名 / 高穗大道 / 黄远大道辅路」这种节点会被判成"只有 1 条有名路"，
     * 在生成牌面之前被静默淘汰 —— 表现就是「明明有路口，/lupai junction 却说没有」。
     */
    private Set<String> effectiveNames(int nid) {
        Set<String> names = new HashSet<>();
        for (RoadNet.Seg s : nodeSegs.getOrDefault(nid, List.of())) {
            // ⚠ 「××辅路」是<b>真实的一条路</b>，只是牌面显示时会把「辅路」二字剥掉。
            //   在统计「这个节点交汇了几条路」时必须算上它，否则「新雨路 × 西二环辅路」
            //   这种地面路口会被判成"只有 1 条路"而<b>整个消失</b>。
            //   实测 (-1636,318)：新雨路(y=74) × 西二环辅路(y=74) 共享节点 928，
            //   因为辅路被当噪声，这个地面路口根本进不了 findAll 的候选表 ⇒
            //   牌子只能落到 25 格外的<b>高架环岛</b> (-1640,319) y=92 上，
            //   于是本路名印成了高架层的「西二环」，菱形和左右栏也只能按高架层算。
            if (!isNoise(s.name) || isAux(s.name)) {
                names.add(s.name);
                continue;
            }
            int far = s.other(nid);
            for (RoadNet.Seg s3 : nodeSegs.getOrDefault(far, List.of())) {
                if (s3.id == s.id) continue;
                if (!isNoise(s3.name) || isAux(s3.name)) names.add(s3.name);
            }
        }
        return names;
    }

    /** 推算全部路口 */
    public List<Junction> findAll() {
        // 1) 找出路口节点（关联 2 个以上不同有名道路）
        List<Integer> inter = new ArrayList<>();
        for (Integer nid : nodeSegs.keySet()) {
            if (effectiveNames(nid).size() >= 2) inter.add(nid);
        }

        // 2) 并查集聚类
        Map<Integer, Integer> parent = new HashMap<>();
        for (int i : inter) parent.put(i, i);
        for (int i = 0; i < inter.size(); i++) {
            RoadNet.Node a = net.node(inter.get(i));
            if (a == null) continue;
            for (int j = i + 1; j < inter.size(); j++) {
                RoadNet.Node b = net.node(inter.get(j));
                if (b == null) continue;
                // ⚠⚠⚠ <b>不再用 y 判断是不是同一个路口。</b>
                //   路网的 y 是 MTR 的路径层、完全没有参考价值：
                //   同一条东西向大道，西段「高穗大道」标 y=137、东段「北二环」标 y=96（差 41 格），
                //   实际都在地面、就是同一条路。用 y 当门槛会把它们拆成两个路口，
                //   地面那个组于是缺了往西的腿 —— 朝西的牌子匹配不到「西」面板。
                //
                //   现在：<b>只看平面距离</b>；能探到沥青时再用沥青层做二次校验
                //   （真正的高架压在正上方、沥青层差几十格，那时候才分开）。
                //   探不到沥青（路网加载时区块多半没加载）就只按距离合并 ——
                //   宁可合并得宽一点，也不要因为一个错的 y 把同一个路口劈成两半。
                {
                    double dx = a.x - b.x, dz = a.z - b.z;
                    double d2 = dx * dx + dz * dz;
                    if (d2 <= JUNCTION_MERGE_DIST * JUNCTION_MERGE_DIST) {
                        boolean sameLevel = true;
                        if (surfaceProbe != null) {
                            double ya = surfaceProbe.groundY((int) Math.round(a.x), (int) Math.round(a.z), a.y, 4);
                            double yb = surfaceProbe.groundY((int) Math.round(b.x), (int) Math.round(b.z), b.y, 4);
                            if (!Double.isNaN(ya) && !Double.isNaN(yb) && Math.abs(ya - yb) > 5) {
                                sameLevel = false;      // 真的不是同一层（高架压地面）
                            }
                        }
                        if (sameLevel) union(parent, inter.get(i), inter.get(j));
                    }
                }
            }
        }

        Map<Integer, List<Integer>> groups = new LinkedHashMap<>();
        for (int nid : inter) {
            groups.computeIfAbsent(find(parent, nid), k -> new ArrayList<>()).add(nid);
        }

        // 3) 每个组生成牌
        List<Junction> out = new ArrayList<>();
        for (List<Integer> nids : groups.values()) {
            // ⚠ 这里必须和路口识别用同一套口径（effectiveNames，会穿透无名段）。
            //   之前这里直接读 s.name，遇到「高穗大道 / 无名 / 黄远大道辅路」这种节点
            //   只数出 1 条有名路 → 静默 continue → 整个路口一块牌都不出，
            //   而且连 EMPTY_GROUPS 都不记录，查起来就像"数据里没有这个路口"。
            Map<String, Integer> cnt = new LinkedHashMap<>();
            for (int nid : nids) {
                for (String nm : effectiveNames(nid)) cnt.merge(nm, 1, Integer::sum);
            }
            List<String> names = new ArrayList<>(cnt.keySet());
            if (names.size() < 2) continue;
            List<Panel> panels = buildPanels(nids);
            // 诊断：这个候选路口组生成不出牌面时，把它的坐标和规模记下来。
            // /lupai junction 会把它们也列出来 —— 否则「明明有路口却查不到」
            // 看起来就像数据里根本没有这个路口。
            if (panels.isEmpty()) {
                long ex = 0, ez = 0;
                int en = 0;
                for (int nid : nids) {
                    RoadNet.Node nd = net.node(nid);
                    if (nd == null) continue;
                    ex += (long) nd.x;
                    ez += (long) nd.z;
                    en++;
                }
                if (en > 0) {
                    EMPTY_GROUPS.add(new int[]{(int) (ex / en), (int) (ez / en), nids.size(), names.size()});
                }
                continue;
            }
            long sx = 0, sz = 0;
            double sy = 0;
            int n = 0;
            for (int nid : nids) {
                RoadNet.Node nd = net.node(nid);
                if (nd == null) continue;
                sx += (long) nd.x;
                sz += (long) nd.z;
                sy += nd.y;
                n++;
            }
            if (n == 0) continue;
            Junction j = new Junction();
            j.names.addAll(names);
            j.x = (int) (sx / n);
            j.z = (int) (sz / n);
            j.y = sy / n;
            j.rawY = j.y;
            // ★ 用<b>真实沥青层</b>重算路口高度。
            //   路网的 node.y 是 MTR 的路径层，不是世界高度 —— 实测 (-516,98)（解放西路 × 机场大道）
            //   路网给的平均是 134（那是头顶<b>地铁高架</b>的 y），而地面沥青只有 65。
            //   牌子的层判据改成沥青之后，这两边差 69 格，路口永远匹配不上，牌面只能空着。
            //   所以路口自己的高度也必须到世界里探。
            if (surfaceProbe != null) {
                double ay = probeJunctionY(nids, j.y);
                if (!Double.isNaN(ay)) j.y = ay;
            }
            j.nodes.addAll(nids);
            j.panels.addAll(panels);
            out.add(j);
        }
        out.sort((a, b) -> {
            int c = Integer.compare(b.panels.size(), a.panels.size());
            return c != 0 ? c : a.names.get(0).compareTo(b.names.get(0));
        });
        return out;
    }

    /**
     * 探这个路口<b>真实</b>的路面高度：取各条腿中点探到的沥青层的中位数。
     * <p>
     * 用中位数而不是平均：立交处个别腿会压在桥下/隧道上，探到另一层，
     * 平均值会被拽走，中位数不会。
     *
     * @return 探不到返回 {@link Double#NaN}（调用方保持路网 y）
     */
    private double probeJunctionY(List<Integer> nids, double refY) {
        // ⚠⚠ <b>采样点必须选在「路口本地」。</b>
        //   以前用的是「每条段的中点」，而这个方法是在 findAll() 里<b>一次性跑完整张路网</b>的 ——
        //   那时服务端只有玩家周围几十个 chunk 处于已加载状态，而本服 100~900 格的长段很常见，
        //   段中点几乎必然落在未加载区块里 → levels() 返回 null → NaN →
        //   调用处 `if (!Double.isNaN(ay)) j.y = ay;` 静默保留路网 y（比如 130）。
        //   于是「牌子探到沥青 65、路口还是 130」→ 筛空 → 牌面和改之前一模一样。
        //   改成路口中心 + 各节点坐标：它们就在路口本地，加载概率高得多。
        List<Double> got = new ArrayList<>();

        int sx = 0, sz = 0, n = 0;
        for (int nid : nids) {
            RoadNet.Node nd = net.node(nid);
            if (nd == null) continue;
            sx += nd.x;
            sz += nd.z;
            n++;
        }
        if (n > 0) {
            double y = surfaceProbe.groundY(sx / n, sz / n, refY, 4);
            if (!Double.isNaN(y)) got.add(y);
        }
        // 中心没探到时再逐个节点试（中心可能正好压在隔离带/人行道上）
        if (got.isEmpty()) {
            for (int nid : nids) {
                RoadNet.Node nd = net.node(nid);
                if (nd == null) continue;
                double y = surfaceProbe.groundY((int) Math.round(nd.x), (int) Math.round(nd.z), refY, 4);
                if (!Double.isNaN(y)) got.add(y);
            }
        }
        if (got.isEmpty()) return Double.NaN;
        got.sort(Double::compareTo);
        return got.get(got.size() / 2);
    }

    private static int find(Map<Integer, Integer> p, int a) {        while (p.get(a) != a) {
            p.put(a, p.get(p.get(a)));
            a = p.get(a);
        }
        return a;
    }

    private static void union(Map<Integer, Integer> p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p.put(ra, rb);
    }
}
