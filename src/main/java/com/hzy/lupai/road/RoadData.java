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
import net.minecraft.core.Direction;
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
 * 超高为 -360..360°（0 不倾斜，正值按外侧倾斜、负值反向倾斜），纵曲线半径为 0..10000 格（0 自动）。
 * 节点坡度是沿该节点自身 dir 正方向升高的百分比 -360..360；这里只原样保存，
  * 反向路段由几何层处理。模板保存完整选框（含显式空气状态），只用于外观数据，
  * 不携带方块实体 NBT；放置时是否显式放空气或忽略碰撞由几何/放置层决定。</p>
 */
public final class RoadData {

    public static final int FORMAT_VERSION = 1;
    public static final int DIR_COUNT = 24;
    public static final double BANK_MIN = -360.0;
    public static final double BANK_MAX = 360.0;
    public static final double RADIUS_MIN = 0.0;
    public static final double RADIUS_MAX = 10000.0;
    public static final double GRADE_MIN = -360.0;
    public static final double GRADE_MAX = 360.0;

    public static final int MAX_NAME_BYTES = 64;
    public static final int MAX_TEMPLATES = 1024;
    public static final int MAX_SEGMENTS = 2048;
    /** 旧版 31 位打包与旧采样限制的历史常量；新编解码不再据此拒绝大模板。 */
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
    /** 单格至少占 4 字节（旧 IntArray）；网络快照容积本身即格数上限。 */
    private static final int MAX_CODEC_CELLS = MAX_ENCODED_BYTES / Integer.BYTES;

    private RoadData() {
        throw new AssertionError();
    }

    public record Cell(int x, int y, int z, BlockState state) {
    }

    public record Template(String name, int width, int height, int length, List<Cell> cells, Direction forward) {
        public Template(String name, int width, int height, int length, List<Cell> cells) {
            this(name, width, height, length, cells, Direction.SOUTH);
        }

        public Template {
            if (forward == null || forward.getAxis().isVertical()) throw new IllegalArgumentException("模板朝向必须水平");
        }
    }

    /** a 的朝向/坡度为 dirA/gradeA，b 的朝向/坡度为 dirB/gradeB；template 空串表示无模板。 */
    public record Segment(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                          double bank, double radius, double gradeA, double gradeB, boolean singleCells,
                          java.util.Set<BlockPos> reserved, RoadCurve.RailPath rail, RoadReplaceMode replace, boolean projectedDeck, boolean gridAligned) {
        public Segment(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                       double bank, double radius, double gradeA, double gradeB, boolean singleCells,
                       java.util.Set<BlockPos> reserved, RoadCurve.RailPath rail, RoadReplaceMode replace, boolean projectedDeck) {
            this(a,b,dirA,dirB,template,bank,radius,gradeA,gradeB,singleCells,reserved,rail,replace,projectedDeck,true);
        }
        public Segment(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                       double bank, double radius, double gradeA, double gradeB, boolean singleCells,
                       java.util.Set<BlockPos> reserved, RoadCurve.RailPath rail, RoadReplaceMode replace) {
            this(a,b,dirA,dirB,template,bank,radius,gradeA,gradeB,singleCells,reserved,rail,replace,true);
        }
        public Segment {
            reserved = java.util.Set.copyOf(reserved);
            if (replace == null) replace = RoadReplaceMode.ALL;
        }
        public Segment(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                       double bank, double radius, double gradeA, double gradeB, boolean singleCells,
                       java.util.Set<BlockPos> reserved, RoadCurve.RailPath rail) {
            this(a, b, dirA, dirB, template, bank, radius, gradeA, gradeB, singleCells, reserved, rail, RoadReplaceMode.ALL);
        }
        public Segment(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                       double bank, double radius, double gradeA, double gradeB) {
            this(a, b, dirA, dirB, template, bank, radius, gradeA, gradeB, true, java.util.Set.of(), null, RoadReplaceMode.ALL);
        }
        public Segment(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                       double bank, double radius, double gradeA, double gradeB, RoadReplaceMode replace) {
            this(a, b, dirA, dirB, template, bank, radius, gradeA, gradeB, true, java.util.Set.of(), null, replace);
        }
    }

    public record Snapshot(long version, List<Template> templates, List<Segment> segments) {
    }

    /** 内部共用的节点端点属性，不进入快照。 */
    static record Endpoint(int dir, double grade) {
    }

