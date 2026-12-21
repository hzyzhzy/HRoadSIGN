package com.hzy.lupai.road;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;

/**
  * 道路模板与路段的纯数据定义，以及自包含的 NBT 编解码。
  *
  * <p>方向是 Minecraft yaw 的 15° 档位：0..23，角度 = 步 * 15°（0 为南）。
  * 超高为 0..15°（0 不倾斜，非 0 由几何层自动判外侧），纵曲线半径为 0..10000 格（0 自动）。
  * 节点坡度是沿该节点自身 dir 正方向升高的百分比 -30..30；这里只原样保存，
  * 反向路段由几何层处理。模板保存完整选框（含显式空气状态），只用于外观数据，
  * 不携带方块实体 NBT；放置时是否显式放空气或忽略碰撞由几何/放置层决定。</p>
 */
public final class RoadData {

    public static final int FORMAT_VERSION = 1;
    public static final int DIR_COUNT = 24;
    public static final double BANK_MIN = 0.0;
    public static final double BANK_MAX = 15.0;
    public static final double RADIUS_MIN = 0.0;
    public static final double RADIUS_MAX = 10000.0;
    public static final double GRADE_MIN = -30.0;
    public static final double GRADE_MAX = 30.0;

    public static final int MAX_NAME_BYTES = 64;
    public static final int MAX_TEMPLATES = 64;
    public static final int MAX_SEGMENTS = 2048;
    public static final int MAX_TEMPLATE_WIDTH = 64;
    public static final int MAX_TEMPLATE_HEIGHT = 64;
    public static final int MAX_TEMPLATE_LENGTH = 128;
    public static final int MAX_TEMPLATE_CELLS = 4096;
    public static final int MAX_TOTAL_TEMPLATE_CELLS = 16384;
    public static final int MAX_PALETTE_STATES = 4096;
    /** 编码后 CompoundTag.sizeInBytes() 上限；给 Forge 网络包留出足够余量。 */
    public static final int MAX_ENCODED_BYTES = 512 * 1024;

    private static final int POS_BITS = 6;
    private static final int DEPTH_BITS = 6;
    private static final int LENGTH_BITS = 7;
    private static final int PALETTE_BITS = 12;
    private static final int Z_SHIFT = POS_BITS + DEPTH_BITS;
    private static final int PALETTE_SHIFT = Z_SHIFT + LENGTH_BITS;

    private RoadData() {
        throw new AssertionError();
    }

    public record Cell(int x, int y, int z, BlockState state) {
    }

    public record Template(String name, int width, int height, int length, List<Cell> cells) {
    }

    /** a 的朝向/坡度为 dirA/gradeA，b 的朝向/坡度为 dirB/gradeB；template 空串表示无模板。 */
    public record Segment(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                          double bank, double radius, double gradeA, double gradeB) {
    }

    public record Snapshot(long version, List<Template> templates, List<Segment> segments) {
    }

    /** 内部共用的节点端点属性，不进入快照。 */
    static record Endpoint(int dir, double grade) {
    }

    /** 无向边键：用于拒绝自环和重复路段，不改变 Segment 中保存的 a→b 顺序。 */
    static record EdgeKey(BlockPos lo, BlockPos hi) {
        static EdgeKey of(BlockPos a, BlockPos b) {
            return comparePos(a, b) <= 0
                    ? new EdgeKey(copyPos(a), copyPos(b))
                    : new EdgeKey(copyPos(b), copyPos(a));
        }
    }

    static BlockPos copyPos(BlockPos pos) {
        return new BlockPos(pos.getX(), pos.getY(), pos.getZ());
    }

    private static int comparePos(BlockPos a, BlockPos b) {
        int c = Integer.compare(a.getX(), b.getX());
        if (c != 0) {
            return c;
        }
        c = Integer.compare(a.getY(), b.getY());
        return c != 0 ? c : Integer.compare(a.getZ(), b.getZ());
    }

    static void validateDir(int dir, String label) {
        if (dir < 0 || dir >= DIR_COUNT) {
            throw new IllegalArgumentException(label + "方向必须在 0..23 步之间（每步 15°）");
        }
    }

