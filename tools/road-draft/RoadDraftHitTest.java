package com.hzy.lupai.client.road;

import com.hzy.lupai.road.RoadCurve;
import com.hzy.lupai.road.RoadData.Cell;
import com.hzy.lupai.road.RoadData.Segment;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import com.hzy.lupai.road.RoadObjDeformer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 纯 javac 数值回归：射线结果用曲线局部标架构造，不加载客户端或世界。 */
public final class RoadDraftHitTest {
    private static int checks;

    public static void main(String[] args) {
        testDraftState();
        testNearestEnd();
        testStraightBounds();
        testRenderedCurvedVertices();
        testMissingAndRanking();
        System.out.println("ALL PASS  " + checks + " checks");
    }

    private static void testDraftState() {
        RoadDraft d = new RoadDraft();
        d.rotateForward();
        BlockPos first = new BlockPos(2, 65, -12);
        d.begin(first, Direction.NORTH);
        truth(d.forward == Direction.NORTH, "begin 保留朝向");
        for (Direction expected : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
            d.rotateForward();
            truth(d.forward == expected, "rotateForward 顺时针 " + expected);
        }
        d.extend(new BlockPos(-5, 60, -11));
        d.extend(new BlockPos(3, 71, -17));
        d.last = new BlockPos(-2, 62, -7);
        truth(d.min(BlockPos.ZERO).equals(new BlockPos(-5, 60, -17)), "min 保持原行为");
        truth(d.max(BlockPos.ZERO).equals(new BlockPos(3, 71, -7)), "max 保持原行为");
        d.link(BlockPos.ZERO, 5);
        truth(d.first == null && d.last == null && d.dir == 5, "link 清掉选框而保留朝向");
        d.begin(BlockPos.ZERO, Direction.SOUTH);
        truth(d.start == null && d.max(BlockPos.ZERO).equals(BlockPos.ZERO), "begin 清掉连线状态");
        d.clear();
        for (Direction f : Direction.Plane.HORIZONTAL) {
            Direction cw = f.getClockWise();
            truth(cw.getStepX() == -f.getStepZ() && cw.getStepZ() == f.getStepX(), "顺时针与 MC 右方向一致 " + f);
        }
    }

    private static void testNearestEnd() {
        BlockPos a = new BlockPos(0, 64, 0), b = new BlockPos(10, 65, 10);
        Segment s = new Segment(a, b, 0, 0, "", 0, 0, 0, 0);
        truth(RoadDraft.nearestEnd(s, RoadDraft.center(a).add(.1, .2, -.1)) == a, "靠近 a 返回 a");
        truth(RoadDraft.nearestEnd(s, RoadDraft.center(b).add(-.2, 0, .1)) == b, "靠近 b 返回 b");
        truth(RoadDraft.nearestEnd(s, RoadDraft.center(a).lerp(RoadDraft.center(b), .5)) == a, "等距命中按 a 破平局");
        truth(RoadDraft.nearestEnd(s, RoadDraft.center(b).add(0, 0, 20)) == b, "远处仍返回更近的 b");
        truth(RoadDraft.nearestEnd(s, null) == a, "空命中按 a 处理");
    }

    private static Segment seg(BlockPos a, BlockPos b, int da, int db, String template,
                               double bank, double radius, double ga, double gb) {
        return new Segment(a, b, da, db, template, bank, radius, ga, gb);
    }

    private static Function<String, Template> lookup(Template... templates) {
        Map<String, Template> map = new HashMap<>();
        for (Template t : templates) map.put(t.name(), t);
        return map::get;
    }

    private static BlockPos blockAt(Vec3 p) {
        return BlockPos.containing(p);
    }

    private static Vec3 at(RoadCurve c, double t, double right, double up) {
        return c.frame(t, right, up).position();
    }

    private static void hit(Vec3 p, String message) {
        checks++;
        if (!Double.isFinite(p.x()) || !Double.isFinite(p.y()) || !Double.isFinite(p.z())) {
            throw new AssertionError(message + " 非有限点 " + p);
        }
    }

