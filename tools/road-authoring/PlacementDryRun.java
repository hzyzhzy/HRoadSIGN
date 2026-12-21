package com.hzy.lupai.road;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 纯 JVM 干跑真实 RoadPlacer.plan 的坐标映射（不初始化原版注册表，状态字段传 null）。
 * 空气状态的真实 setBlock 与方块实体 NBT 恢复需游戏内验证，本测试不覆盖。
 */
public final class PlacementDryRun {
    static void check(boolean condition, String text) {
        if (!condition) throw new AssertionError(text);
    }

    static RoadData.Template geometry(int width, int height, int length) {
        List<RoadData.Cell> cells = new ArrayList<>();
        for (int z = 0; z < length; z++)
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++) cells.add(new RoadData.Cell(x, y, z, null));
        return new RoadData.Template("干跑截面", width, height, length, List.copyOf(cells));
    }

    public static void main(String[] args) {
        BlockPos a = new BlockPos(0, 64, 0), b = new BlockPos(0, 64, 8);
        RoadData.Template straight = geometry(3, 4, 4);
        RoadData.Segment segment = new RoadData.Segment(a, b, 0, 0, straight.name(), 0, 0, 0, 0);
        Map<BlockPos, net.minecraft.world.level.block.state.BlockState> targets = RoadPlacer.plan(segment, straight);
        check(!targets.isEmpty(), "直线铺设计划为空");
        check(!targets.containsKey(a) && !targets.containsKey(b), "节点锚点进入了铺设计划");
        // 平直、无超高、无纵坡：节点中心 0.5→8.5，8 个截面落在 z=1..8，共 96 格，扣除终点节点锚点后剩 95。
        check(targets.size() == 8 * 12 - 1, "直线计划格数=" + targets.size());
        for (BlockPos p : targets.keySet()) {
            check(p.getX() >= -1 && p.getX() <= 1, "横向越界: " + p);
            check(p.getY() >= 64 && p.getY() <= 67, "竖向越界: " + p);
            check(p.getZ() >= 1 && p.getZ() <= 8, "纵向越界: " + p);
        }
        for (int z = 1; z <= 8; z++) for (int y = 64; y <= 67; y++) for (int x = -1; x <= 1; x++) {
            BlockPos p = new BlockPos(x, y, z);
            check(targets.containsKey(p) == !p.equals(b), "直线截面格异常 " + x + "," + y + "," + z);
        }
        System.out.println("straight plan targets=" + targets.size() + " nodesExcluded=true fullSection=true");

        // 同轴反向：左转/右转组合，计划点全部有限，且节点锚点仍被排除。
        for (int da = 0; da < 24; da += 3) for (int db = 0; db < 24; db += 5) {
            for (double bank : new double[]{0, 4, 8}) {
                RoadData.Template t = geometry(3, 3, 2);
                RoadData.Segment s = new RoadData.Segment(a, new BlockPos(8, 67, -5), da, db,
                        t.name(), bank, 300, 4, -3);
                var planned = RoadPlacer.plan(s, t);
                check(!planned.isEmpty(), "弯坡计划为空 da=" + da + " db=" + db);
                check(!planned.containsKey(a) && !planned.containsKey(s.b()), "弯坡计划包含节点锚点");
                for (BlockPos p : planned.keySet()) {
                    check(p.getX() >= -100 && p.getX() <= 100, "弯坡横向离奇 " + p);
                    check(p.getY() >= 40 && p.getY() <= 90, "弯坡竖向离奇 " + p);
                    check(p.getZ() >= -100 && p.getZ() <= 100, "弯坡纵向离奇 " + p);
                }
            }
        }
        System.out.println("curved/banked/y-grade plan sweep passed (da×db×bank)");

        // 空模板格：无任何写入计划；不会被误判为实心。
        RoadData.Template none = new RoadData.Template("无格", 3, 3, 2, List.of());
        check(RoadPlacer.plan(segment, none).isEmpty(), "空格模板不应产生计划");
        // 单格模板：每站至多一格，按弧长采样。
        RoadData.Template one = geometry(1, 1, 1);
        var single = RoadPlacer.plan(segment, one);
        check(single.size() <= 8 && !single.isEmpty(), "单格模板计划异常: " + single.size());
        Set<BlockPos> unique = new HashSet<>(targets.keySet());
        check(unique.size() == targets.size(), "计划键重复");
        System.out.println("PASS PlacementDryRun (plan-only): straight geometry, node protection, bent/banked finite sweep, sampling bounds");
    }
}
