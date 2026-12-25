package com.hzy.lupai.client.road;

import bili.dongsz.howtogo.road.RoadNetwork;
import bili.dongsz.howtogo.road.RoadStorage;
import com.hzy.lupai.road.RoadData.*;
import net.minecraft.core.BlockPos;
import java.util.List;

public class HowToGoTest {
    public static void main(String[] args) throws Exception {
        var n = new RoadNetwork();
        var writer = new HowToGoWriter();
        var a = new BlockPos(0, 80, 0); var b = new BlockPos(-9, 83, 34); var c = new BlockPos(-34, 86, 59);
        var first = new Segment(a,b,0,2,"T",6,250,0,8);
        var second = new Segment(b,c,2,4,"T",6,250,8,0);
        var empty = new Snapshot(0, List.of(), List.of());
        var both = new Snapshot(1, List.of(), List.of(first, second));
        assert !writer.update(n, empty, both, false);
        assert writer.update(n, empty, both, true);
        assert n.nodeCount() == 3 && n.segmentCount() == 2;
        var roads = n.segmentsSnapshot();
        assert roads.get(0).toNode() == roads.get(1).fromNode();
        for (var s : roads) assert s.name() == null && s.vertexCount() > 4 && s.fromNode() != s.toNode();
        assert !new HowToGoWriter().update(n, empty, both, true);
        var file = java.nio.file.Path.of("map-test", "test.json");
        assert RoadStorage.save(file, n);
        var copy = RoadStorage.load(file);
        assert copy.nodeCount() == 3 && copy.segmentCount() == 2;
        n.segments().iterator().next().setName("玩家命名");
        assert writer.update(n, both, empty, true);
        assert n.segmentCount() == 1 && n.nodeCount() == 2 && n.segments().iterator().next().name().equals("玩家命名");
        System.out.println("PASS HowToGo create, shared endpoint, blank name, duplicate guard, save/reload, preserve player changes");
    }
}
