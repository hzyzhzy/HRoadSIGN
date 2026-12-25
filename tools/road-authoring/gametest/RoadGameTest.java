package com.hzy.lupai.road;

import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.DecorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("lupai")
@PrefixGameTestTemplate(false)
public final class RoadGameTest {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    @GameTest(template = "road_empty", timeoutTicks = 100)
    public static void roadTransaction(GameTestHelper h) {
        var level = h.getLevel();
        var player = FakePlayerFactory.getMinecraft(level);
        var store = RoadStore.get(level);
        BlockPos a = h.absolutePos(new BlockPos(3, 2, 2)), b = a.south(6), mid = a.south(3);
        BlockPos src = a.east(4);
        level.setBlockAndUpdate(a, ModBlocks.ROAD_NODE.get().defaultBlockState());
        level.setBlockAndUpdate(b, ModBlocks.ROAD_NODE.get().defaultBlockState());
        level.setBlockAndUpdate(src, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(mid, Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity)level.getBlockEntity(mid)).setItem(2, new ItemStack(Items.EMERALD, 13));
        level.setBlockAndUpdate(mid.above(2), Blocks.DIRT.defaultBlockState());
        String name = store.capture(player, src, src.above(2), Direction.EAST);
        RoadStore draft = store.draft();
        draft.connect(a, b, 0, 0, name);
        level.setBlockAndUpdate(mid.above(2), Blocks.BEDROCK.defaultBlockState());
        check(level.getBlockState(mid.above(2)).is(Blocks.BEDROCK), "bedrock fixture");
        var index = RoadSurfaces.prepare(draft.snapshot(), null, true);
        System.out.println("ROAD_FIXTURE " + mid + " cells=" + draft.snapshot().templates().get(0).cells() + " air=" + index.air());
        for (int z = 0; z <= 6; z++) check(index.air().contains(a.south(z).above(2)), "air gap " + z);
        try {
            store.terrain.apply(level, player, store, draft);
            throw new AssertionError("bedrock accepted");
        } catch (IllegalArgumentException expected) { check(expected.getMessage().contains("不可破坏"), expected.toString()); }
        check(store.snapshot().segments().isEmpty() && level.getBlockState(mid).is(Blocks.CHEST), "partial commit");
        level.setBlockAndUpdate(mid.above(2), Blocks.DIRT.defaultBlockState());
        store.terrain.apply(level, player, store, draft);
        check(level.getBlockState(mid).is(ModBlocks.ROAD_SURFACE.get()), "road not placed");
        check(level.getBlockState(mid.above(2)).isAir(), "air not cleared");
        check(!level.getBlockState(a).getCollisionShape(level, a).isEmpty(), "node hole");
        var snapshot = RoadData.encode(store.snapshot());
        check(!snapshot.contains("RoadOriginals") && RoadData.decode(snapshot).templates().get(0).forward() == Direction.EAST, "network snapshot");
        var saved = store.save(new CompoundTag());
        check(saved.contains("RoadOriginals"), "missing terrain");
        RoadSurfaces.clear(level);
        check(!RoadSurfaces.shape(level, mid).isEmpty(), "shape reload");
        var edit = store.draft(); edit.edit(a, b, "", 0, 0, 0);
        store.terrain.apply(level, player, store, edit);
        chest(level.getBlockEntity(mid));
        check(store.terrain.undo(level, player, store), "undo edit");
        check(level.getBlockState(mid).is(ModBlocks.ROAD_SURFACE.get()), "edit undo state");
        check(store.terrain.undo(level, player, store), "undo placement");
        chest(level.getBlockEntity(mid));
        check(store.snapshot().segments().isEmpty() && level.getBlockState(mid.above(2)).is(Blocks.DIRT), "undo terrain");
        draft = store.draft(); draft.connect(a, b, 0, 0, name);
        store.terrain.apply(level, player, store, draft);
        level.setBlockAndUpdate(a, Blocks.AIR.defaultBlockState());
        chest(level.getBlockEntity(mid));
        check(store.snapshot().segments().isEmpty(), "node removal");
        System.out.println("ROAD_TRANSACTION_PASS");
        h.succeed();
    }

