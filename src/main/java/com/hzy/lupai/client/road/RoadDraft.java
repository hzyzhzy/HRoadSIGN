package com.hzy.lupai.client.road;

import com.hzy.lupai.road.RoadCurve;
import com.hzy.lupai.road.RoadData.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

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
    BlockPos min(BlockPos cursor) { return lower(low, last != null ? last : cursor); }
    BlockPos max(BlockPos cursor) { return upper(high, last != null ? last : cursor); }
    private static BlockPos lower(BlockPos a, BlockPos b) {
        return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
    }
    private static BlockPos upper(BlockPos a, BlockPos b) {
        return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    static Vec3 center(BlockPos p) { return Vec3.atBottomCenterOf(p).add(0, .125, 0); }
    static BlockPos other(Segment s, BlockPos node) { return node.equals(s.a()) ? s.b() : s.a(); }
    static RoadCurve curve(Segment s) {
        return RoadCurve.between(center(s.a()), center(s.b()), s.dirA(), s.dirB(), s.bank(), s.radius(), s.gradeA(), s.gradeB());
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
