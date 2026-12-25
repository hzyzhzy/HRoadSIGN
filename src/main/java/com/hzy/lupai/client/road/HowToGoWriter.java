package com.hzy.lupai.client.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.road.RoadData.Segment;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadObjDeformer;
import net.minecraft.core.BlockPos;
import net.minecraftforge.fml.ModList;

import java.util.*;

/** 只处理本机施工回执；共建扩展自行检测本地编辑并同步。 */
final class HowToGoWriter {
    private static final String PKG = "bili.dongsz.howtogo.road.";
    private record Edge(BlockPos a, BlockPos b) {}
    private record Owned(int id, int from, int to, List<BlockPos> points) {}
    private final Map<Edge, Owned> edges = new HashMap<>();
    private final Map<Integer, BlockPos> created = new HashMap<>();
    private static final Map<Object, HowToGoWriter> SESSIONS = new WeakHashMap<>();

    static void accept(Snapshot before, Snapshot after, String action) {
        boolean author = switch (action) {
            case "connect", "edit", "undo", "remove", "build" -> true;
            default -> false;
        };
        if (!author && SESSIONS.isEmpty() || !ModList.get().isLoaded("howtogo")) return;
        try {
            Class<?> store = Class.forName("bili.dongsz.howtogo.client.RoadStore");
            Object network = store.getMethod("get").invoke(null);
            if (network == null) return;
            var writer = SESSIONS.computeIfAbsent(network, k -> new HowToGoWriter());
            if (writer.update(network, before, after, author)) {
                store.getMethod("markDirty").invoke(null);
                Lupai.LOG.info("[road] 已更新 HowToGo 道路几何，版本 {}", after.version());
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Lupai.LOG.warn("[road] HowToGo 写入失败，世界道路已保留", e);
        }
    }

    private static Map<Edge, Segment> paved(Snapshot snapshot) {
        var roads = new LinkedHashMap<Edge, Segment>();
        for (var s : snapshot.segments()) if (!s.template().isEmpty()) roads.put(new Edge(s.a(), s.b()), s);
        return roads;
    }

    boolean update(Object network, Snapshot before, Snapshot after, boolean author) throws ReflectiveOperationException {
        var old = paved(before);
        var now = paved(after);
        var add = new ArrayList<Segment>();
        if (author) now.forEach((key, s) -> { if (!s.equals(old.get(key))) add.add(s); });
        if (add.isEmpty() && edges.keySet().stream().allMatch(now::containsKey)) return false;
        Object draft = call(network, "deepCopy");
        var owned = new HashMap<>(edges);
        var nodes = new HashMap<>(created);
        boolean changed = false;
        for (var key : edges.keySet()) {
            if (now.containsKey(key)) continue;
            Owned record = owned.remove(key);
            Object s = draft.getClass().getMethod("segment", int.class).invoke(draft, record.id);
            if (s == null || number(s, "fromNode") != record.from || number(s, "toNode") != record.to
                    || call(s, "name") != null || !call(s, "roadClass").toString().equals("ROAD")
                    || !call(s, "direction").toString().equals("TWO_WAY") || number(s, "layer") != 0
                    || !vertices(s).equals(record.points)) continue;
            draft.getClass().getMethod("removeSegment", int.class).invoke(draft, record.id);
            changed = true;
            for (int id : new int[]{record.from, record.to}) {
                if (!nodes.containsKey(id) || used(draft, id)) continue;
                Object n = draft.getClass().getMethod("node", int.class).invoke(draft, id);
                if (n != null && call(n, "name") == null && call(n, "type").toString().equals("ENDPOINT")
                        && pos(n).equals(nodes.get(id))) draft.getClass().getMethod("removeNode", int.class).invoke(draft, id);
                nodes.remove(id);
            }
        }
        for (var road : add) {
            Edge key = new Edge(road.a(), road.b());
            if (owned.containsKey(key)) continue;
            int from = find(draft, key.a), to = find(draft, key.b);
            if (from >= 0 && to >= 0 && exists(draft, from, to)) continue;
            if (from < 0) from = create(draft, key.a, nodes);
            if (to < 0) to = create(draft, key.b, nodes);
            var curve = RoadObjDeformer.curve(road);
            int count = Math.max(1, Math.min(512, (int) Math.ceil(curve.length() / 3)));
            Class<?> type = Class.forName(PKG + "RoadClass");
            Object s = draft.getClass().getMethod("newSegment", type, int.class, int.class)
                    .invoke(draft, type.getField("ROAD").get(null), (int) Math.round(curve.point(.5, 0).y), count + 1);
            var vertex = s.getClass().getMethod("addVertex", int.class, int.class);
            BlockPos last = null;
            for (int i = 0; i <= count; i++) {
                var v = curve.point((double) i / count, 0);
                BlockPos p = BlockPos.containing(v.x, 0, v.z);
                if (!p.equals(last)) vertex.invoke(s, p.getX(), p.getZ());
                last = p;
            }
            s.getClass().getMethod("setFromNode", int.class).invoke(s, from);
            s.getClass().getMethod("setToNode", int.class).invoke(s, to);
            draft.getClass().getMethod("addSegment", s.getClass()).invoke(draft, s);
            owned.put(key, new Owned(number(s, "id"), from, to, vertices(s)));
            changed = true;
        }
        if (changed) network.getClass().getMethod("replaceWith", network.getClass()).invoke(network, draft);
        edges.clear(); edges.putAll(owned);
        created.clear(); created.putAll(nodes);
        return changed;
    }

    private static int create(Object draft, BlockPos p, Map<Integer, BlockPos> nodes) throws ReflectiveOperationException {
        var type = Class.forName(PKG + "RoadNode$Type");
        var n = draft.getClass().getMethod("addNode", int.class, int.class, int.class, type, String.class)
                .invoke(draft, p.getX(), p.getY(), p.getZ(), type.getField("ENDPOINT").get(null), null);
        int id = number(n, "id"); nodes.put(id, p); return id;
    }
    private static int find(Object network, BlockPos p) throws ReflectiveOperationException {
        for (Object n : (Collection<?>) call(network, "nodes"))
            if (pos(n).equals(p) && !call(n, "type").toString().equals("POI")) return number(n, "id");
        return -1;
    }
    private static boolean exists(Object network, int a, int b) throws ReflectiveOperationException {
        for (Object s : (Collection<?>) call(network, "segments")) {
            int x = number(s, "fromNode"), z = number(s, "toNode");
            if (x == a && z == b || x == b && z == a) return true;
        }
        return false;
    }
    private static boolean used(Object network, int id) throws ReflectiveOperationException {
        for (Object s : (Collection<?>) call(network, "segments"))
            if (number(s, "fromNode") == id || number(s, "toNode") == id) return true;
        return false;
    }
    private static List<BlockPos> vertices(Object s) throws ReflectiveOperationException {
        var x = s.getClass().getMethod("x", int.class); var z = s.getClass().getMethod("z", int.class);
        List<BlockPos> points = new ArrayList<>();
        for (int i = 0, n = number(s, "vertexCount"); i < n; i++)
            points.add(new BlockPos((int) x.invoke(s, i), 0, (int) z.invoke(s, i)));
        return points;
    }
    private static BlockPos pos(Object node) throws ReflectiveOperationException {
        return new BlockPos(number(node, "x"), number(node, "y"), number(node, "z"));
    }
    private static int number(Object o, String name) throws ReflectiveOperationException { return (int) call(o, name); }
    private static Object call(Object o, String name) throws ReflectiveOperationException { return o.getClass().getMethod(name).invoke(o); }
}