    private static void testStraightBounds() {
        BlockPos a = new BlockPos(0, 64, 0), b = new BlockPos(0, 64, 20);
        Segment s = seg(a, b, 0, 0, "直路", 12, 0, 0, 0);
        Snapshot data = new Snapshot(1, List.of(), List.of(s));
        Template t = new Template("直路", 5, 4, 7, List.of());
        Function<String, Template> templates = lookup(t);
        RoadCurve c = RoadDraft.curve(s);
        near(c.length(), 20, 1e-9, "直线水平弧长");

        for (double tt : new double[]{0, .13, .33, .67, 1}) {
            for (double r : new double[]{-2.5, -1.2, 0, 1.2, 2.5}) {
                for (double u : new double[]{0, .5, 1, 3.2, 4}) {
                    Vec3 p = at(c, tt, r, u);
                    truth(RoadDraft.segmentAt(data, templates, p, blockAt(p)) == s,
                            "直路包络内闭边界命中 t=" + tt + " right=" + r + " up=" + u);
                }
            }
        }
        Vec3 mid = at(c, .33, .7, 1);
        BlockPos midBlock = blockAt(mid);
        truth(RoadDraft.segmentAt(data, null, mid, midBlock) == null, "空模板查找器不命中");
        truth(RoadDraft.segmentAt(null, templates, mid, midBlock) == null, "空快照不命中");
        truth(RoadDraft.segmentAt(data, templates, null, midBlock) == null, "空命中点不命中");
        truth(RoadDraft.segmentAt(data, templates, mid, null) == null, "空气/未击中方块不命中");
        truth(RoadDraft.segmentAt(data, templates, mid.add(5, 0, 0), midBlock) == null, "点与所击方块矛盾不命中");
        truth(RoadDraft.segmentAt(data, templates, new Vec3(Double.NaN, mid.y, mid.z), midBlock) == null,
                "NaN 命中点不命中");

        Vec3 outR = at(c, .4, 2.5 + 2e-6, 1);
        Vec3 outL = at(c, .4, -2.5 - 2e-6, 1);
        truth(RoadDraft.segmentAt(data, templates, outR, blockAt(outR)) == null, "横向右侧超宽不命中");
        truth(RoadDraft.segmentAt(data, templates, outL, blockAt(outL)) == null, "横向左侧超宽不命中");
        Vec3 inRt = at(c, .4, 2.5 + .8e-6, 1);
        truth(RoadDraft.segmentAt(data, templates, inRt, blockAt(inRt)) == s, "横向外沿数值容差内仍命中");
        Vec3 above = at(c, .4, 0, 4 + 2e-6);
        Vec3 below = at(c, .4, 0, -2e-6);
        truth(RoadDraft.segmentAt(data, templates, above, blockAt(above)) == null, "模板高度之上视为空气/建筑不命中");
        truth(RoadDraft.segmentAt(data, templates, below, blockAt(below)) == null, "路基之下不命中");
        Vec3 insideTop = at(c, .4, 0, 4 + .8e-6);
        Vec3 insideBottom = at(c, .4, 0, -.8e-6);
        truth(RoadDraft.segmentAt(data, templates, insideTop, blockAt(insideTop)) == s, "高度上界容差内命中");
        truth(RoadDraft.segmentAt(data, templates, insideBottom, blockAt(insideBottom)) == s, "高度下界容差内命中");

        Vec3 f0 = c.frame(0, 0, 0).forward(), f1 = c.frame(1, 0, 0).forward();
        Vec3 start = at(c, 0, 0, 1), end = at(c, 1, 0, 1);
        truth(RoadDraft.segmentAt(data, templates, start, blockAt(start)) == s, "路段起始端面命中");
        truth(RoadDraft.segmentAt(data, templates, end, blockAt(end)) == s, "路段末尾端面命中");
        Vec3 before = start.subtract(f0.scale(2e-6)), after = end.add(f1.scale(2e-6));
        truth(RoadDraft.segmentAt(data, templates, before, blockAt(before)) == null, "起点之前 2e-6 格不命中");
        truth(RoadDraft.segmentAt(data, templates, after, blockAt(after)) == null, "终点之后 2e-6 格不命中");
        Vec3 beforeEps = start.subtract(f0.scale(.8e-6)), afterEps = end.add(f1.scale(.8e-6));
        truth(RoadDraft.segmentAt(data, templates, beforeEps, blockAt(beforeEps)) == s, "起点外数值容差内命中");
        truth(RoadDraft.segmentAt(data, templates, afterEps, blockAt(afterEps)) == s, "终点外数值容差内命中");

        Segment noBank = seg(a, b, 0, 0, "直路", 0, 0, 8, -4);
        Snapshot graded = new Snapshot(2, List.of(), List.of(noBank));
        RoadCurve gc = RoadDraft.curve(noBank);
        for (double tt : new double[]{.1, .4, .8}) {
            for (double u : new double[]{0, 1.2, 4}) {
                Vec3 p = at(gc, tt, 2, u);
                truth(RoadDraft.segmentAt(graded, templates, p, blockAt(p)) == noBank,
                        "带纵坡的直路沿局部法向命中 t=" + tt + " up=" + u);
            }
        }
        Vec3 sideHigh = at(gc, .5, 2.51, 1);
        truth(RoadDraft.segmentAt(graded, templates, sideHigh, blockAt(sideHigh)) == null, "坡道横向仍按宽度拒绝");
    }