    @GameTest(template = "road_empty", timeoutTicks = 160)
    public static void preserveBlocksAcrossRestart(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var player = FakePlayerFactory.getMinecraft(level);
        var store = RoadStore.get(level);
        BlockPos a = h.absolutePos(new BlockPos(0, 3, 0)), b = a.south(5), src = a.east(2);
        BlockPos decorPos = a.east(1).above(1), railPos = a.west(1).above(1);
        level.setBlockAndUpdate(a, ModBlocks.ROAD_NODE.get().defaultBlockState());
        level.setBlockAndUpdate(b, ModBlocks.ROAD_NODE.get().defaultBlockState());
        level.setBlockAndUpdate(src, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(src.above(1), Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(src.above(2), Blocks.AIR.defaultBlockState());
        String name = store.capture(player, src, src.above(2), Direction.SOUTH);
        var draft = store.draft();
        draft.connect(a, b, 0, 0, name);
        store.terrain.apply(level, player, store, draft);
        BlockPos surface = null;
        for (int z = 0; z <= 6; z++) {
            BlockPos p = a.south(z);
            if (level.getBlockState(p).is(ModBlocks.ROAD_SURFACE.get())) { surface = p; break; }
        }
        check(surface != null, "保留测试没有生成路面");
        level.setBlockAndUpdate(decorPos, ModBlocks.DECOR_BLOCKS.get(14).get().defaultBlockState());
        var decorBe = level.getBlockEntity(decorPos);
        check(decorBe instanceof DecorBlockEntity, "保留测试缺少方块实体");
        ((DecorBlockEntity) decorBe).setAngle(37f);
        level.setBlockAndUpdate(railPos, ModBlocks.DECOR_BLOCKS.get(3).get().defaultBlockState()
                .setValue(DecorBlock.FACING, Direction.SOUTH));
        for (BlockPos p : new BlockPos[]{a, b, decorPos, railPos}) RoadPreservation.updateBlock(level, p);
        for (BlockPos p : new BlockPos[]{a, decorPos, railPos})
            RoadPreservation.scanChunk(level, level.getChunkAt(p));
        RoadPreservation.flush(server);
        var dim = level.dimension().location();
        check(RoadPreservation.savedAt(dim, a) != null && RoadPreservation.savedAt(dim, surface) != null, "路面未被保留记录");
        check(RoadPreservation.savedAt(dim, decorPos) != null && RoadPreservation.savedAt(dim, railPos) != null, "装饰未被保留记录");
        var savedDecorState = level.getBlockState(decorPos);
        var savedRailState = level.getBlockState(railPos);
        var savedDecorNbt = decorBe.saveWithFullMetadata();
        var beforeAbsence = store.snapshot();
        for (BlockPos p : new BlockPos[]{a, b, surface, decorPos, railPos}) {
            var chunk = level.getChunkAt(p);
            chunk.removeBlockEntity(p);
            chunk.setBlockState(p, Blocks.AIR.defaultBlockState(), false);
            check(level.getBlockState(p).isAir(), "模拟卸载清除失败 " + p);
        }
        var graph = store.draft();
        graph.restoreSegments(beforeAbsence.segments());
        store.publish(graph);
        RoadSurfaces.clear(level);
        RoadPreservation.load(server);
        RoadPreservation.restoreAll(server);
        check(level.getBlockState(a).is(ModBlocks.ROAD_NODE.get()) && level.getBlockState(b).is(ModBlocks.ROAD_NODE.get()), "道路节点未恢复");
        System.out.println("ROAD_PRESERVE_DIAG surface=" + surface + " state=" + level.getBlockState(surface)
                + " shape=" + RoadSurfaces.shape(level, surface) + " segments=" + store.snapshot().segments()
                + " saved=" + RoadPreservation.savedAt(dim, surface));
        check(level.getBlockState(surface).is(ModBlocks.ROAD_SURFACE.get()), "隐形路面方块未恢复");
        check(!RoadSurfaces.shape(level, surface).isEmpty(), "路面碰撞未恢复");
        check(level.getBlockState(decorPos).equals(savedDecorState), "装饰方块状态未恢复");
        check(level.getBlockEntity(decorPos) instanceof DecorBlockEntity restored
                && restored.getAngle() == 37f && restored.saveWithFullMetadata().equals(savedDecorNbt), "装饰方块实体 NBT 未恢复");
        check(level.getBlockState(railPos).equals(savedRailState), "护栏状态未恢复");
        check(store.snapshot().segments().size() == 1, "道路数据未恢复");
        var chunk = level.getChunkAt(railPos);
        chunk.setBlockState(railPos, Blocks.STONE.defaultBlockState(), false);
        level.setBlockAndUpdate(railPos, Blocks.STONE.defaultBlockState());
        RoadPreservation.restoreAll(server);
        check(level.getBlockState(railPos).is(Blocks.STONE), "恢复不应覆盖玩家新放置的非模组方块");
        var cleanup = store.draft();
        if (cleanup.removeNode(a)) store.terrain.apply(level, null, store, cleanup);
        System.out.println("ROAD_PRESERVE_PASS");
        h.succeed();
    }

    private static void chest(net.minecraft.world.level.block.entity.BlockEntity be) {
        check(be instanceof ChestBlockEntity c && c.getItem(2).is(Items.EMERALD) && c.getItem(2).getCount() == 13, "chest contents");
    }
}
