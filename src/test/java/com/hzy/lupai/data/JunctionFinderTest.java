package com.hzy.lupai.data;

import java.util.ArrayList;
import java.util.List;

/**
 * 路口数据推导的离线回归测试（不依赖游戏、不依赖 gson 的 parse 路径）。
 * <p>
 * 覆盖的典型形状：
 * <ol>
 *   <li>标准十字路口</li>
 *   <li>T 字路口（只有三条腿）</li>
 *   <li>同一条路被拆成「XX东路 / XX西路」两段（最容易把本路误当成左侧路口）</li>
 *   <li>无名连接段（路口内部短段用空名字连接）</li>
 * </ol>
 * 断言的核心一条：<b>左 / 右 / 横穿 / 前方都不允许出现当前道路本身</b>。
 * <p>
 * 跑法：{@code gradlew testClasses} 之后
 * {@code java -cp build/classes/java/test;build/classes/java/main com.hzy.lupai.data.JunctionFinderTest}
 */
public final class JunctionFinderTest {

    private static int pass, fail;

    public static void main(String[] args) {
        cross();
        tJunction();
        splitRoad();
        unnamedLink();
        System.out.printf("%n=== RESULT pass=%d fail=%d ===%n", pass, fail);
        if (fail > 0) System.exit(1);
    }

    // ---------------------------------------------------------------- 场景

    /** 1) 标准十字：中山路(南北) × 解放路(东西) */
    private static void cross() {
        List<RoadNet.Node> n = new ArrayList<>();
        List<RoadNet.Seg> s = new ArrayList<>();
        n.add(node(0, 0, 0));
        n.add(node(1, 0, -100));   // 北
        n.add(node(2, 0, 100));    // 南
        n.add(node(3, -100, 0));   // 西
        n.add(node(4, 100, 0));    // 东
        s.add(seg(0, 1, 0, "中山路"));
        s.add(seg(1, 0, 2, "中山路"));
        s.add(seg(2, 3, 0, "解放路"));
        s.add(seg(3, 0, 4, "解放路"));
        check("十字路口", net(n, s), 1);
    }

    /** 2) T 字：人民路(南北) + 学院街(向东一条腿) */
    private static void tJunction() {
        List<RoadNet.Node> n = new ArrayList<>();
        List<RoadNet.Seg> s = new ArrayList<>();
        n.add(node(0, 0, 0));
        n.add(node(1, 0, -100));
        n.add(node(2, 0, 100));
        n.add(node(3, 100, 0));
        s.add(seg(0, 1, 0, "人民路"));
        s.add(seg(1, 0, 2, "人民路"));
        s.add(seg(2, 0, 3, "学院街"));
        check("T 字路口", net(n, s), 1);
    }

    /** 3) 同一条路拆两段：人民东路 / 人民西路 + 解放路横穿 */
    private static void splitRoad() {
        List<RoadNet.Node> n = new ArrayList<>();
        List<RoadNet.Seg> s = new ArrayList<>();
        n.add(node(0, 0, 0));
        n.add(node(1, 0, -100));
        n.add(node(2, 0, 100));
        n.add(node(3, -100, 0));
        n.add(node(4, 100, 0));
        s.add(seg(0, 1, 0, "人民东路"));
        s.add(seg(1, 0, 2, "人民西路"));
        s.add(seg(2, 3, 0, "解放路"));
        s.add(seg(3, 0, 4, "解放路"));
        check("拆段路名", net(n, s), 1);
    }

    /** 4) 无名连接段：东西向的路被两个无名短段接到路口上 */
    private static void unnamedLink() {
        List<RoadNet.Node> n = new ArrayList<>();
        List<RoadNet.Seg> s = new ArrayList<>();
        n.add(node(0, 0, 0));      // 路口中心
        n.add(node(1, 0, -100));   // 北
        n.add(node(2, 0, 100));    // 南
        n.add(node(3, -8, 0));     // 无名短段端点（西）
        n.add(node(4, -108, 0));   // 西侧主路
        n.add(node(5, 8, 0));      // 无名短段端点（东）
        n.add(node(6, 108, 0));    // 东侧主路
        s.add(seg(0, 1, 0, "中山路"));
        s.add(seg(1, 0, 2, "中山路"));
        s.add(seg(2, 0, 3, ""));           // 无名
        s.add(seg(3, 3, 4, "文化街"));
        s.add(seg(4, 0, 5, ""));           // 无名
        s.add(seg(5, 5, 6, "文化街"));
        check("无名连接段", net(n, s), 1);
    }

    // ---------------------------------------------------------------- 断言

    private static void check(String title, RoadNet net, int expectJunctions) {
        List<JunctionFinder.Junction> js = new JunctionFinder(net).findAll();
        boolean ok = js.size() == expectJunctions;
        StringBuilder sb = new StringBuilder();
        sb.append(ok ? "[PASS] " : "[FAIL] ").append(title)
                .append("  路口数=").append(js.size()).append("（期望 ").append(expectJunctions).append("）\n");
        if (!ok) fail++; else pass++;

        for (JunctionFinder.Junction j : js) {
            for (JunctionFinder.Panel p : j.panels) {
                sb.append("   panel 朝").append(p.heading)
                        .append(" 本路=").append(p.current)
                        .append(" 横穿=").append(p.cross)
                        .append(" 左=").append(names(p.left))
                        .append(" 右=").append(names(p.right))
                        .append(" 前=").append(names(p.ahead))
                        .append('\n');
                ok &= assertNoSelf(sb, "左", p.current, p.left);
                ok &= assertNoSelf(sb, "右", p.current, p.right);
                ok &= assertNoSelf(sb, "前", p.current, p.ahead);
                if (JunctionFinder.sameRoad(p.cross, p.current)) {
                    sb.append("      [FAIL] 横穿写成了当前道路: ").append(p.cross).append('\n');
                    ok = false;
                }
                // 牌面必须有可读内容
                if (p.current == null || p.current.isEmpty()) {
                    sb.append("      [FAIL] 本路名为空\n");
                    ok = false;
                }
            }
        }
        if (!ok) fail++; else pass++;
        System.out.print(sb);
    }

    private static boolean assertNoSelf(StringBuilder sb, String where, String cur, List<JunctionFinder.Hit> hits) {
        boolean ok = true;
        for (JunctionFinder.Hit h : hits) {
            if (JunctionFinder.sameRoad(h.name, cur)) {
                sb.append("      [FAIL] ").append(where).append(" 出现了当前道路: ").append(h.name).append('\n');
                ok = false;
            }
        }
        return ok;
    }

    private static String names(List<JunctionFinder.Hit> hits) {
        if (hits == null || hits.isEmpty()) return "-";
        StringBuilder sb = new StringBuilder();
        for (JunctionFinder.Hit h : hits) {
            if (sb.length() > 0) sb.append('/');
            sb.append(h.name).append('(').append(h.dist).append("m)");
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- 构造

    private static RoadNet.Node node(int id, double x, double z) {
        return new RoadNet.Node(id, x, 0, z, "");
    }

    private static RoadNet.Seg seg(int id, int from, int to, String name) {
        return new RoadNet.Seg(id, from, to, name, false, 0);
    }

    private static RoadNet net(List<RoadNet.Node> n, List<RoadNet.Seg> s) {
        return RoadNet.of(n, s);
    }
}
