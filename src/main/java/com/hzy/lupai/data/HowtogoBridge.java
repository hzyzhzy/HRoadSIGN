package com.hzy.lupai.data;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * howtogo / howtogo-connect（问道互联）内存路网桥 —— 只读、纯反射、可选。
 * <p>
 * 背景：howtogo 在「共建模式」下不再把路网写回 {@code config/howtogo/.../minecraft_overworld.json}，
 * 而是由 howtogo-connect 做服务器权威同步：
 * <ul>
 *   <li><b>服务端</b>：{@code io.github.moshushimjs.htgconnect.server.ServerRoads.LIVE}
 *       （按维度 id 存 {@code bili.dongsz.howtogo.road.RoadNetwork}）</li>
 *   <li><b>客户端</b>：{@code bili.dongsz.howtogo.client.RoadStore.get()}
 *       （htg 的 {@code ClientCoBuild.onDelta} 直接把服务器增量写进这份内存路网）</li>
 * </ul>
 * 所以 lupai 只读文件永远看不到共建后的新数据；这里把内存路网转换成 lupai 内部用的
 * {@link RoadNet}（与 {@code RoadNet.parse(json)} 完全同一组字段：节点 id/x/y/z、
 * 路段 id/from/to/name/oneWay/y），再交给 {@code SignContent} 走原来的
 * JunctionFinder / PENDING_RELOAD / dataRev 重算链路。
 * <p>
 * <b>兼容性</b>：howtogo 与 howtogo-connect 都不是编译期依赖，类缺失 / 字段缺失 / 调用异常
 * 一律返回 null，由 {@code SignContent} 回退到原来的文件数据源。
 * <p>
 * <b>变更检测</b>：{@code RoadNetwork.revision()} 在 htg 的客户端增量路径（ClientCoBuild.onDelta）
 * 里<b>不会</b>被递增（它只调 RoadStore.markDirty），所以不能只靠 revision；
 * 这里每次对节点/路段实际用到的字段算一个与顺序无关的内容哈希（FNV-1a，按元素求和），
 * 作为「指纹」的一部分。内容不变时返回缓存的同一个 Snapshot（不重复构造 RoadNet）。
 */
public final class HowtogoBridge {

    private HowtogoBridge() {
    }

    /** 内存快照：net 可直接喂给 JunctionFinder；fingerprint 进 SignContent.loadedFp。 */
    public static final class Snapshot {
        public final RoadNet net;
        public final String fingerprint;
        public final String source;

        Snapshot(RoadNet net, String fingerprint, String source) {
            this.net = net;
            this.fingerprint = fingerprint;
            this.source = source;
        }
    }

    private static volatile Snapshot cached;

    // ---- 反射句柄（只初始化一次；失败保持不可用，之后不再反复 Class.forName）----
    private static volatile boolean srvProbed, srvOk;
    private static volatile Field fLive;
    private static volatile boolean storeProbed, storeOk;
    private static volatile Method mStoreGet;

    private static volatile Method mNodeId, mNodeX, mNodeY, mNodeZ;
    private static volatile Method mSegId, mSegFrom, mSegTo, mSegName, mSegOneWay, mSegY;

    /**
     * 取当前内存路网快照；不可用（未装 / 未进入共建 / 还没加载）返回 null。
     *
     * @param dimensionId 当前维度 id，如 {@code minecraft:overworld}；可为 null（尽量按 overworld / 唯一条目兜底）
     */
    public static synchronized Snapshot snapshot(String dimensionId) {
        try {
            Snapshot s = fromServer(dimensionId);
            if (s != null) return s;
        } catch (Throwable ignored) {
            // 服务端内存源不可用 → 看客户端内存源 / 文件
        }
        try {
            Snapshot s = fromClientStore(dimensionId);
            if (s != null) return s;
        } catch (Throwable ignored) {
            // 都没有 → null，由调用方回退文件
        }
        return null;
    }

