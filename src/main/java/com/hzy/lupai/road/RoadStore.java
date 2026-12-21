package com.hzy.lupai.road;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

/**
  * 分维度的道路模板与路段存储。每次成功修改都整份替换内存索引，
  * 先校验并编码候选快照，通过后才递增版本和调用 setDirty，失败不留半成品。
 */
public final class RoadStore extends SavedData {

    private static final String DATA_NAME = "lupai_road_data";
    private static final String AUTO_NAME_PREFIX = "道路模板 ";

    private ServerLevel level;
    private long version;
    private LinkedHashMap<String, RoadData.Template> templates = new LinkedHashMap<>();
    private LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> segments = new LinkedHashMap<>();
    private LinkedHashMap<BlockPos, RoadData.Endpoint> nodes = new LinkedHashMap<>();

    private RoadStore() {
    }

    private RoadStore(CompoundTag tag) {
        RoadData.Snapshot snapshot = RoadData.decode(tag);
        version = snapshot.version();
        for (RoadData.Template template : snapshot.templates()) {
            templates.put(template.name(), template);
        }
        for (RoadData.Segment segment : snapshot.segments()) {
            segments.put(RoadData.EdgeKey.of(segment.a(), segment.b()), segment);
            nodes.put(segment.a(), new RoadData.Endpoint(segment.dirA(), segment.gradeA()));
            nodes.put(segment.b(), new RoadData.Endpoint(segment.dirB(), segment.gradeB()));
        }
    }

    /** 每个维度各自一份；首次访问自动从该维度的存档数据加载，无需额外 init。 */
    public static RoadStore get(ServerLevel level) {
        if (level == null) {
            throw new IllegalArgumentException("服务器世界不能为空");
        }
        RoadStore store = level.getDataStorage().computeIfAbsent(RoadStore::new, RoadStore::new, DATA_NAME);
        store.level = level;
        return store;
    }

    public synchronized RoadData.Snapshot snapshot() {
        return new RoadData.Snapshot(version, List.copyOf(templates.values()), List.copyOf(segments.values()));
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag) {
        CompoundTag encoded = RoadData.encode(snapshot());
        CompoundTag out = tag == null ? new CompoundTag() : tag;
        for (String key : encoded.getAllKeys()) {
            out.put(key, encoded.get(key).copy());
        }
        return out;
    }

    private void commit(LinkedHashMap<String, RoadData.Template> nextTemplates,
                        LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> nextSegments,
                        LinkedHashMap<BlockPos, RoadData.Endpoint> nextNodes) {
        if (version == Long.MAX_VALUE) {
            throw new IllegalArgumentException("道路数据版本号已达上限");
        }
        RoadData.Snapshot candidate = new RoadData.Snapshot(version + 1L,
                List.copyOf(nextTemplates.values()), List.copyOf(nextSegments.values()));
        RoadData.encode(candidate);
        templates = nextTemplates;
        segments = nextSegments;
        nodes = nextNodes;
        version = candidate.version();
        setDirty();
    }