    private record CellKey(int x, int y, int z) {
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
      * 编码模板、路段、版本全量。符合旧尺寸与格数的小模板仍写 cells（31 位打包），
      * 大模板写 cellsV2（x/y/z/p 四组并行 IntArray）；受网络快照总字节数约束。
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
        long totalCells = 0L;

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
            if (width < 1 || height < 1 || length < 1) {
                throw new IllegalArgumentException("模板尺寸必须为正整数：宽、高、长均需 ≥1");
            }
            List<Cell> cells = template.cells();
            if (cells == null || cells.isEmpty()) {
                throw new IllegalArgumentException("模板格列表不能为空");
            }
            totalCells += cells.size();
            if (totalCells > MAX_CODEC_CELLS) {
                throw new IllegalArgumentException("模板格总数超过网络快照可容纳上限");
            }

            boolean legacy = width <= MAX_TEMPLATE_WIDTH && height <= MAX_TEMPLATE_HEIGHT
                    && length <= MAX_TEMPLATE_LENGTH
                    && (long) width * height * length <= MAX_TEMPLATE_CELLS
                    && cells.size() <= MAX_TEMPLATE_CELLS;
            int[] packed = legacy ? new int[cells.size()] : null;
            int[][] columns = legacy ? null : new int[4][cells.size()];
            Set<CellKey> seen = new HashSet<>();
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
                if (!seen.add(new CellKey(x, y, z))) {
                    throw new IllegalArgumentException("模板包含重复的格坐标");
                }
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
                if (legacy) {
                    packed[i] = x | (y << POS_BITS) | (z << Z_SHIFT) | (p << PALETTE_SHIFT);
                } else {
                    columns[0][i] = x;
                    columns[1][i] = y;
                    columns[2][i] = z;
                    columns[3][i] = p;
                }
            }