    private static void testRenderedCurvedVertices() {
        BlockPos a = new BlockPos(0, 65, 0), b = new BlockPos(-12, 67, 16);
        Segment s = seg(a, b, 0, 6, "弯坡", 12, 300, 10, 10);
        RoadCurve c = RoadDraft.curve(s);
        Template t = new Template("弯坡", 5, 6, 3, List.of());
        Snapshot data = new Snapshot(3, List.of(), List.of(s));
        Function<String, Template> templates = lookup(t);
        int tiles = RoadObjDeformer.tiles(c, t);
        truth(tiles >= 3 && c.curvatureAt(.5) > 0 && c.bankDegreesAt(.5) > 0, "使用真实弯坡+超高样本");
        Cell corner = new Cell(4, 5, 2, null); // right=4+1-2.5=+2.5, up=5+1=6
        for (int tile : new int[]{0, tiles / 2, tiles - 1}) {
            Vec3 p = RoadObjDeformer.vertexPlacement(c, corner, t, 1, 1, .5, tile, tiles).position();
            truth(RoadDraft.segmentAt(data, templates, p, blockAt(p)) == s,
                    "渲染同源顶点（外缘+顶装饰边界）命中 tile=" + tile);
        }
        for (double tt : new double[]{0, .17, .5, .83, 1}) {
            for (double r : new double[]{-2.5, -.8, 0, 1.3, 2.5}) {
                Vec3 p = at(c, tt, r, 1);
                hit(p, "弯坡中心命中样本");
                truth(RoadDraft.segmentAt(data, templates, p, blockAt(p)) == s,
                        "弯坡局部右/法向包络命中 t=" + tt + " right=" + r);
            }
        }
        for (double tt : new double[]{.2, .5, .8}) {
            Vec3 pTop = at(c, tt, 1.7, 6);
            truth(RoadDraft.segmentAt(data, templates, pTop, blockAt(pTop)) == s, "弯坡上方装饰高度内命中");
            Vec3 pRight = at(c, tt, 2.5 + 2e-6, 2);
            Vec3 pLeft = at(c, tt, -2.5 - 2e-6, 2);
            Vec3 pHigh = at(c, tt, 0, 6 + 2e-6);
            Vec3 pLow = at(c, tt, 0, -2e-6);
            truth(RoadDraft.segmentAt(data, templates, pRight, blockAt(pRight)) == null, "弯坡右侧外不命中");
            truth(RoadDraft.segmentAt(data, templates, pLeft, blockAt(pLeft)) == null, "弯坡左侧外不命中");
            truth(RoadDraft.segmentAt(data, templates, pHigh, blockAt(pHigh)) == null, "弯坡顶之上不命中");
            truth(RoadDraft.segmentAt(data, templates, pLow, blockAt(pLow)) == null, "弯坡底之下不命中");
        }
        Vec3 start = at(c, 0, 0, 1), end = at(c, 1, 0, 1);
        truth(RoadDraft.segmentAt(data, templates, start, blockAt(start)) == s, "弯坡起点端面");
        truth(RoadDraft.segmentAt(data, templates, end, blockAt(end)) == s, "弯坡终点端面");
        Vec3 f0 = c.frame(0, 0, 0).forward(), f1 = c.frame(1, 0, 0).forward();
        Vec3 before = start.subtract(f0.scale(2e-6)), after = end.add(f1.scale(2e-6));
        truth(RoadDraft.segmentAt(data, templates, before, blockAt(before)) == null, "弯坡起点前不命中");
        truth(RoadDraft.segmentAt(data, templates, after, blockAt(after)) == null, "弯坡终点后不命中");
    }