    /**
      * 采样闭合长方体选区（含 min/max）。forward 是玩家的水平朝向，也即模板局部 +Z；
      * 局部 +X 为玩家右侧，+Y 向上。保留完整选框尺寸和全部格（含显式空气状态，
      * 供放置层在隧道内部等位置显式放空气；全空气模板也允许保存）。
      * 每格保存完整 BlockState（包含鱼骨等只做外观的模组状态；
      * 不读取/复制任何方块实体 NBT）。
      * 整个选区必须位于世界高度范围内且区块已加载。返回自动生成的中文模板名。
     */
    public synchronized String capture(ServerPlayer player, BlockPos min, BlockPos max, Direction forward) {
        if (player == null) {
            throw new IllegalArgumentException("采样玩家不能为空");
        }
        if (level == null || player.serverLevel() != level) {
            throw new IllegalArgumentException("采样玩家必须位于当前服务器维度");
        }
        if (min == null || max == null) {
            throw new IllegalArgumentException("模板选区角点不能为空");
        }
        if (forward == null || forward.getAxis().isVertical()) {
            throw new IllegalArgumentException("模板朝向必须是玩家水平朝向（东南西北）");
        }
        if (templates.size() >= RoadData.MAX_TEMPLATES) {
            throw new IllegalArgumentException("模板数量已达上限 " + RoadData.MAX_TEMPLATES);
        }

        int worldMinX = Math.min(min.getX(), max.getX());
        int worldMaxX = Math.max(min.getX(), max.getX());
        int worldMinY = Math.min(min.getY(), max.getY());
        int worldMaxY = Math.max(min.getY(), max.getY());
        int worldMinZ = Math.min(min.getZ(), max.getZ());
        int worldMaxZ = Math.max(min.getZ(), max.getZ());
        long spanX = (long) worldMaxX - worldMinX + 1L;
        long spanY = (long) worldMaxY - worldMinY + 1L;
        long spanZ = (long) worldMaxZ - worldMinZ + 1L;
        Direction right = forward.getClockWise();
        long width = right.getAxis() == Direction.Axis.X ? spanX : spanZ;
        long length = forward.getAxis() == Direction.Axis.X ? spanX : spanZ;
        long height = spanY;

        if (width > RoadData.MAX_TEMPLATE_WIDTH || height > RoadData.MAX_TEMPLATE_HEIGHT
                || length > RoadData.MAX_TEMPLATE_LENGTH) {
            throw new IllegalArgumentException("模板选区超过尺寸上限：宽 " + RoadData.MAX_TEMPLATE_WIDTH
                    + "、高 " + RoadData.MAX_TEMPLATE_HEIGHT + "、长 " + RoadData.MAX_TEMPLATE_LENGTH + " 格");
        }
        long volume = width * height * length;
        if (volume > RoadData.MAX_TEMPLATE_CELLS) {
            throw new IllegalArgumentException("模板选区体积 " + volume + " 格，超过上限 "
                    + RoadData.MAX_TEMPLATE_CELLS + " 格");
        }
        if (worldMinY < level.getMinBuildHeight() || worldMaxY >= level.getMaxBuildHeight()) {
            throw new IllegalArgumentException("模板选区超出世界高度范围");
        }

        int stepX = right.getStepX() != 0 ? right.getStepX() : forward.getStepX();
        int stepZ = right.getStepZ() != 0 ? right.getStepZ() : forward.getStepZ();
        int baseX = stepX > 0 ? worldMinX : worldMaxX;
        int baseZ = stepZ > 0 ? worldMinZ : worldMaxZ;
        int w = (int) width;
        int h = (int) height;
        int l = (int) length;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int z = 0; z < l; z++) {
            for (int x = 0; x < w; x++) {
                int wx = baseX + right.getStepX() * x + forward.getStepX() * z;
                int wz = baseZ + right.getStepZ() * x + forward.getStepZ() * z;
                cursor.set(wx, worldMinY, wz);
                if (!level.isLoaded(cursor)) {
                    throw new IllegalArgumentException("模板选区包含未加载的区块，请先靠近并等待区块加载");
                }
            }
        }