            CompoundTag templateTag = new CompoundTag();
            templateTag.putString("name", name);
            templateTag.putInt("width", width);
            templateTag.putInt("height", height);
            templateTag.putInt("length", length);
            templateTag.putString("forward", template.forward().getName());
            if (legacy) {
                templateTag.put("cells", new IntArrayTag(packed));
            } else {
                CompoundTag cellsV2 = new CompoundTag();
                cellsV2.put("x", new IntArrayTag(columns[0]));
                cellsV2.put("y", new IntArrayTag(columns[1]));
                cellsV2.put("z", new IntArrayTag(columns[2]));
                cellsV2.put("p", new IntArrayTag(columns[3]));
                templateTag.put("cellsV2", cellsV2);
            }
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
            if (segment.replace() != RoadReplaceMode.ALL) segmentTag.putString("replace", segment.replace().name());
            if (segment.singleCells()) segmentTag.putBoolean("singleCells", true);
            if (segment.projectedDeck()) segmentTag.putBoolean("projectedDeck",true);
            if (segment.gridAligned()) segmentTag.putBoolean("gridAligned",true);
            if (!segment.reserved().isEmpty()) segmentTag.putLongArray("reserved", segment.reserved().stream().mapToLong(BlockPos::asLong).sorted().toArray());
            if(segment.rail()!=null) {
                var rail=segment.rail();long[] values=new long[rail.samples().size()*4];int k=0;
                for(var sample:rail.samples()) {
                    values[k++]=Double.doubleToLongBits(sample.pos().x);values[k++]=Double.doubleToLongBits(sample.pos().y);
                    values[k++]=Double.doubleToLongBits(sample.pos().z);values[k++]=Double.doubleToLongBits(sample.roll());
                }
                segmentTag.putDouble("railDistance",rail.distance());segmentTag.putLongArray("railSamples",values);
            }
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
            if (width < 1 || height < 1 || length < 1) {
                throw new IllegalArgumentException("道路模板尺寸必须为正整数：宽、高、长均需 ≥1");
            }
            boolean legacy = templateTag.contains("cells");
            boolean modern = templateTag.contains("cellsV2");
            if (legacy == modern) {
                throw new IllegalArgumentException(legacy ? "道路模板不能同时包含 cells 和 cellsV2"
                        : "道路模板缺少 cells 或 cellsV2");
            }
            List<Cell> cells = modern
                    ? decodeCellsV2(templateTag, width, height, length, palette)
                    : decodeLegacyCells(templateTag, width, height, length, palette);
            totalCells += cells.size();
            if (totalCells > MAX_CODEC_CELLS) {
                throw new IllegalArgumentException("道路模板格总数超过网络快照可容纳上限");
            }
            Direction forward = templateTag.contains("forward")
                    ? Direction.byName(readString(templateTag, "forward")) : Direction.SOUTH;
            templates.add(new Template(name, width, height, length, List.copyOf(cells), forward));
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
            RoadCurve.RailPath rail=null;
            if(segmentTag.contains("railSamples")) {
                long[] values=segmentTag.getLongArray("railSamples");
                if(values.length%4!=0 || values.length>65540)throw new IllegalArgumentException("轨道采样格式错误");
                var points=new java.util.ArrayList<RoadCurve.RailSample>();
                for(int k=0;k<values.length;k+=4)points.add(new RoadCurve.RailSample(new net.minecraft.world.phys.Vec3(
                        Double.longBitsToDouble(values[k]),Double.longBitsToDouble(values[k+1]),Double.longBitsToDouble(values[k+2])),Double.longBitsToDouble(values[k+3])));
                rail=new RoadCurve.RailPath(segmentTag.getDouble("railDistance"),points);
            }
            segments.add(new Segment(a, b, dirA, dirB, ref, bank, radius, gradeA, gradeB, segmentTag.getBoolean("singleCells"),
                    java.util.Arrays.stream(segmentTag.getLongArray("reserved")).mapToObj(BlockPos::of).collect(java.util.stream.Collectors.toSet()),
                    rail, RoadReplaceMode.parse(segmentTag.contains("replace") ? segmentTag.getString("replace") : null),segmentTag.getBoolean("projectedDeck"),segmentTag.getBoolean("gridAligned")));
        }
        return new Snapshot(version, List.copyOf(templates), List.copyOf(segments));
    }

    private static List<Cell> decodeLegacyCells(CompoundTag templateTag, int width, int height, int length,
                                                List<BlockState> palette) {
        int[] packed = readIntArray(templateTag, "cells");
        if (packed.length == 0 || packed.length > MAX_CODEC_CELLS) {
            throw new IllegalArgumentException("道路模板格数非法或超过网络快照可容纳上限");
        }
        Set<CellKey> seen = new HashSet<>();
        List<Cell> cells = new ArrayList<>(packed.length);
        for (int value : packed) {
            if (value < 0) {
                throw new IllegalArgumentException("道路模板格索引损坏");
            }
            int x = value & 0x3F;
            int y = (value >>> POS_BITS) & 0x3F;
            int z = (value >>> Z_SHIFT) & 0x7F;
            int paletteId = value >>> PALETTE_SHIFT;
            if (x >= width || y >= height || z >= length) {
                throw new IllegalArgumentException("道路模板格坐标越界");
            }
            if (paletteId >= palette.size()) {
                throw new IllegalArgumentException("道路模板格调色板索引越界");
            }
            if (!seen.add(new CellKey(x, y, z))) {
                throw new IllegalArgumentException("道路模板包含重复的格坐标");
            }
            cells.add(new Cell(x, y, z, palette.get(paletteId)));
        }
        return cells;
    }

    private static List<Cell> decodeCellsV2(CompoundTag templateTag, int width, int height, int length,
                                            List<BlockState> palette) {
        if (templateTag.contains("cellsV2", Tag.TAG_COMPOUND)) {
            CompoundTag columns = templateTag.getCompound("cellsV2");
            int[] xs = readIntArray(columns, "x");
            int[] ys = readIntArray(columns, "y");
            int[] zs = readIntArray(columns, "z");
            int[] ps = readIntArray(columns, "p");
            int count = xs.length;
            if (count == 0 || count > MAX_CODEC_CELLS) {
                throw new IllegalArgumentException("道路模板格数非法或超过网络快照可容纳上限");
            }
            if (ys.length != count || zs.length != count || ps.length != count) {
                throw new IllegalArgumentException("道路模板 cellsV2 列长度不一致");
            }
            Set<CellKey> seen = new HashSet<>();
            List<Cell> cells = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                addDecodedCell(cells, seen, xs[i], ys[i], zs[i], ps[i], width, height, length, palette);
            }
            return cells;
        }
        ListTag list = readList(templateTag, "cellsV2", MAX_CODEC_CELLS);
        if (list.isEmpty()) {
            throw new IllegalArgumentException("道路模板格列表不能为空");
        }
        Set<CellKey> seen = new HashSet<>();
        List<Cell> cells = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            CompoundTag cellTag = list.getCompound(i);
            int x = readInt(cellTag, "x");
            int y = readInt(cellTag, "y");
            int z = readInt(cellTag, "z");
            int paletteId = readInt(cellTag, "p");
            addDecodedCell(cells, seen, x, y, z, paletteId, width, height, length, palette);
        }
        return cells;
    }

    private static void addDecodedCell(List<Cell> cells, Set<CellKey> seen, int x, int y, int z, int paletteId,
                                       int width, int height, int length, List<BlockState> palette) {
        if (x < 0 || x >= width || y < 0 || y >= height || z < 0 || z >= length) {
            throw new IllegalArgumentException("道路模板格坐标越界");
        }
        if (paletteId < 0 || paletteId >= palette.size()) {
            throw new IllegalArgumentException("道路模板格调色板索引越界");
        }
        if (!seen.add(new CellKey(x, y, z))) {
            throw new IllegalArgumentException("道路模板包含重复的格坐标");
        }
        cells.add(new Cell(x, y, z, palette.get(paletteId)));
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
