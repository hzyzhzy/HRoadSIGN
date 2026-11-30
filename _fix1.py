# -*- coding: utf-8 -*-
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) 左侧路名/距离 = 右侧的镜像
p = ROOT + r'\render\LargeSignPainter.java'
s = io.open(p, encoding='utf-8').read()
old = '''        SLOTS.put("left_name", new Slot(22, 500, 700, 360, NAME_CN_PT, NAME_EN_PT, 0, WHITE, true));
        SLOTS.put("left_dist", new Slot(40, 880, 640, 180, 0, 0, DIST_PT, WHITE, true));'''
new = '''        // 左侧直接取右侧的镜像：right_name 右边距 2268-1350-850=68，
        // 镜像后左边距同样是 68，两侧完全对称，也不会贴边。
        SLOTS.put("left_name", new Slot(68, 500, 850, 360, NAME_CN_PT, NAME_EN_PT, 0, WHITE, true));
        SLOTS.put("left_dist", new Slot(68, 880, 700, 180, 0, 0, DIST_PT, WHITE, true));'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('LargeSignPainter slots ok')

# ---------------------------------------------------------------- 2) 海报牌面改成裁切铺满
p = ROOT + r'\poster\PosterLibrary.java'
s = io.open(p, encoding='utf-8').read()
old = '''    /** 把图片画到牌面画布上（保持比例居中，留白填牌面底色） */
    public static BufferedImage fitToCanvas(int index, int canvasW, int canvasH) {
        BufferedImage src = full(index);
        if (src == null) return null;
        BufferedImage out = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(new java.awt.Color(27, 78, 169));
        g.fillRect(0, 0, canvasW, canvasH);
        double scale = Math.min((double) canvasW / src.getWidth(), (double) canvasH / src.getHeight());
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        g.drawImage(src, (canvasW - w) / 2, (canvasH - h) / 2, w, h, null);
        g.dispose();
        return out;
    }'''
new = '''    /**
     * 把图片铺到牌面画布上。
     * <p>
     * 按「裁切铺满」（cover）取比例：短边铺满、长边居中裁掉，牌面不留蓝边。
     * 想改回留白居中版就把 max 换回 min。
     */
    public static BufferedImage fitToCanvas(int index, int canvasW, int canvasH) {
        BufferedImage src = full(index);
        if (src == null) return null;
        BufferedImage out = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(new java.awt.Color(27, 78, 169));
        g.fillRect(0, 0, canvasW, canvasH);
        double scale = Math.max((double) canvasW / src.getWidth(), (double) canvasH / src.getHeight());
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        g.drawImage(src, (canvasW - w) / 2, (canvasH - h) / 2, w, h, null);
        g.dispose();
        return out;
    }'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('PosterLibrary cover ok')

# ---------------------------------------------------------------- 3) drive: 允许跨路名继续往前
p = ROOT + r'\data\JunctionFinder.java'
s = io.open(p, encoding='utf-8').read()
old = '''            // 选下一条延续段：同名或无名，且方向延续（dot > 0）
            RoadNet.Seg best = null;
            double bestDot = -2;
            RoadNet.Node cn = net.node(node);
            if (cn == null) break;
            double vn = Math.hypot(vx, vz);
            if (vn < 1e-9) break;
            for (RoadNet.Seg s2 : nodeSegs.getOrDefault(node, List.of())) {
                if (visited.contains(s2.id)) continue;
                if (!s2.name.isEmpty() && !s2.name.equals(cur)) continue;
                int far = s2.other(node);
                RoadNet.Node fn = net.node(far);
                if (fn == null) continue;
                double dx = fn.x - cn.x, dz = fn.z - cn.z;
                double dn = Math.hypot(dx, dz);
                if (dn < 1e-9) continue;
                double dot = (dx * vx + dz * vz) / (dn * vn);
                if (dot > bestDot) {
                    bestDot = dot;
                    best = s2;
                }
            }
            if (best == null || bestDot < 0) break;'''
new = '''            // 选下一条往前走的路：同名/无名优先，其次最直。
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
            if (!best.name.isEmpty()) cur = best.name;'''
assert old in s
s = s.replace(old, new, 1)

# 收集上限从 4 提到 6（顶部 1 + 底部 2 + 余量）
s = s.replace('return hits.size() > 4 ? hits.subList(0, 4) : hits;',
              'return hits.size() > 6 ? hits.subList(0, 6) : hits;', 1)
# 步数放宽
s = s.replace('e.hits = drive(nid, s, 60);', 'e.hits = drive(nid, s, 120);', 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('JunctionFinder drive ok:', 'bestScore' in s)