    /** 仅诊断用：清掉「是否可用」探测缓存（不常用；正常无需调用）。 */
    public static synchronized void resetProbe() {
        srvProbed = false;
        srvOk = false;
        fLive = null;
        storeProbed = false;
        storeOk = false;
        mStoreGet = null;
        cached = null;
    }

    // ------------------------------------------------------------------ 服务端

    private static Snapshot fromServer(String dimensionId) throws Exception {
        if (!srvProbed) {
            synchronized (HowtogoBridge.class) {
                if (!srvProbed) {
                    try {
                        Class<?> c = Class.forName("io.github.moshushimjs.htgconnect.server.ServerRoads");
                        Field f = c.getDeclaredField("LIVE");
                        f.setAccessible(true);
                        Object v = f.get(null);
                        if (v instanceof Map) {
                            fLive = f;
                            srvOk = true;
                        }
                    } catch (Throwable t) {
                        srvOk = false;
                    } finally {
                        srvProbed = true;
                    }
                }
            }
        }
        if (!srvOk || fLive == null) return null;
        Object v = fLive.get(null);
        if (!(v instanceof Map<?, ?> live) || live.isEmpty()) return null;
        Object key = pickDimensionKey(live, dimensionId);
        if (key == null) return null;
        Object net = live.get(key);
        if (net == null) return null;
        return snapshotOf(net, "howtogo-connect ServerRoads.LIVE[" + key + "]", "htg-server:" + key, dimensionId);
    }

    /**
     * LIVE 的 key 是维度 id（实测形如 {@code minecraft:overworld}）；也兼容 htg 的
     * {@code Dimensions.fileStem} 形式（{@code minecraft_overworld}）与裸路径（{@code overworld}）。
     */
    static Object pickDimensionKey(Map<?, ?> live, String dimensionId) {
        if (dimensionId != null && !dimensionId.isBlank()) {
            String stemDim = stem(dimensionId);
            String path = pathOf(dimensionId);
            for (Object k : live.keySet()) {
                if (!(k instanceof String ks)) continue;
                if (ks.equals(dimensionId) || ks.equals(stemDim) || ks.equals(path) || stem(ks).equals(stemDim)) {
                    return k;
                }
            }
            return null;
        }
        if (live.size() == 1) return live.keySet().iterator().next();
        for (String c : new String[]{"minecraft:overworld", "minecraft_overworld", "overworld"}) {
            if (live.containsKey(c)) return c;
        }
        return null;
    }

    // ------------------------------------------------------------------ 客户端

    private static Snapshot fromClientStore(String dimensionId) throws Exception {
        if (!storeProbed) {
            synchronized (HowtogoBridge.class) {
                if (!storeProbed) {
                    try {
                        Class<?> c = Class.forName("bili.dongsz.howtogo.client.RoadStore");
                        Method m = c.getMethod("get");
                        if (m.getParameterCount() == 0) {
                            mStoreGet = m;
                            storeOk = true;
                        }
                    } catch (Throwable t) {
                        storeOk = false;
                    } finally {
                        storeProbed = true;
                    }
                }
            }
        }
        if (!storeOk || mStoreGet == null) return null;
        Object net = mStoreGet.invoke(null);
        if (net == null) return null;
        return snapshotOf(net, "howtogo RoadStore.get()", "howtogo-store", dimensionId);
    }

    // ------------------------------------------------------------------ 转换 + 内容指纹

    private static void ensureItemMethods(Object node, Object seg) throws Exception {
        if (mNodeId == null && node != null) {
            Class<?> c = node.getClass();
            mNodeId = c.getMethod("id");
            mNodeX = c.getMethod("x");
            mNodeY = c.getMethod("y");
            mNodeZ = c.getMethod("z");
        }
        if (mSegId == null && seg != null) {
            Class<?> c = seg.getClass();
            mSegId = c.getMethod("id");
            mSegFrom = c.getMethod("fromNode");
            mSegTo = c.getMethod("toNode");
            mSegName = c.getMethod("name");
            mSegOneWay = c.getMethod("oneWay");
            mSegY = c.getMethod("y");
        }
    }