    private static void testMissingAndRanking() {
        BlockPos a = new BlockPos(0, 64, 0), b = new BlockPos(0, 64, 20);
        Segment wide = seg(a, b, 0, 0, "宽路", 0, 0, 0, 0);
        Segment narrow = seg(new BlockPos(3, 64, 0), new BlockPos(3, 64, 20), 0, 0, "窄路", 0, 0, 0, 0);
        Segment duplicate = seg(a, b, 0, 0, "重复宽路", 0, 0, 0, 0);
        Template wideT = new Template("宽路", 7, 3, 4, List.of());
        Template narrowT = new Template("窄路", 2, 2, 4, List.of());
        Template duplicateT = new Template("重复宽路", 7, 3, 4, List.of());
        RoadCurve nc = RoadDraft.curve(narrow);
        // BlockPos(3,…) 的方块中心世界 x=3.5，同时落在宽路局部 right=-3（半宽3.5）的包络内。
        Vec3 shared = at(nc, .42, 0, 1);
        near(shared.x(), 3.5, 1e-9, "重叠命中点位于窄路中线");
        BlockPos sharedBlock = blockAt(shared);
        Function<String, Template> both = lookup(wideT, narrowT, duplicateT);
        Snapshot wideFirst = new Snapshot(4, List.of(), List.of(wide, narrow));
        truth(RoadDraft.segmentAt(wideFirst, both, shared, sharedBlock) == narrow, "重叠覆盖选最近中线/横断面的窄路");
        Snapshot narrowFirst = new Snapshot(5, List.of(), List.of(narrow, wide));
        truth(RoadDraft.segmentAt(narrowFirst, both, shared, sharedBlock) == narrow, "结果与列表顺序无关时选真正更匹配者");
        Snapshot tie = new Snapshot(6, List.of(), List.of(wide, duplicate));
        truth(RoadDraft.segmentAt(tie, both, shared, sharedBlock) == wide, "同分时保留快照靠前路段");
        Snapshot missing = new Snapshot(7, List.of(), List.of(wide, narrow));
        Function<String, Template> onlyNarrow = name -> "窄路".equals(name) ? narrowT : null;
        truth(RoadDraft.segmentAt(missing, onlyNarrow, shared, sharedBlock) == narrow, "缺失模板路段跳过");
        truth(RoadDraft.segmentAt(missing, onlyNarrow, at(RoadDraft.curve(wide), .5, 0, 1),
                blockAt(at(RoadDraft.curve(wide), .5, 0, 1))) == null, "仅缺失模板覆盖命中则不命中");
        Template empty = new Template("空尺寸", 0, 3, 4, List.of());
        Segment emptySeg = seg(a, b, 0, 0, "空尺寸", 0, 0, 0, 0);
        truth(RoadDraft.segmentAt(new Snapshot(8, List.of(), List.of(emptySeg)), lookup(empty),
                at(RoadDraft.curve(wide), .5, 0, 1), blockAt(at(RoadDraft.curve(wide), .5, 0, 1))) == null,
                "非法宽度模板跳过");

        // 侧旁建筑：即使方块与点自洽，也因超出模板横向宽度不命中。
        Vec3 building = at(RoadDraft.curve(wide), .5, -3.9, 1); // right<0 在 -X 反向？取一个宽路局部外侧再验证偏移
        truth(Math.abs(RoadDraft.curve(wide).frame(.5, 0, 0).right().dot(building.subtract(at(RoadDraft.curve(wide), .5, 0, 0)))) > 3.5,
                "建筑样本确实位于宽路横向包络之外");
        truth(RoadDraft.segmentAt(tie, both, building, blockAt(building)) == null, "点击侧旁建筑不命中");
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        checks++;
        if (!(Math.abs(actual - expected) <= tolerance)) {
            throw new AssertionError(message + " actual=" + actual + " expected=" + expected + " tol=" + tolerance);
        }
    }

    private static void truth(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
