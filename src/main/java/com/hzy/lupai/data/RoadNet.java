package com.hzy.lupai.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * howtogo 路网数据（config/howtogo/&lt;服务器&gt;/minecraft_overworld.json）。
 * <p>
 * 结构：
 * <pre>
 * { "version": 1,
 *   "nodes":    [ {id, x, y, z, type, placeKind}, ... ],
 *   "segments": [ {id, roadClass, from, to, direction, oneWay, y, layer, name, xs[], zs[]}, ... ] }
 * </pre>
 * 坐标是方块坐标（y 为高度）。
 */
public final class RoadNet {

    /** 判定「同一层」的高度容差（格）：高架 / 地面 / 地下道分属不同层，层间差 6 格以上 */
    public static final double LEVEL_TOL = 5.0;
    /** 两条候选路段的距离差在这个范围内，视为「同一梯队」，此时按层优先而不是按距离 */
    public static final double LEVEL_TIE_DIST = 15.0;

    public static final class Node {
        public final int id;
        public final double x, y, z;
        public final String type;

        Node(int id, double x, double y, double z, String type) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
            this.type = type;
        }
    }

    public static final class Seg {
        public final int id;
        public final int from, to;
        public final String name;
        public final boolean oneWay;
        public final double y;

        Seg(int id, int from, int to, String name, boolean oneWay, double y) {
            this.id = id;
            this.from = from;
            this.to = to;
            this.name = name == null ? "" : name;
            this.oneWay = oneWay;
            this.y = y;
        }

        public int other(int n) {
            return from == n ? to : from;
        }
    }

    public final List<Node> nodes;
    public final List<Seg> segs;
    private final Map<Integer, Node> byId = new HashMap<>();
    /** 节点 -> 关联路段 */
    private final Map<Integer, List<Seg>> nodeSegs = new HashMap<>();

    private RoadNet(List<Node> nodes, List<Seg> segs) {
        this.nodes = Collections.unmodifiableList(nodes);
        this.segs = Collections.unmodifiableList(segs);
        for (Node n : nodes) byId.put(n.id, n);
        for (Seg s : segs) {
            nodeSegs.computeIfAbsent(s.from, k -> new ArrayList<>()).add(s);
            nodeSegs.computeIfAbsent(s.to, k -> new ArrayList<>()).add(s);
        }
    }

    /** 给离线测试用：直接拿节点/路段表造一个路网（不经过 JSON） */
    static RoadNet of(List<Node> nodes, List<Seg> segs) {
        return new RoadNet(nodes, segs);
    }
    public Node node(int id) {
        return byId.get(id);
    }

    public List<Seg> segsAt(int nodeId) {
        List<Seg> l = nodeSegs.get(nodeId);
        return l == null ? List.of() : l;
    }

    // ------------------------------------------------------------------ 载入

    public static RoadNet parse(Reader r) {
        JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
        List<Node> nodes = new ArrayList<>();
        for (JsonElement e : root.getAsJsonArray("nodes")) {
            JsonObject o = e.getAsJsonObject();
            nodes.add(new Node(
                    o.get("id").getAsInt(),
                    o.get("x").getAsDouble(),
                    o.get("y").getAsDouble(),
                    o.get("z").getAsDouble(),
                    o.has("type") ? o.get("type").getAsString() : ""));
        }
        List<Seg> segs = new ArrayList<>();
        for (JsonElement e : root.getAsJsonArray("segments")) {
            JsonObject o = e.getAsJsonObject();
            segs.add(new Seg(
                    o.get("id").getAsInt(),
                    o.get("from").getAsInt(),
                    o.get("to").getAsInt(),
                    o.has("name") && !o.get("name").isJsonNull() ? o.get("name").getAsString() : "",
                    o.has("oneWay") && o.get("oneWay").getAsBoolean(),
                    o.has("y") ? o.get("y").getAsDouble() : 0));
        }
        return new RoadNet(nodes, segs);
    }

    public static RoadNet load(Path json) throws IOException {
        try (Reader r = Files.newBufferedReader(json, StandardCharsets.UTF_8)) {
            return parse(r);
        }
    }

    // ------------------------------------------------------------- 空间索引

    /**
     * 在水平面内找到距离 (x,z) 最近、且水平距离不超过 maxDist 的有名路段。
     * 用点到线段距离，O(段数)；段数约 1000，够用。
     */
    public Seg nearestNamedSeg(double x, double z, double maxDist, RoadNet net) {
        return nearestNamedSeg(x, z, maxDist, net, 0);
    }

    /**
     * 取最近的有名路段，可按走向过滤。
     *
     * @param wantAxis 0 = 不限；1 = 只要<b>南北向</b>；2 = 只要<b>东西向</b>
     *                 <p>
     *                 给路名牌用的：南北向的牌子只该写南北向那条路的名字，
     *                 否则在丁字路口容易把横穿那条路的名字抓上来。
     */
    public Seg nearestNamedSeg(double x, double z, double maxDist, RoadNet net, int wantAxis) {
        Seg best = null;
        double bestD = maxDist;
        for (Seg s : segs) {
            if (s.name.isEmpty()) continue;
            Node a = node(s.from), b = node(s.to);
            if (a == null || b == null) continue;
            if (wantAxis != 0) {
                boolean ns = Math.abs(b.z - a.z) >= Math.abs(b.x - a.x);
                if ((wantAxis == 1) != ns) continue;
            }
            double d = distToSeg(x, z, a.x, a.z, b.x, b.z);
            if (d >= maxDist) continue;
            if (best == null) {
                best = s; bestD = d;
                continue;
            }
            // ⚠ 只在<b>距离相近</b>时才按层优先，不能无条件压距离：
            //   实测「G1 首都高速 y=137 距 92 格 / 雨花大道 y=89 距 93 格」这种要选地面（层低、距离几乎一样）；
            //   但如果每次都比层，就会把「旁边 8 格的御坂路」换成「20 格外更低层的别的路」——
            //   路名直接跳走，连路名牌的彩蛋（靠路名匹配）都会失效。
            //   规则：差距在 LEVEL_TIE_DIST 以内视为同一梯队 → 比层；否则仍然比距离。
            if (Math.abs(d - bestD) <= LEVEL_TIE_DIST) {
                if (s.y < best.y - LEVEL_TOL) {
                    best = s; bestD = d;
                    continue;
                }
                if (s.y > best.y + LEVEL_TOL) continue;
            }
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    /** 点到线段（xz 平面）的距离 */
    public static double distToSeg(double px, double pz, double ax, double az, double bx, double bz) {
        double vx = bx - ax, vz = bz - az;
        double wx = px - ax, wz = pz - az;
        double len2 = vx * vx + vz * vz;
        double t = len2 <= 1e-9 ? 0 : (wx * vx + wz * vz) / len2;
        t = Math.max(0, Math.min(1, t));
        double dx = px - (ax + t * vx), dz = pz - (az + t * vz);
        return Math.sqrt(dx * dx + dz * dz);
    }
}