    private static Snapshot snapshotOf(Object net, String source, String srcTag, String dimensionId) throws Exception {
        Class<?> c = net.getClass();
        Object nodesObj;
        try {
            nodesObj = c.getMethod("nodesSnapshot").invoke(net);
        } catch (NoSuchMethodException e) {
            nodesObj = c.getMethod("nodes").invoke(net);
        }
        Object segsObj;
        try {
            segsObj = c.getMethod("segmentsSnapshot").invoke(net);
        } catch (NoSuchMethodException e) {
            segsObj = c.getMethod("segments").invoke(net);
        }
        List<Object> rawNodes = new ArrayList<>();
        if (nodesObj instanceof Iterable<?> it) for (Object o : it) rawNodes.add(o);
        List<Object> rawSegs = new ArrayList<>();
        if (segsObj instanceof Iterable<?> it) for (Object o : it) rawSegs.add(o);

        if (rawNodes.isEmpty() && rawSegs.isEmpty()) return null;          // 还没加载/空路网 → 回退文件
        ensureItemMethods(rawNodes.isEmpty() ? null : rawNodes.get(0), rawSegs.isEmpty() ? null : rawSegs.get(0));

        List<RoadNet.Node> nodes = new ArrayList<>(rawNodes.size());
        long acc = 0L;
        for (Object o : rawNodes) {
            int id = ((Number) mNodeId.invoke(o)).intValue();
            int x = ((Number) mNodeX.invoke(o)).intValue();
            int y = ((Number) mNodeY.invoke(o)).intValue();
            int z = ((Number) mNodeZ.invoke(o)).intValue();
            long h = 1469598103934665603L;
            h = mix(h, id); h = mix(h, x); h = mix(h, y); h = mix(h, z);
            acc += h * 0x9E3779B97F4A7C15L;
            // type 字段：lupai 的 RoadNet / JunctionFinder 完全不用它，传空串保持结构一致
            nodes.add(new RoadNet.Node(id, x, y, z, ""));
        }
        List<RoadNet.Seg> segs = new ArrayList<>(rawSegs.size());
        for (Object o : rawSegs) {
            int id = ((Number) mSegId.invoke(o)).intValue();
            int from = ((Number) mSegFrom.invoke(o)).intValue();
            int to = ((Number) mSegTo.invoke(o)).intValue();
            Object nm = mSegName.invoke(o);
            String name = nm == null ? "" : nm.toString();
            boolean oneWay = Boolean.TRUE.equals(mSegOneWay.invoke(o));
            double y = ((Number) mSegY.invoke(o)).doubleValue();
            long h = 1469598103934665603L;
            h = mix(h, id); h = mix(h, from); h = mix(h, to);
            for (int i = 0; i < name.length(); i++) h = (h ^ name.charAt(i)) * 1099511628211L;
            h = mix(h, oneWay ? 1L : 2L);
            h = (h ^ Double.doubleToLongBits(y)) * 1099511628211L;
            acc += h * 0x9E3779B97F4A7C15L;
            segs.add(new RoadNet.Seg(id, from, to, name, oneWay, y));
        }

        String dimKey = dimensionId == null ? "?" : dimensionId;
        String fp = "mem:" + srcTag + ":" + dimKey + ":" + nodes.size() + ":" + segs.size() + ":" + Long.toHexString(acc);
        Snapshot prev = cached;
        if (prev != null && prev.fingerprint.equals(fp)) return prev;
        Snapshot s = new Snapshot(RoadNet.of(nodes, segs), fp, source);
        cached = s;
        return s;
    }

    private static long mix(long h, long v) {
        h ^= v;
        return h * 1099511628211L;
    }

    /** htg Dimensions.fileStem 同款规则：非 [A-Za-z0-9._-] → _ */
    static String stem(String s) {
        return s == null ? "" : s.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    static String pathOf(String s) {
        int i = s.indexOf(':');
        return i >= 0 ? s.substring(i + 1) : s;
    }
}
