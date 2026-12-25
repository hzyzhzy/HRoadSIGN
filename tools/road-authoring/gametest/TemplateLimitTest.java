package com.hzy.lupai.road;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("lupai")
@PrefixGameTestTemplate(false)
public final class TemplateLimitTest {
    private TemplateLimitTest() {
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static void rejects(Runnable action, String reason) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage() != null && !expected.getMessage().isBlank(), reason + " 缺少中文错误提示");
            return;
        }
        throw new AssertionError(reason + " 未被拒绝");
    }

    private static void rejectsDecode(CompoundTag bad, String reason) {
        rejects(() -> RoadData.decode(bad), reason);
    }

    private static ListTag templatesOf(CompoundTag encoded) {
        return encoded.getList("templates", Tag.TAG_COMPOUND);
    }

    private static void setCell(CompoundTag encoded, String column, int cell, int value) {
        CompoundTag columns = templatesOf(encoded).getCompound(0).getCompound("cellsV2");
        int[] values = columns.getIntArray(column);
        values[cell] = value;
        columns.put(column, new IntArrayTag(values));
    }

    private static RoadData.Cell cell(int x, int y, int z, BlockState state) {
        return new RoadData.Cell(x, y, z, state);
    }

    @GameTest(template = "road_empty", timeoutTicks = 200)
    public static void largeTemplateRoundTrip(GameTestHelper helper) {
        runLargeTemplateRoundTrip();
        helper.succeed();
    }

    static void runLargeTemplateRoundTrip() {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.WEST)
                .setValue(StairBlock.HALF, Half.TOP)
                .setValue(StairBlock.SHAPE, StairsShape.OUTER_RIGHT)
                .setValue(StairBlock.WATERLOGGED, true);

        int width = 130;
        int height = 2;
        int length = 20;
        List<RoadData.Cell> dense = new ArrayList<>(width * height * length);
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    int mode = (x + y * 3 + z * 5) & 3;
                    dense.add(cell(x, y, z, mode == 0 ? air : mode == 1 ? stone : mode == 2 ? planks : stairs));
                }
            }
        }
        check(dense.size() == 5200, "测试模板应同时超过旧宽度和旧单模板格数");
        RoadData.Template large = new RoadData.Template("大尺寸多格模板", width, height, length, dense, Direction.EAST);

        int sparseWidth = 257;
        int sparseHeight = 130;
        int sparseLength = 513;
        RoadData.Template sparse = new RoadData.Template("超旧尺寸稀疏模板", sparseWidth, sparseHeight, sparseLength,
                List.of(cell(0, 0, 0, air), cell(256, 0, 0, stone), cell(0, 129, 0, planks),
                        cell(0, 0, 512, stairs), cell(256, 129, 512, air), cell(128, 64, 256, stone)),
                Direction.WEST);

        List<RoadData.Cell> smallCells = new ArrayList<>();
        for (int y = 0; y < 2; y++) {
            for (int z = 0; z < 2; z++) {
                for (int x = 0; x < 2; x++) {
                    smallCells.add(cell(x, y, z, (x + y + z) % 3 == 0 ? air : (x + z) % 2 == 0 ? stone : planks));
                }
            }
        }
        RoadData.Template small = new RoadData.Template("同快照小模板", 2, 2, 2, smallCells, Direction.NORTH);
        RoadData.Snapshot snapshot = new RoadData.Snapshot(41L, List.of(large, sparse, small), List.of());
        CompoundTag encoded = RoadData.encode(snapshot);
        ListTag templates = templatesOf(encoded);
        check(templates.size() == 3, "模板数量");
        for (int i = 0; i < 2; i++) {
            CompoundTag tag = templates.getCompound(i);
            check(tag.contains("cellsV2", Tag.TAG_COMPOUND) && !tag.contains("cells"),
                    "超过旧限制的模板应只写 cellsV2，序号=" + i);
        }
        check(templates.getCompound(0).getCompound("cellsV2").getIntArray("x").length == dense.size(),
                "大模板格数");
        check(templates.getCompound(2).contains("cells", Tag.TAG_INT_ARRAY)
                && !templates.getCompound(2).contains("cellsV2"), "小模板应沿用旧 cells");
        check(encoded.sizeInBytes() <= RoadData.MAX_ENCODED_BYTES, "编码应满足网络快照总大小");
        RoadData.Snapshot decoded = RoadData.decode(encoded);
        check(decoded.equals(snapshot), "大尺寸、大格数、混合快照往返");
        check(decoded.templates().get(0).cells().get(dense.size() - 1).state().equals(stairs),
                "完整 BlockState 属性应保留");
        check(decoded.templates().get(2).forward() == Direction.NORTH, "旧格式小模板 forward 往返");
        System.out.println("TEMPLATE_LIMIT_LARGE_PASS cells=" + dense.size() + " bytes=" + encoded.sizeInBytes());
    }

    @GameTest(template = "road_empty", timeoutTicks = 200)
    public static void legacyAndTotalCells(GameTestHelper helper) {
        runLegacyAndTotalCells();
        helper.succeed();
    }

    static void runLegacyAndTotalCells() {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        List<RoadData.Template> many = new ArrayList<>();
        for (int t = 0; t < 5; t++) {
            List<RoadData.Cell> cells = new ArrayList<>(4096);
            for (int z = 0; z < 64; z++) {
                for (int x = 0; x < 64; x++) {
                    cells.add(cell(x, 0, z, ((x + z + t) & 1) == 0 ? air : stone));
                }
            }
            many.add(new RoadData.Template("小模板组 " + (t + 1), 64, 1, 64, cells, Direction.SOUTH));
        }
        RoadData.Snapshot snapshot = new RoadData.Snapshot(77L, many, List.of());
        CompoundTag encoded = RoadData.encode(snapshot);
        ListTag templates = templatesOf(encoded);
        for (int i = 0; i < templates.size(); i++) {
            CompoundTag tag = templates.getCompound(i);
            check(tag.contains("cells", Tag.TAG_INT_ARRAY) && !tag.contains("cellsV2"), "小模板应写旧 cells");
        }
        check(encoded.sizeInBytes() <= RoadData.MAX_ENCODED_BYTES, "总格数超旧限但仍应满足快照字节上限");
        RoadData.Snapshot decoded = RoadData.decode(encoded);
        check(decoded.equals(snapshot), "总格数超过旧 16384 的多模板往返");
        int total = decoded.templates().stream().mapToInt(t -> t.cells().size()).sum();
        check(total == 20480 && total > RoadData.MAX_TOTAL_TEMPLATE_CELLS, "总格数应超过旧上限");

        List<RoadData.Cell> smallCells = new ArrayList<>();
        for (int y = 0; y < 2; y++) {
            for (int z = 0; z < 2; z++) {
                for (int x = 0; x < 2; x++) {
                    smallCells.add(cell(x, y, z, (x + y + z) % 2 == 0 ? air : stone));
                }
            }
        }
        RoadData.Template small = new RoadData.Template("旧存档小模板", 2, 2, 2, smallCells, Direction.SOUTH);
        RoadData.Snapshot oldSnapshot = new RoadData.Snapshot(7L, List.of(small), List.of());
        CompoundTag oldSave = RoadData.encode(oldSnapshot).copy();
        ListTag oldTemplates = templatesOf(oldSave);
        CompoundTag oldTemplate = oldTemplates.getCompound(0);
        check(oldTemplate.contains("cells", Tag.TAG_INT_ARRAY) && !oldTemplate.contains("cellsV2"),
                "旧存档应使用 cells IntArray");
        oldTemplate.remove("forward");
        check(RoadData.decode(oldSave).equals(oldSnapshot), "缺 forward 的旧 cells 存档应可读取并默认 SOUTH");
        System.out.println("TEMPLATE_LIMIT_LEGACY_PASS totalCells=" + total + " bytes=" + encoded.sizeInBytes());
    }

    @GameTest(template = "road_empty", timeoutTicks = 200)
    public static void malformedCellsRejected(GameTestHelper helper) {
        runMalformedCellsRejected();
        helper.succeed();
    }

    static void runMalformedCellsRejected() {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        RoadData.Template large = new RoadData.Template("校验大模板", 65, 1, 1,
                List.of(cell(0, 0, 0, air), cell(64, 0, 0, stone)), Direction.SOUTH);
        CompoundTag encoded = RoadData.encode(new RoadData.Snapshot(1L, List.of(large), List.of()));
        check(templatesOf(encoded).getCompound(0).contains("cellsV2", Tag.TAG_COMPOUND), "校验用模板应写 cellsV2");
        RoadData.Snapshot expected = new RoadData.Snapshot(1L, List.of(large), List.of());
        check(RoadData.decode(encoded).equals(expected), "大模板校验基准往返");

        CompoundTag listVariant = encoded.copy();
        CompoundTag columns = templatesOf(listVariant).getCompound(0).getCompound("cellsV2");
        int[] xs = columns.getIntArray("x");
        int[] ys = columns.getIntArray("y");
        int[] zs = columns.getIntArray("z");
        int[] ps = columns.getIntArray("p");
        ListTag listed = new ListTag();
        for (int i = 0; i < xs.length; i++) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("x", xs[i]);
            entry.putInt("y", ys[i]);
            entry.putInt("z", zs[i]);
            entry.putInt("p", ps[i]);
            listed.add(entry);
        }
        templatesOf(listVariant).getCompound(0).put("cellsV2", listed);
        check(RoadData.decode(listVariant).equals(expected), "cellsV2 的 Compound 列表写法应兼容读取");

        CompoundTag bad = encoded.copy();
        setCell(bad, "x", 0, 65);
        rejectsDecode(bad, "x 越界");
        bad = encoded.copy();
        setCell(bad, "x", 0, -1);
        rejectsDecode(bad, "x 负数");
        bad = encoded.copy();
        setCell(bad, "y", 0, 1);
        rejectsDecode(bad, "y 越界");
        bad = encoded.copy();
        setCell(bad, "z", 0, 1);
        rejectsDecode(bad, "z 越界");
        bad = encoded.copy();
        setCell(bad, "x", 1, 0);
        rejectsDecode(bad, "重复格坐标");
        bad = encoded.copy();
        setCell(bad, "p", 0, 2);
        rejectsDecode(bad, "调色板索引越界");
        bad = encoded.copy();
        setCell(bad, "p", 0, -1);
        rejectsDecode(bad, "调色板索引负数");
        bad = encoded.copy();
        CompoundTag shortColumns = templatesOf(bad).getCompound(0).getCompound("cellsV2");
        shortColumns.put("y", new IntArrayTag(new int[]{0}));
        rejectsDecode(bad, "cellsV2 列长度不一致");
        bad = encoded.copy();
        templatesOf(bad).getCompound(0).put("cells", new IntArrayTag(new int[]{0}));
        rejectsDecode(bad, "新旧字段同时存在");
        bad = encoded.copy();
        templatesOf(bad).getCompound(0).remove("cellsV2");
        rejectsDecode(bad, "新旧字段都缺失");

        RoadData.Template legacy = new RoadData.Template("校验旧模板", 2, 1, 1,
                List.of(cell(0, 0, 0, air), cell(1, 0, 0, stone)), Direction.SOUTH);
        CompoundTag old = RoadData.encode(new RoadData.Snapshot(1L, List.of(legacy), List.of()));
        check(templatesOf(old).getCompound(0).contains("cells", Tag.TAG_INT_ARRAY), "旧模板校验基准");
        bad = old.copy();
        int[] packed = templatesOf(bad).getCompound(0).getIntArray("cells");
        packed[1] = packed[0];
        templatesOf(bad).getCompound(0).put("cells", new IntArrayTag(packed));
        rejectsDecode(bad, "旧格式重复格坐标");
        bad = old.copy();
        packed = templatesOf(bad).getCompound(0).getIntArray("cells");
        packed[1] = (packed[1] & ~0x3F) | 3;
        templatesOf(bad).getCompound(0).put("cells", new IntArrayTag(packed));
        rejectsDecode(bad, "旧格式坐标越界");
        bad = old.copy();
        packed = templatesOf(bad).getCompound(0).getIntArray("cells");
        packed[0] = (packed[0] & 0x7FFFF) | (4095 << 19);
        templatesOf(bad).getCompound(0).put("cells", new IntArrayTag(packed));
        rejectsDecode(bad, "旧格式调色板索引越界");
        System.out.println("TEMPLATE_LIMIT_INVALID_PASS");
    }
}
