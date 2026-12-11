package com.hzy.lupai.data;

import java.nio.file.Path;

/**
 * 离线诊断工具：跑一遍路口推算，把指定位置的每个牌面（每个驶离方向）的四个槽位打出来。
 * <p>
 * 用法：{@code java -cp <classes>:<gson.jar> com.hzy.lupai.data.JunctionDump <路网json> [x z]}
 */
public final class JunctionDump {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.out.println("用法: JunctionDump <minecraft_overworld.json> [x z]");
            return;
        }
        RoadNet net = RoadNet.load(Path.of(args[0]));
        System.out.println("nodes=" + net.nodes.size() + " segs=" + net.segs.size());
        JunctionFinder finder = new JunctionFinder(net);
        var all = finder.findAll();
        System.out.println("junctions=" + all.size());

        double tx = args.length >= 3 ? Double.parseDouble(args[1]) : Double.NaN;
        double tz = args.length >= 3 ? Double.parseDouble(args[2]) : Double.NaN;

        for (JunctionFinder.Junction j : all) {
            if (!Double.isNaN(tx)) {
                double d = Math.hypot(j.x - tx, j.z - tz);
                if (d > 120) continue;
                System.out.printf("%n=== 路口 (%d,%d) y=%.0f  距目标 %.1f 格  nodes=%s  names=%s ===%n",
                        j.x, j.z, j.y, d, j.nodes, j.names);
            } else {
                System.out.printf("%n=== 路口 (%d,%d) y=%.0f nodes=%s ===%n", j.x, j.z, j.y, j.nodes);
            }
            for (JunctionFinder.Panel p : j.panels) {
                System.out.printf("  面板[%s] deg=%-3d 本路=%-10s 菱形=%-10s 左=%-18s 右=%-18s%n",
                        p.heading, p.deg, p.current, nz(p.cross), hit(p.left), hit(p.right));
                StringBuilder allHits = new StringBuilder();
                for (JunctionFinder.Hit h : p.ahead) {
                    if (allHits.length() > 0) allHits.append("  ");
                    allHits.append(h.name).append('/').append(h.dist);
                }
                String top = p.ahead.isEmpty() ? "(空)" : p.ahead.get(0).name + "/" + p.ahead.get(0).dist;
                StringBuilder bottom = new StringBuilder();
                for (int i = 1; i <= 2 && i < p.ahead.size(); i++) {
                    if (bottom.length() > 0) bottom.append(' ');
                    bottom.append(p.ahead.get(i).name).append(' ').append(p.ahead.get(i).dist).append('m');
                }
                System.out.printf("        前方=%s | 底部白条=%s%n        全部ahead=[%s]%n",
                        top, bottom.length() == 0 ? "(空)" : bottom.toString(), allHits);
            }
        }
    }

    private static String nz(String s) {
        return s == null || s.isEmpty() ? "(空)" : s;
    }

    private static String hit(java.util.List<JunctionFinder.Hit> l) {
        if (l == null || l.isEmpty()) return "(空)";
        return l.get(0).name + "/" + l.get(0).dist;
    }
}
