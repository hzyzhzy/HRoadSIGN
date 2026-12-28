package com.hzy.lupai.client.road;

import com.hzy.lupai.road.RoadCurve;
import com.hzy.lupai.road.RoadData.Segment;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/** 选区和连线互斥。延展点只放大边界，不替代最后一次右键。 */
final class RoadDraft {
    BlockPos first, last, start;
    Direction forward;
    int dir;
    private BlockPos low, high;

    void clear() { first = last = start = low = high = null; }
    void begin(BlockPos p, Direction facing) {
        clear();
        first = low = high = p.immutable();
        forward = facing;
    }
    void link(BlockPos node, int direction) {
        clear();
        start = node.immutable();
        dir = direction;
    }
    void extend(BlockPos p) {
        low = lower(low, p);
        high = upper(high, p);
    }
    void rotateForward() {
        if (forward != null) forward = forward.getClockWise();
    }
    BlockPos min(BlockPos cursor) { return lower(low, last != null ? last : cursor); }
    BlockPos max(BlockPos cursor) { return upper(high, last != null ? last : cursor); }
    private static BlockPos lower(BlockPos a, BlockPos b) {
        return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
    }
    private static BlockPos upper(BlockPos a, BlockPos b) {
        return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    static Vec3 center(BlockPos p) { return Vec3.atBottomCenterOf(p).add(0, 1.0, 0); }
    static BlockPos other(Segment s, BlockPos node) { return node.equals(s.a()) ? s.b() : s.a(); }
    static BlockPos nearestEnd(Segment s, Vec3 hit) {
        if (hit == null) return s.a();
        return hit.distanceToSqr(center(s.a())) <= hit.distanceToSqr(center(s.b())) ? s.a() : s.b();
    }
    static RoadCurve curve(Segment s) {
        return com.hzy.lupai.road.RoadObjDeformer.curve(s);
    }

    private static final int HIT_SAMPLES = 64;
    private static final double HIT_EPS = 1e-6;
    private static final double ROOT_EPS = 1e-7;
    private record Probe(double along, double right, double up) {}

    private static Probe probe(RoadCurve curve, Vec3 hit, double t) {
        RoadCurve.Frame f = curve.frame(t, 0, 0);
        Vec3 d = hit.subtract(f.position());
        return new Probe(d.dot(f.forward()), d.dot(f.right()), d.dot(f.up()));
    }

    private static double coverage(RoadCurve curve, Vec3 hit, double t, double halfWidth, double height, double offset) {
        Probe p = probe(curve, hit, t);
        if (Math.abs(p.along) > HIT_EPS || p.right < offset - halfWidth - HIT_EPS
                || p.right > offset + halfWidth + HIT_EPS || p.up < -HIT_EPS || p.up > height + HIT_EPS) {
            return Double.POSITIVE_INFINITY;
        }
        return (p.right-offset) * (p.right-offset) + p.up * p.up;
    }

    private static double bisectAlong(RoadCurve curve, Vec3 hit, double lo, double hi, double gLo) {
        for (int i = 0; i < 48; i++) {
            double mid = (lo + hi) * 0.5;
            double g = probe(curve, hit, mid).along;
            if (g == 0.0) return mid;
            if ((g < 0.0) != (gLo < 0.0)) hi = mid;
            else { lo = mid; gLo = g; }
        }
        return (lo + hi) * 0.5;
    }

    /**
     * 返回表面覆盖 hit 的最匹配路段；按渲染同源的局部标架判断，而非只比世界 AABB。
     * 横向按实际模板偏移后的左右边界、竖向 [0,高]、纵向端点均为闭区间，超界容差 1e-6 格。
     */
    static Segment segmentAt(Snapshot data, Function<String, Template> templates, Vec3 hit, BlockPos hitBlock) {
        if (data == null || templates == null || hit == null || hitBlock == null) return null;
        if (!Double.isFinite(hit.x()) || !Double.isFinite(hit.y()) || !Double.isFinite(hit.z())) return null;
        if (hit.x() < hitBlock.getX() - HIT_EPS || hit.x() > hitBlock.getX() + 1 + HIT_EPS
                || hit.y() < hitBlock.getY() - HIT_EPS || hit.y() > hitBlock.getY() + 1 + HIT_EPS
                || hit.z() < hitBlock.getZ() - HIT_EPS || hit.z() > hitBlock.getZ() + 1 + HIT_EPS) return null;
        if (data.segments() == null) return null;
        Segment best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (Segment s : data.segments()) {
            if (s == null || s.a() == null || s.b() == null) continue;
            Template t = templates.apply(s.template());
            if (t == null || t.width() <= 0 || t.height() <= 0) continue;
            double halfWidth = t.width() * 0.5, height = t.height();
            // 三次 Bezier 全在控制点凸包内：C1/C2 距对应端点不超过弦长/3，
            // 所以中心线在弦中点半径 5/6 弦长的水平球内；再留出模板横断面的最大平移量。
            Vec3 ca = center(s.a()), cb = center(s.b());
            double chord = Math.hypot(cb.x() - ca.x(), cb.z() - ca.z());
            double reach = Math.hypot(halfWidth + .5, height) + 2 * HIT_EPS;
            double radius = chord * (5.0 / 6.0) + reach;
            double hx = hit.x() - .5 * (ca.x() + cb.x()), hz = hit.z() - .5 * (ca.z() + cb.z());
            if (hx * hx + hz * hz > radius * radius) continue;
            RoadCurve curve = curve(s);
            if (!(curve.length() > 1e-9) || !Double.isFinite(curve.length())) continue;
            double bestHere = Double.POSITIVE_INFINITY;
            double prevG = probe(curve, hit, 0).along;
            if (Math.abs(prevG) <= HIT_EPS) {
                bestHere = coverage(curve, hit, 0, halfWidth, height, curve.deckOffset(t.width()));
            }
            for (int i = 1; i <= HIT_SAMPLES; i++) {
                double tt = i / (double) HIT_SAMPLES;
                double g = probe(curve, hit, tt).along;
                if (Math.abs(g) <= (i == HIT_SAMPLES ? HIT_EPS : ROOT_EPS)) {
                    bestHere = Math.min(bestHere, coverage(curve, hit, tt, halfWidth, height, curve.deckOffset(t.width())));
                }
                if ((prevG < 0.0 && g > 0.0) || (prevG > 0.0 && g < 0.0)) {
                    double root = bisectAlong(curve, hit, (i - 1) / (double) HIT_SAMPLES, tt, prevG);
                    bestHere = Math.min(bestHere, coverage(curve, hit, root, halfWidth, height, curve.deckOffset(t.width())));
                }
                prevG = g;
            }
            if (bestHere < bestScore) {
                bestScore = bestHere;
                best = s;
            }
        }
        return best;
    }

    // 先看从节点出发的一小段；若共用切线，再由弯出去的方向打破平局。
    static List<Segment> facing(List<Segment> all, BlockPos node, Vec3 look, Direction fallback) {
        Vec3 flat = new Vec3(look.x, 0, look.z);
        Vec3 aim = flat.lengthSqr() < 1e-6 ? Vec3.atLowerCornerOf(fallback.getNormal()) : flat.normalize();
        return all.stream().filter(s -> node.equals(s.a()) || node.equals(s.b()))
                .sorted(Comparator.comparingDouble((Segment s) -> {
                    RoadCurve c = curve(s);
                    double dt = Math.min(.25, 4 / Math.max(.01, c.length()));
                    Vec3 out = c.point(node.equals(s.a()) ? dt : 1 - dt, 0).subtract(center(node));
                    Vec3 chord = center(other(s, node)).subtract(center(node));
                    return aim.dot(new Vec3(out.x, 0, out.z).normalize()) * .8
                            + aim.dot(new Vec3(chord.x, 0, chord.z).normalize()) * .2;
                }).reversed()).toList();
    }
}
