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

    public static final class Junction {
        public final List<String> names = new ArrayList<>();
        public int x, z;
        public final List<Integer> nodes = new ArrayList<>();
        public final List<Panel> panels = new ArrayList<>();
    }

    private final RoadNet net;
    private final Map<Integer, List<RoadNet.Seg>> nodeSegs = new HashMap<>();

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
        String ba = roadBase(a), bb = roadBase(b);
        return !ba.isEmpty() && ba.equals(bb);
    }

    /** 去掉方位词与道路后缀，得到「主体名」用于判断同一条路 */
    private static String roadBase(String n) {
        String s = n.replace("东", "").replace("西", "").replace("南", "").replace("北", "")
                .replace("中", "").replace("辅路", "").replace("辅道", "");
        for (String suf : new String[]{"大道", "大街", "公路", "道路", "路", "街", "道", "桥", "巷", "胡同"}) {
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
    private static List<Hit> exitList(Exit e, String road) {
        List<Hit> h = removeRoad(e.hits, road);
        // ⚠ 和「前方」用同一套阈值：距离 < MIN_AHEAD_DIST 的是本路口的内部短段/本路分段，
        //   不能算成「左转/右转后的第一个路口」。之前只过滤了前方，左右两栏会把
        //   10 米外那条同名短段印上去。
        List<Hit> near = new ArrayList<>(h.size());
        for (Hit hit : h) {
            if (hit.dist < MIN_AHEAD_DIST) continue;
            near.add(hit);
        }
        if (!near.isEmpty()) return near;
        if (e.road == null || e.road.isEmpty() || sameRoad(e.road, road)) return new ArrayList<>();
        List<Hit> one = new ArrayList<>();
        one.add(new Hit(e.road, 0));
        return one;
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
        List<Hit> hits = new ArrayList<>();
        Set<Integer> visited = new HashSet<>();
        visited.add(seg.id);

        RoadNet.Node prev = net.node(startNode);
        int node = seg.other(startNode);
        RoadNet.Node nd = net.node(node);
        if (prev == null || nd == null) return hits;
        double vx = nd.x - prev.x, vz = nd.z - prev.z;
        double cum = Math.hypot(vx, vz);

        for (int step = 0; step < limit; step++) {
            // 本节点周边交叉路
            for (RoadNet.Seg s2 : nodeSegs.getOrDefault(node, List.of())) {
                if (visited.contains(s2.id)) continue;
                String n2 = s2.name;
                if (!n2.isEmpty() && !n2.equals(cur) && !sameRoad(n2, exclude) && !isNoise(n2)) {
                    boolean dup = false;
                    for (Hit h : hits) if (h.name.equals(n2)) { dup = true; break; }
                    if (!dup) hits.add(new Hit(n2, (int) Math.round(cum)));
                } else if (n2.isEmpty()) {
                    // 无名连接段：看它的对端
                    int far = s2.other(node);
                    RoadNet.Node fn = net.node(far);
                    RoadNet.Node nn = net.node(node);
                    if (fn == null || nn == null) continue;
                    double d2 = Math.hypot(fn.x - nn.x, fn.z - nn.z);
                    for (RoadNet.Seg s3 : nodeSegs.getOrDefault(far, List.of())) {
                        String n3 = s3.name;
                        if (n3.isEmpty() || n3.equals(cur) || isNoise(n3)) continue;
                        boolean dup = false;
                        for (Hit h : hits) if (h.name.equals(n3)) { dup = true; break; }
                        if (!dup) hits.add(new Hit(n3, (int) Math.round(cum + d2)));
                    }
                }
            }
            // 选下一条往前走的路：同名/无名优先，其次最直。
            // ⚠ 以前只允许同名/无名段，走到路名变化处就停 -> 底部白条只能凑出 1 个
            // 「下下一个路口」。现在允许跨路名继续（dot > 0.3 视为往前），
            // 这样能一直收到下下下个路口，底部白条才是两条。
            RoadNet.Seg best = null;
            double bestScore = -2;
            RoadNet.Node cn = net.node(node);
            if (cn == null) break;
            double vn = Math.hypot(vx, vz);
            if (vn < 1e-9) break;
            for (RoadNet.Seg s2 : nodeSegs.getOrDefault(node, List.of())) {
                if (visited.contains(s2.id)) continue;
                int far = s2.other(node);
                RoadNet.Node fn = net.node(far);
                if (fn == null) continue;
                double dx = fn.x - cn.x, dz = fn.z - cn.z;
                double dn = Math.hypot(dx, dz);
                if (dn < 1e-9) continue;
                double dot = (dx * vx + dz * vz) / (dn * vn);
                if (dot <= 0.3) continue;
                boolean contin = s2.name.isEmpty() || s2.name.equals(cur);
                double score = dot + (contin ? 1.0 : 0.0);
                if (score > bestScore) {
                    bestScore = score;
                    best = s2;
                }
            }
            if (best == null) break;
            if (!best.name.isEmpty()) cur = best.name;
            visited.add(best.id);
            int far = best.other(node);
            RoadNet.Node fn = net.node(far);
            if (fn == null) break;
            vx = fn.x - cn.x;
            vz = fn.z - cn.z;
            cum += Math.hypot(vx, vz);
            node = far;
        }
        return hits.size() > 6 ? hits.subList(0, 6) : hits;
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
                if (isNoise(s.name)) {
                    // 无名连接段（路口内部拿空名字接出去的那种）：穿透到对端，
                    // 用对端那条有名段代表这个出口。以前这里直接 continue，
                    // 整条腿就被吞掉了 —— 表现是「这个路口一块牌都不出」。
                    RoadNet.Seg hop = null;
                    for (RoadNet.Seg s3 : nodeSegs.getOrDefault(far, List.of())) {
                        if (s3.id == s.id) continue;
                        if (idSet.contains(s3.other(far))) continue;
                        if (!isNoise(s3.name)) { hop = s3; break; }
                    }
                    if (hop == null) continue;
                    use = hop;
                    farNode = net.node(hop.other(far));
                    if (farNode == null) continue;
                }
                done.add(s.id);
                Exit e = new Exit();
                e.node = nid;
                e.seg = use;
                // 方向：路口中心 → 这条路（穿透后）的远端
                e.deg = degBetween(n.x, n.z, farNode.x, farNode.z);
                e.road = use.name;
                e.hits = drive(nid, use, 120, use.name);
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
     * 过滤「前方」的交叉路：
     * 第一个条目距离 &lt; {@link #MIN_AHEAD_DIST} 时视为本路的延续段命名（同一物理道路的下一段），
     * 跳过它直接显示下一个真正的交叉路口。
     * <p>
     * 如果跳完之后一个都不剩（说明本路沿伸出去 50m 内没有别的交叉口），
     * 那就不显示太近的那条，宁可空着也不误导。
     */
    private static List<Hit> filterAhead(List<Hit> hits) {
        List<Hit> out = new ArrayList<>();
        for (Hit h : hits) {
            if (out.isEmpty() && h.dist < MIN_AHEAD_DIST) {
                continue;   // 太近 → 是本路的下一段命名，不是交叉口
            }
            out.add(h);
        }
        return out;
    }

    private List<Panel> buildPanels(List<Integer> nids) {
        List<Exit> exits = junctionExits(nids);
        List<Panel> panels = new ArrayList<>();
        if (exits.size() < 3) return panels;
        for (Exit e : exits) {
            // 相对方位：<0 左 / >0 右
            List<Exit> cross = new ArrayList<>();
            for (Exit o : exits) {
                double rel = ((o.deg - e.deg + 180) % 360 + 360) % 360 - 180;
                if (Math.abs(rel) > 55) cross.add(o);
            }
            if (cross.isEmpty()) continue;
            Exit x = null;
            double bestAbs = 1e9;
            for (Exit o : cross) {
                double rel = ((o.deg - e.deg + 180) % 360 + 360) % 360 - 180;
                double d = Math.abs(Math.abs(rel) - 90);
                if (d < bestAbs) { bestAbs = d; x = o; }
            }
            if (x == null) continue;

            Exit left = null, right = null;
            double bl = 1e9, br = 1e9;
            for (Exit o : exits) {
                double rel = ((o.deg - e.deg + 180) % 360 + 360) % 360 - 180;
                if (rel < -20) {
                    double d = Math.abs(rel + 90);
                    if (d < bl) { bl = d; left = o; }
                } else if (rel > 20) {
                    double d = Math.abs(rel - 90);
                    if (d < br) { br = d; right = o; }
                }
            }
            Panel p = new Panel();
            p.heading = dirName(e.deg);
            p.deg = (int) Math.round(e.deg);
            p.current = e.road;
            // 横穿路也不能是本路（同一物理路绕回来）
            p.cross = sameRoad(x.road, e.road) ? "" : x.road;
            p.ahead = filterAhead(removeRoad(e.hits, e.road));
            p.left = left != null ? exitList(left, e.road) : new ArrayList<>();
            p.right = right != null ? exitList(right, e.road) : new ArrayList<>();
            panels.add(p);
        }
        return panels;
    }

    // ------------------------------------------------------------------ 入口

    /** 推算全部路口 */
    public List<Junction> findAll() {
        // 1) 找出路口节点（关联 2 个以上不同有名道路）
        List<Integer> inter = new ArrayList<>();
        for (Map.Entry<Integer, List<RoadNet.Seg>> en : nodeSegs.entrySet()) {
            Set<String> names = new HashSet<>();
            for (RoadNet.Seg s : en.getValue()) {
                if (!isNoise(s.name)) { names.add(s.name); continue; }
                // 无名连接段：看它对端连着哪条有名路，把那条也算进来。
                // 不穿透的话，「主路 + 一条无名短段接出去的路」这种丁字口会被判成
                // 「只有一条有名路」，整个路口一块牌都不出。
                int far = s.other(en.getKey());
                for (RoadNet.Seg s3 : nodeSegs.getOrDefault(far, List.of())) {
                    if (s3.id != s.id && !isNoise(s3.name)) names.add(s3.name);
                }
            }
            if (names.size() >= 2) inter.add(en.getKey());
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
                if (Math.abs(a.y - b.y) <= 14) {
                    double dx = a.x - b.x, dz = a.z - b.z;
                    if (dx * dx + dz * dz <= 95.0 * 95.0) {
                        union(parent, inter.get(i), inter.get(j));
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
            Map<String, Integer> cnt = new LinkedHashMap<>();
            for (int nid : nids) {
                for (RoadNet.Seg s : nodeSegs.getOrDefault(nid, List.of())) {
                    if (!isNoise(s.name)) cnt.merge(s.name, 1, Integer::sum);
                }
            }
            List<String> names = new ArrayList<>(cnt.keySet());
            if (names.size() < 2) continue;
            List<Panel> panels = buildPanels(nids);
            if (panels.isEmpty()) continue;
            long sx = 0, sz = 0;
            int n = 0;
            for (int nid : nids) {
                RoadNet.Node nd = net.node(nid);
                if (nd == null) continue;
                sx += (long) nd.x;
                sz += (long) nd.z;
                n++;
            }
            if (n == 0) continue;
            Junction j = new Junction();
            j.names.addAll(names);
            j.x = (int) (sx / n);
            j.z = (int) (sz / n);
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

    private static int find(Map<Integer, Integer> p, int a) {
        while (p.get(a) != a) {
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
