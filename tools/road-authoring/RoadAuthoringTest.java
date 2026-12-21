package com.hzy.lupai.client.road;

import com.hzy.lupai.road.RoadData;
import com.hzy.lupai.road.RoadStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** 仅运行逻辑与数据测试，不启动游戏或打开存档。需 -ea。 */
public class RoadAuthoringTest {
    static void selection() {
        var d = new RoadDraft();
        d.begin(new BlockPos(2, 65, -12), Direction.WEST);
        d.extend(new BlockPos(-5, 60, -11));
        d.extend(new BlockPos(3, 71, -17));
        assert d.last == null;
        d.last = new BlockPos(-2, 62, -7);
        assert d.min(BlockPos.ZERO).equals(new BlockPos(-5, 60, -17));
        assert d.max(BlockPos.ZERO).equals(new BlockPos(3, 71, -7));
        d.extend(new BlockPos(2, 76, -11));
        assert d.max(BlockPos.ZERO).getY() == 76;
        d.link(BlockPos.ZERO, 5);
        assert d.first == null && d.last == null && d.dir == 5;
        d.begin(BlockPos.ZERO, Direction.SOUTH);
        assert d.start == null && d.max(BlockPos.ZERO).equals(BlockPos.ZERO);
    }
    static void rejected(Runnable action) {
        try { action.run(); throw new AssertionError("应拒绝非法操作"); }
        catch (IllegalArgumentException expected) { /* 失败不得部分提交 */ }
    }
    static void graph() throws Exception {
        var ctor = RoadStore.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        RoadStore store = ctor.newInstance();
        BlockPos p = new BlockPos(-31, 76, 0), north = p.north(28), south = p.south(32), east = p.east(20);
        store.connect(north, p, 0, 0, "");
        store.connect(p, south, 0, 0, "");
        store.connect(p, east, 0, 18, "");
        var roads = store.snapshot().segments();
        for (BlockPos q : new BlockPos[]{north, south, east}) {
            var look = RoadDraft.center(q).subtract(RoadDraft.center(p));
            var options = RoadDraft.facing(roads, p, look, Direction.SOUTH);
            assert options.size() == 3 && RoadDraft.other(options.get(0), p).equals(q) : q;
        }
        store.edit(p, north, "", 5, 150, -4.5);
        var current = store.snapshot();
        for (var s : current.segments()) {
            assert (p.equals(s.a()) ? s.gradeA() : s.gradeB()) == -4.5;
            assert s.bank() == (s.a().equals(north) ? 5 : 0);
            assert s.radius() == (s.a().equals(north) ? 150 : 0);
        }
        rejected(() -> store.connect(p, north, 0, 0, ""));
        rejected(() -> store.connect(p, p, 0, 0, ""));
        rejected(() -> store.edit(p, north, "", 5, Double.NaN, 20));
        rejected(() -> store.edit(p, east, "不存在", 2, 60, 1));
        assert current.equals(store.snapshot());
        assert RoadData.decode(store.save(new CompoundTag())).equals(current);
        assert store.removeNode(p) && store.snapshot().segments().isEmpty();
        assert !store.removeNode(p);
    }
    public static void main(String[] args) throws Exception {
        if (!RoadAuthoringTest.class.desiredAssertionStatus()) throw new AssertionError("需 -ea");
        selection();
        graph();
        System.out.println("PASS selection, 3 exits, shared grade, segment edit, NBT, rejection, removal");
    }
}