        List<RoadData.Cell> cells = new ArrayList<>((int) volume);
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    int wx = baseX + right.getStepX() * x + forward.getStepX() * z;
                    int wz = baseZ + right.getStepZ() * x + forward.getStepZ() * z;
                    cursor.set(wx, worldMinY + y, wz);
                    BlockState state = level.getBlockState(cursor);
                    if (state == null) {
                        throw new IllegalArgumentException("读取模板方块状态失败");
                    }
                    cells.add(new RoadData.Cell(x, y, z, state));
                }
            }
        }
        long totalCells = cells.size();
        for (RoadData.Template template : templates.values()) {
            totalCells += template.cells().size();
        }
        if (totalCells > RoadData.MAX_TOTAL_TEMPLATE_CELLS) {
            throw new IllegalArgumentException("全部模板总格数将超过上限 " + RoadData.MAX_TOTAL_TEMPLATE_CELLS);
        }

        String name = nextTemplateName();
        RoadData.validateTemplateName(name);
        RoadData.Template template = new RoadData.Template(name, w, h, l, List.copyOf(cells));
        LinkedHashMap<String, RoadData.Template> nextTemplates = new LinkedHashMap<>(templates);
        nextTemplates.put(name, template);
        commit(nextTemplates, segments, nodes);
        return name;
    }

    public synchronized void connect(BlockPos a, BlockPos b, int dirA, int dirB, String template) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("路段端点不能为空");
        }
        BlockPos pa = RoadData.copyPos(a);
        BlockPos pb = RoadData.copyPos(b);
        if (pa.equals(pb)) {
            throw new IllegalArgumentException("不能连接自环：路段两端不能是同一节点");
        }
        RoadData.validateDir(dirA, "起点");
        RoadData.validateDir(dirB, "终点");
        String ref = checkedTemplateRef(template);
        RoadData.EdgeKey key = RoadData.EdgeKey.of(pa, pb);
        if (segments.containsKey(key)) {
            throw new IllegalArgumentException("这两点之间已有路段，不能重复连接");
        }
        if (segments.size() >= RoadData.MAX_SEGMENTS) {
            throw new IllegalArgumentException("路段总数已达上限 " + RoadData.MAX_SEGMENTS);
        }
        RoadData.Endpoint oldA = nodes.get(pa);
        RoadData.Endpoint oldB = nodes.get(pb);
        if (oldA != null && oldA.dir() != dirA) {
            throw new IllegalArgumentException("起点节点朝向与已有路段不一致，不能连接");
        }
        if (oldB != null && oldB.dir() != dirB) {
            throw new IllegalArgumentException("终点节点朝向与已有路段不一致，不能连接");
        }
        double gradeA = oldA == null ? 0.0 : oldA.grade();
        double gradeB = oldB == null ? 0.0 : oldB.grade();

        LinkedHashMap<BlockPos, RoadData.Endpoint> nextNodes = new LinkedHashMap<>(nodes);
        if (oldA == null) {
            nextNodes.put(pa, new RoadData.Endpoint(dirA, gradeA));
        }
        if (oldB == null) {
            nextNodes.put(pb, new RoadData.Endpoint(dirB, gradeB));
        }
        LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> nextSegments = new LinkedHashMap<>(segments);
        nextSegments.put(key, new RoadData.Segment(pa, pb, dirA, dirB, ref,
                0.0, 0.0, gradeA, gradeB));
        commit(templates, nextSegments, nextNodes);
    }

    /**
      * 编辑 node→other 面对的路段：模板、超高、纵曲线半径只改这一段；
      * grade 是 node 的坡度，同步写入 node 的所有相连段。不反转端点或坡度。
     */
    public synchronized void edit(BlockPos node, BlockPos other, String template,
                                  double bank, double radius, double grade) {
        if (node == null || other == null) {
            throw new IllegalArgumentException("路段端点不能为空");
        }
        BlockPos pn = RoadData.copyPos(node);
        BlockPos po = RoadData.copyPos(other);
        if (pn.equals(po)) {
            throw new IllegalArgumentException("节点不能与自身组成路段");
        }
        double checkedBank = RoadData.validateRange(bank, RoadData.BANK_MIN, RoadData.BANK_MAX, "超高", "°");
        double checkedRadius = RoadData.validateRange(radius, RoadData.RADIUS_MIN, RoadData.RADIUS_MAX,
                "纵曲线半径", " 格");
        double checkedGrade = RoadData.validateRange(grade, RoadData.GRADE_MIN, RoadData.GRADE_MAX,
                "节点坡度", "%");
        String ref = checkedTemplateRef(template);
        RoadData.EdgeKey targetKey = RoadData.EdgeKey.of(pn, po);
        if (!segments.containsKey(targetKey)) {
            throw new IllegalArgumentException("要编辑的路段不存在");
        }
        RoadData.Endpoint endpoint = nodes.get(pn);
        if (endpoint == null) {
            throw new IllegalArgumentException("要编辑的节点不存在");
        }

        LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> nextSegments = new LinkedHashMap<>();
        for (var entry : segments.entrySet()) {
            RoadData.EdgeKey key = entry.getKey();
            RoadData.Segment segment = entry.getValue();
            boolean atA = segment.a().equals(pn);
            boolean atB = segment.b().equals(pn);
            if (!atA && !atB) {
                nextSegments.put(key, segment);
                continue;
            }
            boolean target = key.equals(targetKey);
            nextSegments.put(key, new RoadData.Segment(segment.a(), segment.b(),
                    segment.dirA(), segment.dirB(),
                    target ? ref : segment.template(),
                    target ? checkedBank : segment.bank(),
                    target ? checkedRadius : segment.radius(),
                    atA ? checkedGrade : segment.gradeA(),
                    atB ? checkedGrade : segment.gradeB()));
        }
        LinkedHashMap<BlockPos, RoadData.Endpoint> nextNodes = new LinkedHashMap<>(nodes);
        nextNodes.put(pn, new RoadData.Endpoint(endpoint.dir(), checkedGrade));
        commit(templates, nextSegments, nextNodes);
    }

    /** 删除节点及全部相连路段；节点不存在时不动数据并返回 false。 */
    public synchronized boolean removeNode(BlockPos node) {
        if (node == null) {
            throw new IllegalArgumentException("节点不能为空");
        }
        BlockPos target = RoadData.copyPos(node);
        if (!nodes.containsKey(target)) {
            return false;
        }
        LinkedHashMap<BlockPos, RoadData.Endpoint> nextNodes = new LinkedHashMap<>(nodes);
        nextNodes.remove(target);
        LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> nextSegments = new LinkedHashMap<>();
        for (var entry : segments.entrySet()) {
            RoadData.Segment segment = entry.getValue();
            if (!segment.a().equals(target) && !segment.b().equals(target)) {
                nextSegments.put(entry.getKey(), segment);
            }
        }
        // 快照不单独保存孤立节点；节点删空后，另一端也不得带着旧坡度留在内存里。
        nextNodes.clear();
        for (RoadData.Segment segment : nextSegments.values()) {
            nextNodes.put(segment.a(), new RoadData.Endpoint(segment.dirA(), segment.gradeA()));
            nextNodes.put(segment.b(), new RoadData.Endpoint(segment.dirB(), segment.gradeB()));
        }
        commit(templates, nextSegments, nextNodes);
        return true;
    }

    private String checkedTemplateRef(String template) {
        String ref = RoadData.templateRef(template);
        if (!ref.isEmpty() && !templates.containsKey(ref)) {
            throw new IllegalArgumentException("模板不存在：" + ref);
        }
        return ref;
    }

    private String nextTemplateName() {
        for (int i = 1; i <= RoadData.MAX_TEMPLATES + 1; i++) {
            String candidate = AUTO_NAME_PREFIX + i;
            if (!templates.containsKey(candidate)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("无法生成新的模板名称");
    }
}
