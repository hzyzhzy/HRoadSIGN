package com.hzy.lupai.road;

import java.util.HashSet;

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
    final RoadPlacer terrain = new RoadPlacer();
    private long version;
    private LinkedHashMap<String, RoadData.Template> templates = new LinkedHashMap<>();
    private LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> segments = new LinkedHashMap<>();
    private LinkedHashMap<BlockPos, RoadData.Endpoint> nodes = new LinkedHashMap<>();

    private RoadStore() {
    }

    private RoadStore(CompoundTag tag) {
        terrain.load(tag);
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
        store.terrain.resume(level);
        return store;
    }

    public synchronized RoadData.Snapshot snapshot() {
        return new RoadData.Snapshot(version, List.copyOf(templates.values()), List.copyOf(segments.values()));
    }

    /** 将本地预设文件载入当前世界模板表；同名同内容视为已存在，同名不同内容拒绝。 */
    public synchronized void installTemplate(RoadData.Template template) {
        if (template == null) {
            throw new IllegalArgumentException("道路模板不能为空");
        }
        RoadData.validateTemplateName(template.name());
        RoadData.Template existing = templates.get(template.name());
        if (existing != null) {
            if (existing.equals(template)) {
                return;
            }
            throw new IllegalArgumentException("同名道路模板已存在：" + template.name());
        }
        if (templates.size() >= RoadData.MAX_TEMPLATES) {
            throw new IllegalArgumentException("模板数量已达上限 " + RoadData.MAX_TEMPLATES);
        }
        LinkedHashMap<String, RoadData.Template> nextTemplates = new LinkedHashMap<>(templates);
        nextTemplates.put(template.name(), template);
        commit(nextTemplates, segments, nodes);
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag) {
        CompoundTag encoded = RoadData.encode(snapshot());
        CompoundTag out = tag == null ? new CompoundTag() : tag;
        for (String key : encoded.getAllKeys()) {
            out.put(key, encoded.get(key).copy());
        }
        terrain.save(out);
        return out;
    }

    // commit 总是替换索引，候选版本可共享未修改的表。
    synchronized RoadStore draft() {
        RoadStore next = new RoadStore();
        next.version = version;
        next.templates = templates;
        next.segments = segments;
        next.nodes = nodes;
        return next;
    }

    void reserveJoints(RoadSurfaces.Index old) {
        if (segments.isEmpty()) return;
        var occupied = new HashSet<BlockPos>();
        for (var s : segments.values()) {
            var section = old.sections().get(s);
            if (section != null) occupied.addAll(section.originals().keySet());
        }
        var updated = new LinkedHashMap<>(segments);
        for (var entry : updated.entrySet()) {
            var s = entry.getValue();
            if (!s.singleCells() || old.sections().containsKey(s) || s.template().isEmpty()) continue;
            var t = templates.get(s.template());
            var reserved = new HashSet<>(s.reserved());
            for (int round = 0; ; round++) {
                var section = RoadSurfaces.build(s, t, false);
                int n = reserved.size();
                for (var p : section.originals().keySet()) if (occupied.contains(p)) reserved.add(p);
                if (reserved.size() == n) { occupied.addAll(section.originals().keySet()); break; }
                if (round >= 7) throw new IllegalArgumentException("路段交叠过密，请调整连接位置");
        s = new RoadData.Segment(s.a(),s.b(),s.dirA(),s.dirB(),s.template(),s.bank(),s.radius(),s.gradeA(),s.gradeB(),true,reserved,s.rail(),s.replace(),s.projectedDeck(),s.gridAligned());
                entry.setValue(s);
            }
        }
        segments = updated;
    }

    void alignRail(BlockPos a,BlockPos b,RoadCurve.RailPath path) {
        var key=RoadData.EdgeKey.of(a,b);
        var s=segments.get(key);
        if(s==null || !s.a().equals(a))throw new IllegalArgumentException("请按已有路段的起点、终点顺序选择");
        var changed=new LinkedHashMap<>(segments);
        changed.put(key,new RoadData.Segment(a,b,s.dirA(),s.dirB(),s.template(),s.bank(),s.radius(),
                s.gradeA(),s.gradeB(),true,s.reserved(),path,s.replace(),s.projectedDeck(),s.gridAligned()));
        RoadData.encode(new RoadData.Snapshot(version,java.util.List.copyOf(templates.values()),java.util.List.copyOf(changed.values())));
        segments=changed;
    }

    synchronized void publish(RoadStore next) {
        if (next.version != version + 1) throw new IllegalArgumentException("路网已变化，请重新操作");
        templates = next.templates;
        segments = next.segments;
        nodes = next.nodes;
        version = next.version;
        setDirty();
    }

    void restoreSegments(List<RoadData.Segment> roads) {
        var edges = new LinkedHashMap<RoadData.EdgeKey, RoadData.Segment>();
        var endpoints = new LinkedHashMap<BlockPos, RoadData.Endpoint>();
        for (var s : roads) {
            edges.put(RoadData.EdgeKey.of(s.a(), s.b()), s);
            endpoints.put(s.a(), new RoadData.Endpoint(s.dirA(), s.gradeA()));
            endpoints.put(s.b(), new RoadData.Endpoint(s.dirB(), s.gradeB()));
        }
        commit(templates, edges, endpoints);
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

        if (width > Integer.MAX_VALUE || height > Integer.MAX_VALUE || length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("模板选区过大，边长超出可表示范围");
        }
        long volume;
        try {
            volume = Math.multiplyExact(Math.multiplyExact(width, height), length);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("模板选区过大，格数超出可表示范围");
        }
        if (volume > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("模板选区过大，格数超出 int 可表示范围");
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

        // 不按旧尺寸/体积/总格数上限拒绝；用 int 索引容量，避免溢出与一次性巨量预留。
        int initialCapacity = (int) Math.min(volume, 1 << 16);
        List<RoadData.Cell> cells = new ArrayList<>(initialCapacity);
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    int wx = baseX + right.getStepX() * x + forward.getStepX() * z;
                    int wz = baseZ + right.getStepZ() * x + forward.getStepZ() * z;
                    cursor.set(wx, worldMinY + y, wz);
                    BlockState state = level.getBlockState(cursor);
                    if (!level.mayInteract(player, cursor)) throw new IllegalArgumentException("模板选区包含受保护的位置");
                    if (state.getBlock() instanceof RoadSurfaceBlock || state.getBlock() instanceof RoadNodeBlock) {
                        throw new IllegalArgumentException("选区包含道路节点或生成路面，请使用原始方块制作模板");
                    }
                    cells.add(new RoadData.Cell(x, y, z, state));
                }
            }
        }
        String name = nextTemplateName();
        RoadData.validateTemplateName(name);
        RoadData.Template template = new RoadData.Template(name, w, h, l, List.copyOf(cells), forward);
        LinkedHashMap<String, RoadData.Template> nextTemplates = new LinkedHashMap<>(templates);
        nextTemplates.put(name, template);
        commit(nextTemplates, segments, nodes);
        return name;
    }

    /** 旧调用兼容：新端点坡度、超高、纵曲线半径均取零。 */
    public synchronized void connect(BlockPos a, BlockPos b, int dirA, int dirB, String template) {
        connect(a, b, dirA, dirB, template, 0.0, 0.0, 0.0, 0.0);
    }

    /**
      * 连接两节点并保存路段参数。新节点采用传入的端点坡度；已有节点保留原端点坡度。
      * 超高、纵曲线半径、两端坡度均须为有限数并在各自范围内。
     */
    public synchronized void connect(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                                     double bank, double radius, double gradeA, double gradeB) {
        connect(a, b, dirA, dirB, template, bank, radius, gradeA, gradeB, RoadReplaceMode.ALL);
    }

    public synchronized void connect(BlockPos a, BlockPos b, int dirA, int dirB, String template,
                                     double bank, double radius, double gradeA, double gradeB,
                                     RoadReplaceMode replace) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("路段端点不能为空");
        }
        BlockPos pa = RoadData.copyPos(a);
        BlockPos pb = RoadData.copyPos(b);
        if (pa.equals(pb)) {
            throw new IllegalArgumentException("不能连接自环：路段两端不能是同一节点");
        }
        if (pa.getX() == pb.getX() && pa.getZ() == pb.getZ()) {
            throw new IllegalArgumentException("道路不能垂直连接，请将节点水平错开");
        }
        RoadData.validateDir(dirA, "起点");
        RoadData.validateDir(dirB, "终点");
        double checkedBank = RoadData.validateRange(bank, RoadData.BANK_MIN, RoadData.BANK_MAX, "超高", "°");
        double checkedRadius = RoadData.validateRange(radius, RoadData.RADIUS_MIN, RoadData.RADIUS_MAX,
                "纵曲线半径", " 格");
        double checkedGradeA = RoadData.validateRange(gradeA, RoadData.GRADE_MIN, RoadData.GRADE_MAX,
                "起点坡度", "%");
        double checkedGradeB = RoadData.validateRange(gradeB, RoadData.GRADE_MIN, RoadData.GRADE_MAX,
                "终点坡度", "%");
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
        double storedGradeA = oldA == null ? checkedGradeA : oldA.grade();
        double storedGradeB = oldB == null ? checkedGradeB : oldB.grade();

        LinkedHashMap<BlockPos, RoadData.Endpoint> nextNodes = new LinkedHashMap<>(nodes);
        if (oldA == null) {
            nextNodes.put(pa, new RoadData.Endpoint(dirA, storedGradeA));
        }
        if (oldB == null) {
            nextNodes.put(pb, new RoadData.Endpoint(dirB, storedGradeB));
        }
        LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> nextSegments = new LinkedHashMap<>(segments);
        nextSegments.put(key, new RoadData.Segment(pa, pb, dirA, dirB, ref,
                checkedBank, checkedRadius, storedGradeA, storedGradeB, replace));
        commit(templates, nextSegments, nextNodes);
    }

    /**
      * 编辑 node→other 面对的路段：模板、超高、纵曲线半径只改这一段；
      * grade 是 node 的坡度，同步写入 node 的所有相连段。不反转端点或坡度。
     */
    public synchronized void edit(BlockPos node, BlockPos other, String template,
                                  double bank, double radius, double grade) {
        edit(node, other, template, bank, radius, grade, RoadReplaceMode.ALL);
    }

    public synchronized void edit(BlockPos node, BlockPos other, String template,
                                  double bank, double radius, double grade, RoadReplaceMode replace) {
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
                    atB ? checkedGrade : segment.gradeB(),segment.singleCells(),segment.reserved(),segment.rail(),
                    target ? replace : segment.replace(),segment.projectedDeck(),segment.gridAligned()));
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

    /**
      * 删除两节点之间的路段并从剩余路段重建节点表；路段不存在时不动数据并返回 false。
      * 两端节点若已无任何相连路段，也随之从节点表移除。
     */
    public synchronized boolean removeSegment(BlockPos a, BlockPos b) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("路段端点不能为空");
        }
        RoadData.EdgeKey target = RoadData.EdgeKey.of(RoadData.copyPos(a), RoadData.copyPos(b));
        if (!segments.containsKey(target)) {
            return false;
        }
        LinkedHashMap<RoadData.EdgeKey, RoadData.Segment> nextSegments = new LinkedHashMap<>(segments);
        nextSegments.remove(target);
        LinkedHashMap<BlockPos, RoadData.Endpoint> nextNodes = new LinkedHashMap<>();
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