    static double validateRange(double value, double min, double max, String label, String unit) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(label + "必须在 " + min + ".." + max + unit + " 之间且为有限数");
        }
        return value == 0.0 ? 0.0 : value;
    }

    static String templateRef(String name) {
        return name == null ? "" : name;
    }

    static void validateTemplateName(String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("模板名称不能为空");
        }
        if (name.getBytes(StandardCharsets.UTF_8).length > MAX_NAME_BYTES) {
            throw new IllegalArgumentException("模板名称的 UTF-8 长度不能超过 " + MAX_NAME_BYTES + " 字节");
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isISOControl(c)) {
                throw new IllegalArgumentException("模板名称不能包含控制字符");
            }
        }
    }

    static Endpoint trackEndpoint(Map<BlockPos, Endpoint> nodes, BlockPos pos, int dir, double grade) {
        Endpoint old = nodes.get(pos);
        if (old != null) {
            if (old.dir() != dir) {
                throw new IllegalArgumentException("相连路段的节点朝向不一致");
            }
            if (old.grade() != grade) {
                throw new IllegalArgumentException("相连路段的节点坡度必须一致");
            }
            return old;
        }
        Endpoint endpoint = new Endpoint(dir, grade);
        nodes.put(pos, endpoint);
        return endpoint;
    }

    /**
      * 编码模板、路段、版本全量。全局方块状态调色板 + 每格 31 位打包：
      * x[6] | y[6] | z[7] | paletteIndex[12]。超过任一限额时拒绝，不截断数据。
     */
    public static CompoundTag encode(Snapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("道路快照不能为空");
        }
        if (snapshot.version() < 0L) {
            throw new IllegalArgumentException("道路数据版本不能为负数");
        }
        List<Template> templates = snapshot.templates();
        List<Segment> segments = snapshot.segments();
        if (templates == null || segments == null) {
            throw new IllegalArgumentException("道路快照的模板或路段列表不能为空");
        }
        if (templates.size() > MAX_TEMPLATES) {
            throw new IllegalArgumentException("模板数量超过上限 " + MAX_TEMPLATES);
        }
        if (segments.size() > MAX_SEGMENTS) {
            throw new IllegalArgumentException("路段数量超过上限 " + MAX_SEGMENTS);
        }

        Map<String, Integer> templateIndex = new LinkedHashMap<>();
        List<BlockState> palette = new ArrayList<>();
        Map<BlockState, Integer> paletteIndex = new HashMap<>();
        ListTag templatesOut = new ListTag();
        int totalCells = 0;

        for (Template template : templates) {
            if (template == null) {
                throw new IllegalArgumentException("模板列表不能包含空项");
            }
            String name = template.name();
            validateTemplateName(name);
            if (templateIndex.putIfAbsent(name, templateIndex.size()) != null) {
                throw new IllegalArgumentException("模板名称重复：" + name);
            }
            int width = template.width();
            int height = template.height();
            int length = template.length();
            if (width < 1 || width > MAX_TEMPLATE_WIDTH
                    || height < 1 || height > MAX_TEMPLATE_HEIGHT
                    || length < 1 || length > MAX_TEMPLATE_LENGTH) {
                throw new IllegalArgumentException("模板尺寸超出范围：宽 1..64、高 1..64、长 1..128");
            }
            long volume = (long) width * height * length;
            if (volume > MAX_TEMPLATE_CELLS) {
                throw new IllegalArgumentException("模板体积超过上限 " + MAX_TEMPLATE_CELLS + " 格");
            }
            List<Cell> cells = template.cells();
            if (cells == null || cells.isEmpty() || cells.size() > MAX_TEMPLATE_CELLS
                    || cells.size() > volume) {
                throw new IllegalArgumentException("模板格数非法或超过上限 " + MAX_TEMPLATE_CELLS);
            }
            totalCells += cells.size();
            if (totalCells > MAX_TOTAL_TEMPLATE_CELLS) {
                throw new IllegalArgumentException("全部模板总格数超过上限 " + MAX_TOTAL_TEMPLATE_CELLS);
            }

            boolean[] seen = new boolean[(int) volume];
            int[] packed = new int[cells.size()];
            for (int i = 0; i < cells.size(); i++) {
                Cell cell = cells.get(i);
                if (cell == null || cell.state() == null) {
                    throw new IllegalArgumentException("模板不能包含空项或空方块状态");
                }
                int x = cell.x();
                int y = cell.y();
                int z = cell.z();
                if (x < 0 || x >= width || y < 0 || y >= height || z < 0 || z >= length) {
                    throw new IllegalArgumentException("模板格坐标越界");
                }
                int cellIndex = x + width * (z + length * y);
                if (seen[cellIndex]) {
                    throw new IllegalArgumentException("模板包含重复的格坐标");
                }
                seen[cellIndex] = true;
                BlockState state = cell.state();
                Integer p = paletteIndex.get(state);
                if (p == null) {
                    if (palette.size() >= MAX_PALETTE_STATES) {
                        throw new IllegalArgumentException("模板材质状态种类超过上限 " + MAX_PALETTE_STATES);
                    }
                    p = palette.size();
                    palette.add(state);
                    paletteIndex.put(state, p);
                }
                packed[i] = x | (y << POS_BITS) | (z << Z_SHIFT) | (p << PALETTE_SHIFT);
            }

            CompoundTag templateTag = new CompoundTag();
            templateTag.putString("name", name);
            templateTag.putInt("width", width);
            templateTag.putInt("height", height);
            templateTag.putInt("length", length);
            templateTag.put("cells", new IntArrayTag(packed));
            templatesOut.add(templateTag);
        }

        ListTag paletteOut = new ListTag();
        for (BlockState state : palette) {
            paletteOut.add(NbtUtils.writeBlockState(state));
        }

        Map<BlockPos, Endpoint> nodes = new HashMap<>();
        Set<EdgeKey> edges = new HashSet<>();
        ListTag segmentsOut = new ListTag();
        for (Segment segment : segments) {
            if (segment == null) {
                throw new IllegalArgumentException("路段列表不能包含空项");
            }
            BlockPos a = segment.a();
            BlockPos b = segment.b();
            if (a == null || b == null) {
                throw new IllegalArgumentException("路段端点不能为空");
            }
            a = copyPos(a);
            b = copyPos(b);
            if (a.equals(b)) {
                throw new IllegalArgumentException("路段不能是自环");
            }
            validateDir(segment.dirA(), "起点");
            validateDir(segment.dirB(), "终点");
            String ref = templateRef(segment.template());
            int refIndex = -1;
            if (!ref.isEmpty()) {
                Integer index = templateIndex.get(ref);
                if (index == null) {
                    throw new IllegalArgumentException("路段引用了不存在的模板：" + ref);
                }
                refIndex = index;
            }
            double bank = validateRange(segment.bank(), BANK_MIN, BANK_MAX, "超高", "°");
            double radius = validateRange(segment.radius(), RADIUS_MIN, RADIUS_MAX, "纵曲线半径", " 格");
            double gradeA = validateRange(segment.gradeA(), GRADE_MIN, GRADE_MAX, "起点坡度", "%");
            double gradeB = validateRange(segment.gradeB(), GRADE_MIN, GRADE_MAX, "终点坡度", "%");
            if (!edges.add(EdgeKey.of(a, b))) {
                throw new IllegalArgumentException("同一对节点之间不能有重复路段");
            }
            trackEndpoint(nodes, a, segment.dirA(), gradeA);
            trackEndpoint(nodes, b, segment.dirB(), gradeB);

            CompoundTag segmentTag = new CompoundTag();
            segmentTag.put("a", new IntArrayTag(new int[]{a.getX(), a.getY(), a.getZ()}));
            segmentTag.put("b", new IntArrayTag(new int[]{b.getX(), b.getY(), b.getZ()}));
            segmentTag.putByte("dirA", (byte) segment.dirA());
            segmentTag.putByte("dirB", (byte) segment.dirB());
            segmentTag.putInt("template", refIndex);
            segmentTag.putDouble("bank", bank);
            segmentTag.putDouble("radius", radius);
            segmentTag.putDouble("gradeA", gradeA);
            segmentTag.putDouble("gradeB", gradeB);
            segmentsOut.add(segmentTag);
        }

        CompoundTag root = new CompoundTag();
        root.putInt("fmt", FORMAT_VERSION);
        root.putLong("version", snapshot.version());
        root.put("palette", paletteOut);
        root.put("templates", templatesOut);
        root.put("segments", segmentsOut);
        if (root.sizeInBytes() > MAX_ENCODED_BYTES) {
            throw new IllegalArgumentException("道路快照编码 " + root.sizeInBytes()
                    + " 字节，超过上限 " + MAX_ENCODED_BYTES + " 字节");
        }
        return root;
    }

    /** 只接受本格式的完整快照；结构、类型、数值、引用、尺寸和编码大小全部校验后才返回。 */
    @SuppressWarnings("deprecation")
    public static Snapshot decode(CompoundTag root) {
        if (root == null) {
            throw new IllegalArgumentException("道路数据不能为空");
        }
        if (root.sizeInBytes() > MAX_ENCODED_BYTES) {
            throw new IllegalArgumentException("道路数据超过大小上限 " + MAX_ENCODED_BYTES + " 字节");
        }
        int format = readInt(root, "fmt");
        if (format != FORMAT_VERSION) {
            throw new IllegalArgumentException("不支持的道路数据格式版本：" + format);
        }
        long version = readLong(root, "version");
        if (version < 0L) {
            throw new IllegalArgumentException("道路数据版本不能为负数");
        }

        ListTag paletteTag = readList(root, "palette", MAX_PALETTE_STATES);
        List<BlockState> palette = new ArrayList<>(paletteTag.size());
        Set<BlockState> seenStates = new HashSet<>();
        for (int i = 0; i < paletteTag.size(); i++) {
            CompoundTag stateTag = paletteTag.getCompound(i);
            String stateName = readString(stateTag, "Name");
            ResourceLocation stateId = ResourceLocation.tryParse(stateName);
            if (stateId == null || BuiltInRegistries.BLOCK.getOptional(stateId).isEmpty()) {
                throw new IllegalArgumentException("道路模板方块状态未知：" + stateName);
            }
            BlockState state;
            try {
                state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), stateTag);
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException("道路模板方块状态无法解析", ex);
            }
            if (state == null) {
                throw new IllegalArgumentException("道路模板方块状态为空");
            }
            if (!seenStates.add(state)) {
                throw new IllegalArgumentException("道路模板调色板包含重复状态");
            }
            palette.add(state);
        }

        ListTag templatesTag = readList(root, "templates", MAX_TEMPLATES);
        List<Template> templates = new ArrayList<>(templatesTag.size());
        Set<String> names = new LinkedHashSet<>();
        int totalCells = 0;
        for (int ti = 0; ti < templatesTag.size(); ti++) {
            CompoundTag templateTag = templatesTag.getCompound(ti);
            String name = readString(templateTag, "name");
            validateTemplateName(name);
            if (!names.add(name)) {
                throw new IllegalArgumentException("道路数据包含重复模板名称：" + name);
            }
            int width = readInt(templateTag, "width");
            int height = readInt(templateTag, "height");
            int length = readInt(templateTag, "length");
            if (width < 1 || width > MAX_TEMPLATE_WIDTH
                    || height < 1 || height > MAX_TEMPLATE_HEIGHT
                    || length < 1 || length > MAX_TEMPLATE_LENGTH) {
                throw new IllegalArgumentException("道路模板尺寸超出范围");
            }
            long volume = (long) width * height * length;
            if (volume > MAX_TEMPLATE_CELLS) {
                throw new IllegalArgumentException("道路模板体积超过上限 " + MAX_TEMPLATE_CELLS + " 格");
            }
            int[] packed = readIntArray(templateTag, "cells");
            if (packed.length == 0 || packed.length > MAX_TEMPLATE_CELLS || packed.length > volume) {
                throw new IllegalArgumentException("道路模板格数非法或超过上限");
            }
            totalCells += packed.length;
            if (totalCells > MAX_TOTAL_TEMPLATE_CELLS) {
                throw new IllegalArgumentException("道路模板总格数超过上限 " + MAX_TOTAL_TEMPLATE_CELLS);
            }
            boolean[] seen = new boolean[(int) volume];
            List<Cell> cells = new ArrayList<>(packed.length);
            for (int value : packed) {
                if (value < 0) {
                    throw new IllegalArgumentException("道路模板格索引损坏");
                }
                int x = value & 0x3F;
                int y = (value >>> POS_BITS) & 0x3F;
                int z = (value >>> Z_SHIFT) & 0x7F;
                int paletteId = value >>> PALETTE_SHIFT;
                if (x >= width || y >= height || z >= length || paletteId >= palette.size()) {
                    throw new IllegalArgumentException("道路模板格索引越界");
                }
                int cellIndex = x + width * (z + length * y);
                if (seen[cellIndex]) {
                    throw new IllegalArgumentException("道路模板包含重复的格坐标");
                }
                seen[cellIndex] = true;
                cells.add(new Cell(x, y, z, palette.get(paletteId)));
            }
            templates.add(new Template(name, width, height, length, List.copyOf(cells)));
        }

        ListTag segmentsTag = readList(root, "segments", MAX_SEGMENTS);
        List<Segment> segments = new ArrayList<>(segmentsTag.size());
        Map<BlockPos, Endpoint> nodes = new HashMap<>();
        Set<EdgeKey> edges = new HashSet<>();
        for (int si = 0; si < segmentsTag.size(); si++) {
            CompoundTag segmentTag = segmentsTag.getCompound(si);
            int[] aArray = readIntArray(segmentTag, "a");
            int[] bArray = readIntArray(segmentTag, "b");
            if (aArray.length != 3 || bArray.length != 3) {
                throw new IllegalArgumentException("道路路段端点坐标数组长度必须为 3");
            }
            BlockPos a = new BlockPos(aArray[0], aArray[1], aArray[2]);
            BlockPos b = new BlockPos(bArray[0], bArray[1], bArray[2]);
            if (a.equals(b)) {
                throw new IllegalArgumentException("道路数据不能包含自环路段");
            }
            int dirA = readByte(segmentTag, "dirA") & 0xFF;
            int dirB = readByte(segmentTag, "dirB") & 0xFF;
            validateDir(dirA, "起点");
            validateDir(dirB, "终点");
            int refIndex = readInt(segmentTag, "template");
            String ref;
            if (refIndex == -1) {
                ref = "";
            } else if (refIndex >= 0 && refIndex < templates.size()) {
                ref = templates.get(refIndex).name();
            } else {
                throw new IllegalArgumentException("道路路段的模板引用索引越界");
            }
            double bank = validateRange(readDouble(segmentTag, "bank"), BANK_MIN, BANK_MAX, "超高", "°");
            double radius = validateRange(readDouble(segmentTag, "radius"), RADIUS_MIN, RADIUS_MAX, "纵曲线半径", " 格");
            double gradeA = validateRange(readDouble(segmentTag, "gradeA"), GRADE_MIN, GRADE_MAX, "起点坡度", "%");
            double gradeB = validateRange(readDouble(segmentTag, "gradeB"), GRADE_MIN, GRADE_MAX, "终点坡度", "%");
            if (!edges.add(EdgeKey.of(a, b))) {
                throw new IllegalArgumentException("道路数据包含重复路段");
            }
            trackEndpoint(nodes, a, dirA, gradeA);
            trackEndpoint(nodes, b, dirB, gradeB);
            segments.add(new Segment(a, b, dirA, dirB, ref, bank, radius, gradeA, gradeB));
        }
        return new Snapshot(version, List.copyOf(templates), List.copyOf(segments));
    }

    private static Tag requireType(CompoundTag tag, String key, int type) {
        if (!tag.contains(key, type)) {
            throw new IllegalArgumentException("道路数据字段缺失或类型错误：" + key);
        }
        return tag.get(key);
    }

    private static int readInt(CompoundTag tag, String key) {
        return ((net.minecraft.nbt.IntTag) requireType(tag, key, Tag.TAG_INT)).getAsInt();
    }

    private static byte readByte(CompoundTag tag, String key) {
        return ((net.minecraft.nbt.ByteTag) requireType(tag, key, Tag.TAG_BYTE)).getAsByte();
    }

    private static long readLong(CompoundTag tag, String key) {
        return ((net.minecraft.nbt.LongTag) requireType(tag, key, Tag.TAG_LONG)).getAsLong();
    }

    private static double readDouble(CompoundTag tag, String key) {
        return ((net.minecraft.nbt.DoubleTag) requireType(tag, key, Tag.TAG_DOUBLE)).getAsDouble();
    }

    private static String readString(CompoundTag tag, String key) {
        return ((net.minecraft.nbt.StringTag) requireType(tag, key, Tag.TAG_STRING)).getAsString();
    }

    private static int[] readIntArray(CompoundTag tag, String key) {
        return ((IntArrayTag) requireType(tag, key, Tag.TAG_INT_ARRAY)).getAsIntArray();
    }

    private static ListTag readList(CompoundTag tag, String key, int limit) {
        ListTag list = (ListTag) requireType(tag, key, Tag.TAG_LIST);
        if (list.size() > limit) {
            throw new IllegalArgumentException("道路数据列表超过上限：" + key + "（最多 " + limit + " 项）");
        }
        if (list.getElementType() != Tag.TAG_END && list.getElementType() != Tag.TAG_COMPOUND) {
            throw new IllegalArgumentException("道路数据列表元素类型错误：" + key);
        }
        return list;
    }
}
