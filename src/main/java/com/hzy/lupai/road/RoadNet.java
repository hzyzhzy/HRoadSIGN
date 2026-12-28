package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.ModBlocks;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.slf4j.Logger;

import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
  * 道路工具、节点连线和参数编辑的服务端权威通道。
  *
  * <p>协议（频道 lupai:road）：
  * <ul>
  * <li>C2S {@link RequestMsg}、{@link CaptureMsg}、{@link ConnectMsg}、{@link EditMsg}；</li>
  * <li>S2C {@link ReplyMsg}，action 为 sync / capture / connect / edit / error。</li>
  * </ul>
  * 修改成功后，请求者收到带最新完整快照的对应成功回执；同维度其他玩家只收到 sync。
  * 失败只告诉请求者 error（value 为中文）并附服务器当前快照，用于回滚本地临时状态。
  * 节点被方块移除时由 {@link RoadNodeBlock#onRemove} 调 {@link #removed(ServerLevel, BlockPos)}，
  * 成功后向该维度所有玩家广播 sync。
  *
  * <p>所有 BlockPos 都是服务端从请求包解码的独立对象，不信任客户端传来的维度、方向或快照；
  * 维度取发包玩家当前的 {@link ServerPlayer#serverLevel()}，节点朝向取世界里的
  * {@link RoadNodeBlock#DIRECTION}。本类会被专用服务器加载，所有客户端类型只能经
  * {@link DistExecutor} 在客户端分支里触达（实际桥在 RoadNetClient）。
 */
public final class RoadNet {

    private static final String PROTOCOL = "7";
    private static final Logger LOG = Lupai.LOG;

    /** 与 data 对齐：路段两端欧氏距离上限（格）。 */
    public static final double MAX_SEGMENT_LENGTH = 1024.0D;
    /** 连线只要求靠近当前点（第二端 b）；编辑只要求靠近当前节点 node。 */
    public static final double MAX_INTERACT_DISTANCE = 8.0D;
    /** 模板名是短文本（数据层限 UTF-8 64 字节）；这里只防解码时无界字符串。 */
    public static final int MAX_TEMPLATE_CHARS = 1024;
    /** 回执文本（含中文错误）最大字符数，足够展示所有业务拒绝原因。 */
    public static final int MAX_TEXT_CHARS = 512;
    private static final int MAX_ACTION_CHARS = 16;
    /**
      * 单包编码后字节上限。Forge 1.20.1 自定义负载硬上限 1 MiB，data 层整份 NBT 上限 512 KiB；
      * 这里在发送前实际编码测量，留出频道索引、字符串等包装余量。
     */
    private static final int MAX_REPLY_BYTES = 768 * 1024;

    private static final int ID_REQUEST = 0;
    private static final int ID_CAPTURE = 1;
    private static final int ID_CONNECT = 2;
    private static final int ID_EDIT = 3;
    private static final int ID_REPLY = 4;
    private static final int ID_UNDO = 5;
    private static final int ID_REMOVE = 6;
    private static final int ID_INSTALL_TEMPLATE = 7;
    private static final int ID_HIGHLIGHT = 8;
    private static final int MAX_HIGHLIGHT_NODES = 4096;

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Lupai.MOD_ID, "road"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    /** 服务器记录的“该玩家最近一次成功捕获的模板”，按维度隔离。 */
    private static final Map<UUID, SelectedTemplate> SELECTED_TEMPLATES = new ConcurrentHashMap<>();

    private RoadNet() {
    }

    /** 由主类构造器调用；重复调用安全（只注册一次）。 */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        CHANNEL.messageBuilder(RequestMsg.class, ID_REQUEST, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RequestMsg::encode).decoder(RequestMsg::new)
                .consumerMainThread(RequestMsg::handle).add();
        CHANNEL.messageBuilder(CaptureMsg.class, ID_CAPTURE, NetworkDirection.PLAY_TO_SERVER)
                .encoder(CaptureMsg::encode).decoder(CaptureMsg::new)
                .consumerMainThread(CaptureMsg::handle).add();
        CHANNEL.messageBuilder(ConnectMsg.class, ID_CONNECT, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ConnectMsg::encode).decoder(ConnectMsg::new)
                .consumerMainThread(ConnectMsg::handle).add();
        CHANNEL.messageBuilder(EditMsg.class, ID_EDIT, NetworkDirection.PLAY_TO_SERVER)
                .encoder(EditMsg::encode).decoder(EditMsg::new)
                .consumerMainThread(EditMsg::handle).add();
        CHANNEL.messageBuilder(ReplyMsg.class, ID_REPLY, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ReplyMsg::encode).decoder(ReplyMsg::new)
                .consumerMainThread(ReplyMsg::handle).add();
        CHANNEL.messageBuilder(UndoMsg.class, ID_UNDO, NetworkDirection.PLAY_TO_SERVER)
                .encoder(UndoMsg::encode).decoder(UndoMsg::new)
                .consumerMainThread(UndoMsg::handle).add();
        CHANNEL.messageBuilder(RemoveMsg.class, ID_REMOVE, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RemoveMsg::encode).decoder(RemoveMsg::new)
                .consumerMainThread(RemoveMsg::handle).add();
        CHANNEL.messageBuilder(InstallTemplateMsg.class, ID_INSTALL_TEMPLATE, NetworkDirection.PLAY_TO_SERVER)
                .encoder(InstallTemplateMsg::encode).decoder(InstallTemplateMsg::new)
                .consumerMainThread(InstallTemplateMsg::handle).add();
        CHANNEL.messageBuilder(HighlightMsg.class, ID_HIGHLIGHT, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(HighlightMsg::encode).decoder(HighlightMsg::new)
                .consumerMainThread(HighlightMsg::handle).add();
    }

    // 客户端出口

    /**
      * 初始/重新同步：服务端把玩家当前维度的权威快照以 sync 回给请求者本人。
      * 渲染和碰撞也需要快照，不限于主手持工具的玩家。
     */
    public static void request() {
        ResourceLocation dimension = currentClientDimension();
        if (dimension == null) {
            return;
        }
        sendToServer(new RequestMsg(dimension));
    }

    /** 请求保存模板；成功时回执 action=capture、value=服务器生成的模板名。 */
    public static void capture(BlockPos min, BlockPos max, Direction forward) {
        if (min == null || max == null || forward == null) {
            return;
        }
        ResourceLocation dimension = currentClientDimension();
        if (dimension == null) {
            return;
        }
        sendToServer(new CaptureMsg(dimension, min, max, forward));
    }

    /** 将本地预设文件中的单个模板上传到服务端模板表，不改变任何路段。 */
    public static void installTemplate(RoadData.Template template) {
        if (template == null) {
            return;
        }
        ResourceLocation dimension = currentClientDimension();
        if (dimension == null) {
            return;
        }
        CompoundTag snapshot = RoadData.encode(new RoadData.Snapshot(0L, List.of(template), List.of()));
        sendToServer(new InstallTemplateMsg(dimension, snapshot));
    }

    /** 兼容旧调用：连接默认参数全为零（无超高、自动纵曲线、端点坡度 0）。 */
    public static void connect(BlockPos a, BlockPos b, String template) {
        connect(a, b, template, 0.0D, 0.0D, 0.0D, 0.0D);
    }

    /** 请求连接两个已放置的道路节点；b 是当前点（第二端），需靠近玩家。 */
    public static void connect(BlockPos a, BlockPos b, String template,
                               double bank, double radius, double gradeA, double gradeB) {
        connect(a, b, template, bank, radius, gradeA, gradeB, RoadReplaceMode.ALL);
    }

    public static void connect(BlockPos a, BlockPos b, String template,
                               double bank, double radius, double gradeA, double gradeB,
                               RoadReplaceMode replace) {
        if (a == null || b == null) {
            return;
        }
        String checked = templateForSend(template);
        if (checked == null) {
            return;
        }
        ResourceLocation dimension = currentClientDimension();
        if (dimension == null) {
            return;
        }
        sendToServer(new ConnectMsg(dimension, a, b, checked, bank, radius, gradeA, gradeB, replace));
    }

    /**
      * 请求编辑 node→other 面对的路段；node 是当前节点（靠近玩家），other 是同一路段另一端。
      * version 用于乐观锁，必须等于客户端所见快照的 version。
     */
    public static void edit(BlockPos node, BlockPos other, String template,
                            double bank, double radius, double grade, long version, BlockPos hit) {
        edit(node, other, template, bank, radius, grade, version, hit, RoadReplaceMode.ALL);
    }

    public static void edit(BlockPos node, BlockPos other, String template,
                            double bank, double radius, double grade, long version, BlockPos hit,
                            RoadReplaceMode replace) {
        if (node == null || other == null) {
            return;
        }
        String checked = templateForSend(template);
        if (checked == null) {
            return;
        }
        ResourceLocation dimension = currentClientDimension();
        if (dimension == null) {
            return;
        }
        sendToServer(new EditMsg(dimension, node, other, checked, bank, radius, grade, version, hit, replace));
    }

    /**
      * 撤回当前玩家最近一次由道路铺设写入的方块并恢复原方块实体 NBT。
      * 成功回执 action=undo；没有可撤回记录时回 error「没有可撤回的道路铺设」。
     */
    public static void undo() {
        ResourceLocation dimension = currentClientDimension();
        if (dimension == null) {
            return;
        }
        sendToServer(new UndoMsg(dimension));
    }

    /** 请求拆除 a、b 两节点之间的路段；hitPos 是客户端命中的路面位置，用于服务端可达校验。 */
    public static void remove(BlockPos a, BlockPos b, BlockPos hitPos) {
        if (a == null || b == null || hitPos == null) {
            return;
        }
        ResourceLocation dimension = currentClientDimension();
        if (dimension == null) {
            return;
        }
        sendToServer(new RemoveMsg(dimension, a, b, hitPos));
    }

    /**
      * 该玩家在所在维度最近一次成功捕获的模板名；没有记录或换了维度时返回空串。
      * 供服务端界面/后续操作读取；客户端显示以 capture 回执中的模板名为准。
     */
    public static String selectedTemplate(ServerPlayer player) {
        if (player == null) {
            return "";
        }
        SelectedTemplate selected = SELECTED_TEMPLATES.get(player.getUUID());
        if (selected == null) {
            return "";
        }
        return selected.dimension().equals(player.serverLevel().dimension().location())
                ? selected.template() : "";
    }

    private static ResourceLocation currentClientDimension() {
        try {
            return DistExecutor.unsafeCallWhenOn(Dist.CLIENT,
                    () -> () -> RoadNetClient.currentDimension());
        } catch (Throwable t) {
            LOG.warn("[lupai:road] 读取客户端维度失败: {}", t.toString());
            return null;
        }
    }

    private static String templateForSend(String template) {
        if (template == null) {
            return "";
        }
        if (template.length() > MAX_TEMPLATE_CHARS) {
            // 不能截断：截断后的字符串可能误指向另一个合法模板。
            LOG.warn("[lupai:road] 模板名过长（{} 字符），请求未发送", template.length());
            return null;
        }
        return template;
    }

    private static <MSG> void sendToServer(MSG message) {
        try {
            CHANNEL.sendToServer(message);
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 发送道路请求失败: {}", e.toString());
        }
    }

    // 服务端处理：请求/捕获/连接/编辑

    static void attachments(ServerLevel level, ServerPlayer target, CompoundTag tag, boolean full) {
        var msg = new ReplyMsg(level.dimension().location(), tag, full ? "attachedFull" : "attached", "");
        if (target == null) broadcast(level, null, msg); else sendChecked(target, msg);
    }

    private static void processRequest(ServerPlayer player, RequestMsg msg) {
        ServerLevel level = player.serverLevel();
        try {
            // 只读的初始同步：所有客户端都需要道路快照来绘制连续曲面，不要求权限，不广播。
            RoadStore store = RoadStore.get(level);
            CompoundTag tag = RoadData.encode(store.snapshot());
            sendChecked(player, new ReplyMsg(level.dimension().location(), tag, "sync", ""));
            RoadAttachments.get(level).sync(player);
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 初始同步失败: {}", e.toString());
        }
    }

    private static void processCapture(ServerPlayer player, CaptureMsg msg) {
        ServerLevel level = player.serverLevel();
        try {
            requireDimension(level, msg.dimension);
            requireBuilder(player);
            BlockPos min = requireBounds(level, msg.min, "选区角点");
            BlockPos max = requireBounds(level, msg.max, "选区角点");
            Direction forward = msg.forward;
            if (forward == null || forward.getAxis().isVertical()) {
                throw new IllegalArgumentException("模板朝向必须是玩家水平朝向（东南西北）");
            }

            // 保存模板不再限制玩家与选区的距离；选区加载、每格交互权限与方块检查由 store 逐格完成。
            RoadStore store = RoadStore.get(level);
            String name = store.capture(player, min, max, forward);
            if (name == null || name.isEmpty()) {
                throw new IllegalStateException("服务端未返回模板名");
            }
            SELECTED_TEMPLATES.put(player.getUUID(),
                    new SelectedTemplate(level.dimension().location(), name));
            reportSuccess(level, player, store, "capture", name);
        } catch (RuntimeException e) {
            reportFailure(player, level, e);
        }
    }

    private static void processInstallTemplate(ServerPlayer player, InstallTemplateMsg msg) {
        ServerLevel level = player.serverLevel();
        try {
            requireDimension(level, msg.dimension);
            requireBuilder(player);
            if (msg.snapshotTag == null) {
                throw new IllegalArgumentException("模板文件为空");
            }
            RoadData.Snapshot parsed = RoadData.decode(msg.snapshotTag);
            if (parsed.templates().size() != 1 || !parsed.segments().isEmpty()) {
                throw new IllegalArgumentException("模板文件必须且只能包含一个道路模板");
            }
            RoadData.Template template = parsed.templates().get(0);
            RoadStore store = RoadStore.get(level);
            store.installTemplate(template);
            SELECTED_TEMPLATES.put(player.getUUID(),
                    new SelectedTemplate(level.dimension().location(), template.name()));
            reportSuccess(level, player, store, "template", template.name());
        } catch (RuntimeException e) {
            reportFailure(player, level, e);
        }
    }

    private static void processConnect(ServerPlayer player, ConnectMsg msg) {
        ServerLevel level = player.serverLevel();
        try {
            requireDimension(level, msg.dimension);
            requireBuilder(player);
            BlockPos a = requireBounds(level, msg.a, "起点节点");
            BlockPos b = requireBounds(level, msg.b, "终点节点");
            if (a.equals(b)) {
                throw new IllegalArgumentException("不能连接同一个节点，请先放置第二个道路节点");
            }
            // 第二端 b 是玩家当前点；第一端 a 允许已走远，但其区块仍须已加载以读取节点朝向。
            if (!withinReach(player, b) && !aimsAtBeam(player,b)) {
                throw new IllegalArgumentException("离当前节点太远，请靠近到 "
                        + number(MAX_INTERACT_DISTANCE) + " 格内再连接");
            }
            if (!level.mayInteract(player, a) || !level.mayInteract(player, b)) {
                throw new IllegalArgumentException("此处受保护，无法连接道路");
            }
            requireLoaded(level, a, "起点节点");
            requireLoaded(level, b, "终点节点");
            int dirA = readNodeDirection(level, a, "起点");
            int dirB = readNodeDirection(level, b, "终点");
            requireSegmentLength(a, b);
            String template = checkedTemplate(msg.template);
            checkConnectNumbers(msg.bank, msg.radius, msg.gradeA, msg.gradeB);

            RoadStore store = RoadStore.get(level);
            RoadStore draft = store.draft();
            draft.connect(a, b, dirA, dirB, template, msg.bank, msg.radius, msg.gradeA, msg.gradeB, msg.replace);
            var rail=RoadRail.above(level,a,b);
            if(rail!=null)draft.alignRail(a,b,rail);
            store.terrain.apply(level, player, store, draft);
            reportSuccess(level, player, store, "connect", rail==null?"已连接路段":"已沿上方 MTR 轨道连接，保留两组节点");
        } catch (RuntimeException e) {
            reportFailure(player, level, e);
        }
    }

    private static void processEdit(ServerPlayer player, EditMsg msg) {
        ServerLevel level = player.serverLevel();
        try {
            requireDimension(level, msg.dimension);
            requireBuilder(player);
            BlockPos node = requireBounds(level, msg.node, "当前节点");
            BlockPos other = requireBounds(level, msg.other, "路段另一端");
            if (node.equals(other)) {
                throw new IllegalArgumentException("节点不能与自身组成路段");
            }
            BlockPos hit = requireBounds(level, msg.hit, "命中位置");
            requireLoaded(level, hit, "命中位置");
            if ((!withinReach(player, hit) && !(hit.equals(node) && aimsAtBeam(player,node))) || !level.mayInteract(player, hit))
                throw new IllegalArgumentException("请靠近可编辑的路面后再保存");
            if (!hit.equals(node) && !RoadSurfaces.hitSegment(level, node, other, hit))
                throw new IllegalArgumentException("命中位置不属于当前路段，请重新选择");
            requireLoaded(level, node, "当前节点");
            if (!level.mayInteract(player, node) || !level.mayInteract(player, other)) {
                throw new IllegalArgumentException("此处受保护，无法编辑道路");
            }
            if (!(level.getBlockState(node).getBlock() instanceof RoadNodeBlock)) {
                throw new IllegalArgumentException("当前节点位置没有道路节点");
            }
            checkEditNumbers(msg.bank, msg.radius, msg.grade);
            requireSegmentLength(node, other);
            String template = checkedTemplate(msg.template);

            RoadStore store = RoadStore.get(level);
            RoadData.Snapshot current = store.snapshot();
            if (msg.version != current.version()) {
                throw new IllegalArgumentException("道路数据已被更新（服务器版本 "
                        + current.version() + "，本地版本 " + msg.version + "），已重新同步，请重试");
            }
            RoadStore draft = store.draft();
            draft.edit(node, other, template, msg.bank, msg.radius, msg.grade, msg.replace);
            store.terrain.apply(level, player, store, draft);
            reportSuccess(level, player, store, "edit", "已更新路段参数");
        } catch (RuntimeException e) {
            reportFailure(player, level, e);
        }
    }

    private static void processUndo(ServerPlayer player, UndoMsg msg) {
        ServerLevel level = player.serverLevel();
        try {
            requireDimension(level, msg.dimension);
            requireBuilder(player);
            RoadStore store = RoadStore.get(level);
            if (!store.terrain.undo(level, player, store)) {
                throw new IllegalArgumentException("没有可撤回的道路铺设");
            }
            reportSuccess(level, player, store, "undo", "已撤回最近一次道路铺设");
        } catch (RuntimeException e) {
            reportFailure(player, level, e);
        }
    }

    private static void processRemove(ServerPlayer player, RemoveMsg msg) {
        ServerLevel level = player.serverLevel();
        try {
            requireDimension(level, msg.dimension);
            requireBuilder(player);
            BlockPos a = requireBounds(level, msg.a, "路段起点");
            BlockPos b = requireBounds(level, msg.b, "路段终点");
            BlockPos hitPos = requireBounds(level, msg.hitPos, "命中的路段位置");
            if (a.equals(b)) {
                throw new IllegalArgumentException("节点不能与自身组成路段");
            }
            if (!withinReach(player, hitPos)) {
                throw new IllegalArgumentException("离要拆除的路段太远，请靠近到 "
                        + number(MAX_INTERACT_DISTANCE) + " 格内再拆除");
            }
            if (!level.mayInteract(player, a) || !level.mayInteract(player, b)
                    || !level.mayInteract(player, hitPos)) {
                throw new IllegalArgumentException("此处受保护，无法拆除道路");
            }
            RoadStore store = RoadStore.get(level);
            RoadStore draft = store.draft();
            if (!RoadSurfaces.hitSegment(level, a, b, hitPos)) throw new IllegalArgumentException("命中位置不属于要拆除的路段");
            if (!draft.removeSegment(a, b)) {
                throw new IllegalArgumentException("两节点之间没有可拆除的路段");
            }
            store.terrain.apply(level, player, store, draft);
            reportSuccess(level, player, store, "remove", "已拆除两节点之间的路段");
        } catch (RuntimeException e) {
            reportFailure(player, level, e);
        }
    }

    // 服务端：节点移除同步

    /**
      * 由 {@link RoadNodeBlock#onRemove} 在服务端调用。节点存在则删除节点及其全部相连路段并
      * 向该维度所有玩家广播 sync；节点本来就不在数据里时保持幂等，不广播也不改版本。
     */
    public static void removed(ServerLevel level, BlockPos node) {
        if (level == null || level.isClientSide || node == null) {
            return;
        }
        try {
            RoadStore store = RoadStore.get(level);
            RoadStore draft = store.draft();
            if (!draft.removeNode(node)) {
                return;
            }
            store.terrain.apply(level, null, store, draft);
            RoadPreservation.updateBlock(level, node);
            RoadData.Snapshot after = store.snapshot();
            CompoundTag tag = RoadData.encode(after);
            broadcast(level, null, new ReplyMsg(level.dimension().location(), tag, "sync", ""));
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 节点移除后的道路同步失败: {}", e.toString());
        }
    }

    // 服务端校验

    private static void requireDimension(ServerLevel level, ResourceLocation claimed) {
        if (claimed == null || !claimed.equals(level.dimension().location())) {
            throw new IllegalArgumentException("维度已变化，当前请求已取消，请重新同步后再操作");
        }
    }

    private static void requireBuilder(ServerPlayer player) {
        if (!player.getMainHandItem().is(ModBlocks.ROAD_TOOL.get())) {
            throw new IllegalArgumentException("请先在主手持有道路工具");
        }
        if (player.isSpectator() || !player.mayBuild()) {
            throw new IllegalArgumentException("当前没有建造权限（旁观/冒险模式不能修改道路）");
        }
    }

    /**
      * 位置的世界高度/范围/边界校验，不读区块也不强加载。
     */
    private static BlockPos requireBounds(ServerLevel level, BlockPos pos, String label) {
        if (pos == null) {
            throw new IllegalArgumentException(label + "坐标无效");
        }
        if (!level.isInWorldBounds(pos)) {
            throw new IllegalArgumentException(label + "超出世界高度或坐标范围");
        }
        if (!level.getWorldBorder().isWithinBounds(pos)) {
            throw new IllegalArgumentException(label + "超出世界边界");
        }
        return pos;
    }

    private static void requireLoaded(ServerLevel level, BlockPos pos, String label) {
        if (!level.isLoaded(pos)) {
            throw new IllegalArgumentException(label + "所在区块尚未加载，请靠近并等待区块加载");
        }
    }

    /** 从世界里的真实节点方块状态读取 0..23 的朝向；绝不信任客户端传来的方向。 */
    static int readNodeDirection(ServerLevel level, BlockPos pos, String label) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof RoadNodeBlock)) {
            throw new IllegalArgumentException(label + "位置没有道路节点");
        }
        int dir = state.getValue(RoadNodeBlock.DIRECTION);
        if (dir < 0 || dir >= RoadData.DIR_COUNT) {
            throw new IllegalArgumentException(label + "道路节点的朝向数据超出 0..23");
        }
        return dir;
    }

    private static boolean aimsAtBeam(ServerPlayer player,BlockPos pos) {
        var level=player.serverLevel();
        if(!level.isLoaded(pos) || !(level.getBlockState(pos).getBlock() instanceof RoadNodeBlock)) return false;
        double range=16.0*(player.getServer().getPlayerList().getViewDistance()+2);
        double dx=pos.getX()+.5-player.getX(), dz=pos.getZ()+.5-player.getZ();
        return dx*dx+dz*dz<=2*range*range && Double.isFinite(RoadBeam.distance(player.getEyePosition(),player.getLookAngle(),pos,level.getMaxBuildHeight(),.18));
    }
    private static boolean withinReach(ServerPlayer player, BlockPos pos) {
        double dx = player.getX() - (pos.getX() + 0.5D);
        double dy = player.getY() - (pos.getY() + 0.5D);
        double dz = player.getZ() - (pos.getZ() + 0.5D);
        return dx * dx + dy * dy + dz * dz <= MAX_INTERACT_DISTANCE * MAX_INTERACT_DISTANCE;
    }

    static void requireSegmentLength(BlockPos a, BlockPos b) {
        double dx = (double) a.getX() - (double) b.getX();
        double dy = (double) a.getY() - (double) b.getY();
        double dz = (double) a.getZ() - (double) b.getZ();
        double distSq = dx * dx + dy * dy + dz * dz;
        if (!(distSq <= MAX_SEGMENT_LENGTH * MAX_SEGMENT_LENGTH)) {
            throw new IllegalArgumentException("路段过长（两端距离不能超过 "
                    + number(MAX_SEGMENT_LENGTH) + " 格），请拆分路段");
        }
    }

    private static void checkBank(double bank) {
        if (!Double.isFinite(bank) || bank < RoadData.BANK_MIN || bank > RoadData.BANK_MAX) {
            throw new IllegalArgumentException("外侧超高必须是 0～15° 范围内的有限数");
        }
    }

    private static void checkRadius(double radius) {
        if (!Double.isFinite(radius) || radius < RoadData.RADIUS_MIN || radius > RoadData.RADIUS_MAX) {
            throw new IllegalArgumentException("纵曲线半径必须是 0～10000 格范围内的有限数");
        }
    }

    private static void checkGrade(double grade, String label) {
        if (!Double.isFinite(grade) || grade < RoadData.GRADE_MIN || grade > RoadData.GRADE_MAX) {
            throw new IllegalArgumentException(label + "必须是 -30%～30% 范围内的有限数");
        }
    }

    private static void checkEditNumbers(double bank, double radius, double grade) {
        checkBank(bank);
        checkRadius(radius);
        checkGrade(grade, "当前节点坡度");
    }

    private static void checkConnectNumbers(double bank, double radius, double gradeA, double gradeB) {
        checkBank(bank);
        checkRadius(radius);
        checkGrade(gradeA, "起点坡度");
        checkGrade(gradeB, "终点坡度");
    }

    private static String checkedTemplate(String template) {
        if (template == null) {
            return "";
        }
        if (template.length() > MAX_TEMPLATE_CHARS) {
            throw new IllegalArgumentException("模板名称过长");
        }
        return template;
    }

    private static String number(double value) {
        if (value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    // 回执与广播

    /** 成功修改后：快照只编码一次；其他玩家收到 sync，请求者收到带最新快照的成功回执。 */
    private static void reportSuccess(ServerLevel level, ServerPlayer actor, RoadStore store,
                                      String action, String value) {
        RoadData.Snapshot after;
        try {
            after = store.snapshot();
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 生成道路同步快照失败: {}", e.toString());
            return;
        }
        reportChange(level, actor, after, action, value);
    }

    /**
      * 已变更后的回执分发：快照只编码一次、量一次体积；其他玩家只收 sync，
      * 请求者收 action 指定的结果。
     */
    private static void reportChange(ServerLevel level, ServerPlayer actor, RoadData.Snapshot after,
                                     String action, String value) {
        CompoundTag tag;
        try {
            tag = RoadData.encode(after);
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 生成道路同步快照失败: {}", e.toString());
            return;
        }
        ResourceLocation dimension = level.dimension().location();
        broadcast(level, actor, new ReplyMsg(dimension, tag, "sync", ""));
        sendChecked(actor, new ReplyMsg(dimension, tag, action, value));
    }

    /** 失败：只回请求者 error（中文原因）+ 当前权威快照；其他玩家不收。 */
    private static void reportFailure(ServerPlayer player, ServerLevel level, RuntimeException error) {
        if (level == null || player == null) {
            return;
        }
        String reason;
        if (error instanceof IllegalArgumentException
                && error.getMessage() != null && !error.getMessage().isBlank()) {
            reason = error.getMessage();
        } else {
            LOG.warn("[lupai:road] 道路操作异常", error);
            reason = "道路操作失败，请稍后重试";
        }
        CompoundTag tag;
        try {
            tag = RoadData.encode(RoadStore.get(level).snapshot());
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 无法编码当前道路快照，错误回执未发送: {}", e.toString());
            return;
        }
        sendChecked(player, new ReplyMsg(level.dimension().location(), tag, "error", reason));
    }

    private static void broadcast(ServerLevel level, ServerPlayer except, ReplyMsg message) {
        final int bytes;
        try {
            bytes = measure(message);
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 编码道路同步包失败: {}", e.toString());
            return;
        }
        if (bytes > MAX_REPLY_BYTES) {
            LOG.warn("[lupai:road] 道路同步包 {} 字节超过单包上限 {}，未发送",
                    bytes, MAX_REPLY_BYTES);
            return;
        }
        for (ServerPlayer target : level.players()) {
            if (target == except) {
                continue;
            }
            try {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> target), message);
            } catch (RuntimeException e) {
                LOG.warn("[lupai:road] 向玩家 {} 同步道路失败: {}",
                        target.getScoreboardName(), e.toString());
            }
        }
    }

    static void sync(ServerLevel level, ServerPlayer actor, boolean construction) {
        reportChange(level, actor, RoadStore.get(level).snapshot(), construction ? "build" : "sync", "");
    }

    /** 建造因范围内有 MTR 轨道节点失败时，把这些节点发给请求者做 30 秒高亮。 */
    static void highlightRailNodes(ServerLevel level, ServerPlayer target, List<BlockPos> nodes) {
        if (level == null || target == null || nodes == null || nodes.isEmpty()) return;
        try {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> target),
                    new HighlightMsg(level.dimension().location(), nodes));
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 发送轨道节点高亮失败: {}", e.toString());
        }
    }

    private static boolean sendChecked(ServerPlayer target, ReplyMsg message) {
        if (target == null) {
            return false;
        }
        final int bytes;
        try {
            bytes = measure(message);
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 编码道路回执失败: {}", e.toString());
            return false;
        }
        if (bytes > MAX_REPLY_BYTES) {
            LOG.warn("[lupai:road] 道路回执 {} 字节超过单包上限 {}，未发送（action={}）",
                    bytes, MAX_REPLY_BYTES, message.action);
            return false;
        }
        try {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> target), message);
            return true;
        } catch (RuntimeException e) {
            LOG.warn("[lupai:road] 发送道路回执失败: {}", e.toString(), e);
            return false;
        }
    }

    /** 用与 SimpleChannel 相同的 encoder 量出实际网络字节数（含消息索引之前的消息体）。 */
    private static int measure(ReplyMsg message) {
        FriendlyByteBuf probe = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ReplyMsg.encode(message, probe);
            return probe.readableBytes();
        } finally {
            probe.release();
        }
    }

    private static String limitText(String text, int max) {
        if (text == null) {
            return "";
        }
        if (text.length() <= max) {
            return text;
        }
        int cut = Math.max(0, max - 1);
        if (cut > 0 && Character.isHighSurrogate(text.charAt(cut - 1))) {
            cut--;
        }
        return text.substring(0, cut) + "…";
    }

    // 数据记录

    private record SelectedTemplate(ResourceLocation dimension, String template) {
    }

    // 消息类型

    /** C2S：持工具进服/换维度后的只读初始同步请求。 */
    static final class RequestMsg {
        final ResourceLocation dimension;

        RequestMsg(ResourceLocation dimension) {
            this.dimension = dimension;
        }

        RequestMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
        }

        static void encode(RequestMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
        }

        static void handle(RequestMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
                return;
            }
            ServerPlayer player = c.getSender();
            if (player == null) {
                return;
            }
            c.enqueueWork(() -> processRequest(player, m));
        }
    }

    /** C2S：保存模板选区。forward 必须是玩家水平朝向。 */
    static final class CaptureMsg {
        final ResourceLocation dimension;
        final BlockPos min;
        final BlockPos max;
        final Direction forward;

        CaptureMsg(ResourceLocation dimension, BlockPos min, BlockPos max, Direction forward) {
            this.dimension = dimension;
            this.min = min;
            this.max = max;
            this.forward = forward;
        }

        CaptureMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
            this.min = buf.readBlockPos();
            this.max = buf.readBlockPos();
            this.forward = buf.readEnum(Direction.class);
        }

        static void encode(CaptureMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
            buf.writeBlockPos(m.min);
            buf.writeBlockPos(m.max);
            buf.writeEnum(m.forward);
        }

        static void handle(CaptureMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
                return;
            }
            ServerPlayer player = c.getSender();
            if (player == null) {
                return;
            }
            c.enqueueWork(() -> processCapture(player, m));
        }
    }

    /** C2S：连接两个道路节点；a 为已选起点，b 为当前点（第二端）。方向由服务端读方块状态。 */
    static final class ConnectMsg {
        final ResourceLocation dimension;
        final BlockPos a;
        final BlockPos b;
        final String template;
        final double bank;
        final double radius;
        final double gradeA;
        final double gradeB;
        final RoadReplaceMode replace;

        ConnectMsg(ResourceLocation dimension, BlockPos a, BlockPos b, String template) {
            this(dimension, a, b, template, 0.0D, 0.0D, 0.0D, 0.0D);
        }

        ConnectMsg(ResourceLocation dimension, BlockPos a, BlockPos b, String template,
                   double bank, double radius, double gradeA, double gradeB) {
            this(dimension, a, b, template, bank, radius, gradeA, gradeB, RoadReplaceMode.ALL);
        }

        ConnectMsg(ResourceLocation dimension, BlockPos a, BlockPos b, String template,
                   double bank, double radius, double gradeA, double gradeB, RoadReplaceMode replace) {
            this.dimension = dimension;
            this.a = a;
            this.b = b;
            this.template = template == null ? "" : template;
            this.bank = bank;
            this.radius = radius;
            this.gradeA = gradeA;
            this.gradeB = gradeB;
            this.replace = replace == null ? RoadReplaceMode.ALL : replace;
        }

        ConnectMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
            this.a = buf.readBlockPos();
            this.b = buf.readBlockPos();
            this.template = buf.readUtf(MAX_TEMPLATE_CHARS);
            this.bank = buf.readDouble();
            this.radius = buf.readDouble();
            this.gradeA = buf.readDouble();
            this.gradeB = buf.readDouble();
            this.replace = RoadReplaceMode.parse(buf.readUtf(16));
        }

        static void encode(ConnectMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
            buf.writeBlockPos(m.a);
            buf.writeBlockPos(m.b);
            buf.writeUtf(m.template, MAX_TEMPLATE_CHARS);
            buf.writeDouble(m.bank);
            buf.writeDouble(m.radius);
            buf.writeDouble(m.gradeA);
            buf.writeDouble(m.gradeB);
            buf.writeUtf(m.replace.name(), 16);
        }

        static void handle(ConnectMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
                return;
            }
            ServerPlayer player = c.getSender();
            if (player == null) {
                return;
            }
            c.enqueueWork(() -> processConnect(player, m));
        }
    }

    /** C2S：编辑当前面对的路段及当前节点坡度，带乐观锁 version。 */
    static final class EditMsg {
        final ResourceLocation dimension;
        final BlockPos node;
        final BlockPos other;
        final String template;
        final double bank;
        final double radius;
        final double grade;
        final long version;
        final BlockPos hit;
        final RoadReplaceMode replace;

        EditMsg(ResourceLocation dimension, BlockPos node, BlockPos other, String template,
                double bank, double radius, double grade, long version, BlockPos hit) {
            this(dimension, node, other, template, bank, radius, grade, version, hit, RoadReplaceMode.ALL);
        }

        EditMsg(ResourceLocation dimension, BlockPos node, BlockPos other, String template,
                double bank, double radius, double grade, long version, BlockPos hit, RoadReplaceMode replace) {
            this.dimension = dimension;
            this.node = node;
            this.other = other;
            this.template = template == null ? "" : template;
            this.bank = bank;
            this.radius = radius;
            this.grade = grade;
            this.version = version;
            this.hit = hit;
            this.replace = replace == null ? RoadReplaceMode.ALL : replace;
        }

        EditMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
            this.node = buf.readBlockPos();
            this.other = buf.readBlockPos();
            this.template = buf.readUtf(MAX_TEMPLATE_CHARS);
            this.bank = buf.readDouble();
            this.radius = buf.readDouble();
            this.grade = buf.readDouble();
            this.version = buf.readVarLong();
            this.hit = buf.readBlockPos();
            this.replace = RoadReplaceMode.parse(buf.readUtf(16));
        }

        static void encode(EditMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
            buf.writeBlockPos(m.node);
            buf.writeBlockPos(m.other);
            buf.writeUtf(m.template, MAX_TEMPLATE_CHARS);
            buf.writeDouble(m.bank);
            buf.writeDouble(m.radius);
            buf.writeDouble(m.grade);
            buf.writeVarLong(m.version);
            buf.writeBlockPos(m.hit);
            buf.writeUtf(m.replace.name(), 16);
        }

        static void handle(EditMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
                return;
            }
            ServerPlayer player = c.getSender();
            if (player == null) {
                return;
            }
            c.enqueueWork(() -> processEdit(player, m));
        }
    }

    /** C2S：撤回发包玩家最近一次道路铺设，只带维度身份。 */
    static final class UndoMsg {
        final ResourceLocation dimension;

        UndoMsg(ResourceLocation dimension) {
            this.dimension = dimension;
        }

        UndoMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
        }

        static void encode(UndoMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
        }

        static void handle(UndoMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
                return;
            }
            ServerPlayer player = c.getSender();
            if (player == null) {
                return;
            }
            c.enqueueWork(() -> processUndo(player, m));
        }
    }

    /** C2S：拆除 a、b 两节点间的路段；hitPos 只用于服务端校验可达与交互权限。 */
    static final class RemoveMsg {
        final ResourceLocation dimension;
        final BlockPos a;
        final BlockPos b;
        final BlockPos hitPos;

        RemoveMsg(ResourceLocation dimension, BlockPos a, BlockPos b, BlockPos hitPos) {
            this.dimension = dimension;
            this.a = a;
            this.b = b;
            this.hitPos = hitPos;
        }

        RemoveMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
            this.a = buf.readBlockPos();
            this.b = buf.readBlockPos();
            this.hitPos = buf.readBlockPos();
        }

        static void encode(RemoveMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
            buf.writeBlockPos(m.a);
            buf.writeBlockPos(m.b);
            buf.writeBlockPos(m.hitPos);
        }

        static void handle(RemoveMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
                return;
            }
            ServerPlayer player = c.getSender();
            if (player == null) {
                return;
            }
            c.enqueueWork(() -> processRemove(player, m));
        }
    }

    /** C2S：载入本地预设文件的单个模板；只改模板表，不修改路段。 */
    static final class InstallTemplateMsg {
        final ResourceLocation dimension;
        final CompoundTag snapshotTag;

        InstallTemplateMsg(ResourceLocation dimension, CompoundTag snapshotTag) {
            this.dimension = dimension;
            this.snapshotTag = snapshotTag;
        }

        InstallTemplateMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
            this.snapshotTag = buf.readBoolean() ? buf.readNbt() : null;
        }

        static void encode(InstallTemplateMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
            buf.writeBoolean(m.snapshotTag != null);
            if (m.snapshotTag != null) {
                buf.writeNbt(m.snapshotTag);
            }
        }

        static void handle(InstallTemplateMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
                return;
            }
            ServerPlayer player = c.getSender();
            if (player == null) {
                return;
            }
            c.enqueueWork(() -> processInstallTemplate(player, m));
        }
    }

    /** S2C：建造被范围内的 MTR 轨道节点拒绝时，客户端把这些节点高亮 30 秒。 */
    static final class HighlightMsg {
        final ResourceLocation dimension;
        final List<BlockPos> nodes;

        HighlightMsg(ResourceLocation dimension, List<BlockPos> nodes) {
            this.dimension = dimension;
            this.nodes = List.copyOf(nodes);
        }

        HighlightMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
            int n = Math.max(0, Math.min(buf.readVarInt(), MAX_HIGHLIGHT_NODES));
            List<BlockPos> list = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(buf.readBlockPos());
            this.nodes = List.copyOf(list);
        }

        static void encode(HighlightMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
            int n = Math.min(m.nodes.size(), MAX_HIGHLIGHT_NODES);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) buf.writeBlockPos(m.nodes.get(i));
        }

        static void handle(HighlightMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_CLIENT) return;
            try {
                c.enqueueWork(() -> {
                    try {
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                                () -> () -> RoadNetClient.highlight(m));
                    } catch (RuntimeException e) {
                        LOG.warn("[lupai:road] 派发轨道节点高亮失败: {}", e.toString());
                    }
                });
            } catch (RuntimeException e) {
                LOG.warn("[lupai:road] 排队轨道节点高亮失败: {}", e.toString());
            }
        }
    }

    /**
      * S2C：一次操作回执或同步。snapshotTag 是 RoadData.encode(snapshot) 的结果，
      * 服务端只编码一次并先量字节数；客户端在 RoadNetClient 里解码后交给 RoadClient。
     */
    static final class ReplyMsg {
        final ResourceLocation dimension;
        final CompoundTag snapshotTag;
        final String action;
        final String value;

        ReplyMsg(ResourceLocation dimension, CompoundTag snapshotTag, String action, String value) {
            this.dimension = dimension;
            this.snapshotTag = snapshotTag;
            this.action = limitText(action, MAX_ACTION_CHARS);
            this.value = limitText(value, MAX_TEXT_CHARS);
        }

        ReplyMsg(FriendlyByteBuf buf) {
            this.dimension = buf.readResourceLocation();
            this.snapshotTag = buf.readBoolean() ? buf.readNbt() : null;
            this.action = buf.readUtf(MAX_ACTION_CHARS);
            this.value = buf.readUtf(MAX_TEXT_CHARS);
        }

        static void encode(ReplyMsg m, FriendlyByteBuf buf) {
            buf.writeResourceLocation(m.dimension);
            buf.writeBoolean(m.snapshotTag != null);
            if (m.snapshotTag != null) {
                buf.writeNbt(m.snapshotTag);
            }
            buf.writeUtf(m.action, MAX_ACTION_CHARS);
            buf.writeUtf(m.value, MAX_TEXT_CHARS);
        }

        static void handle(ReplyMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.setPacketHandled(true);
            if (c.getDirection() != NetworkDirection.PLAY_TO_CLIENT) {
                return;
            }
            try {
                c.enqueueWork(() -> {
                    try {
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                                () -> () -> RoadNetClient.deliver(m));
                    } catch (RuntimeException e) {
                        LOG.warn("[lupai:road] 派发道路回执失败: {}", e.toString());
                    }
                });
            } catch (RuntimeException e) {
                LOG.warn("[lupai:road] 排队道路回执失败: {}", e.toString());
            }
        }
    }
}
