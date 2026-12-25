package com.hzy.lupai.net;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.item.SignWrenchItem;
import com.hzy.lupai.poster.PosterLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
  * 自定义图片牌面的联网同步。
  * <p>
  * 思路与参考项目 image_map_builder 一致：把图片字节分块传上服务器，
  * 只不过它落到地图画（MapItem），这里直接落到 config/lupai/posters/，
  * 省掉生成地图的那一大圈，牌面取图仍然是本地读文件 + 缓存。
  * <p>
  * 协议（每块 512 字节，远低于 Forge 自定义包上限）：
  * <ul>
  * <li>C→S {@link Upload} —— 客户端把自己目录里的图逐块上传；</li>
  * <li>S→C {@link ListMsg} —— 服务端已有的文件名清单（登录时 + 有新图时）；</li>
  * <li>C→S {@link Request} —— 客户端请求自己缺的那几张；</li>
  * <li>S→C {@link Push} —— 服务端把文件逐块推下来。</li>
  * </ul>
  * 单人游戏两边共用同一个游戏目录，上传/下载都是同路径覆盖，天然一致。
 */
public final class PosterNet {

    private static final String PROTOCOL = "1";
    /** 一块多少字节（参考实现取 512，这里保持一致） */
    public static final int CHUNK = 512;
    /** 单张图上限（超过就不传了，牌面也扛不住） */
    public static final long MAX_FILE_BYTES = 16L * 1024 * 1024;
    private static final int MAX_NAME = 200;
    /** 字体族名上限（系统字体名都很短，128 足够，主要是防止恶意超长包） */
    private static final int MAX_FONT_NAME = 128;
    private static final int MAX_LIST = 4096;

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("lupai", "poster"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private static int nextId;

    private PosterNet() {
    }

    public static void register() {
        CHANNEL.messageBuilder(Upload.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Upload::encode).decoder(Upload::new)
                .consumerMainThread(Upload::handle).add();
        CHANNEL.messageBuilder(Request.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Request::encode).decoder(Request::new)
                .consumerMainThread(Request::handle).add();
        CHANNEL.messageBuilder(ListMsg.class, nextId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ListMsg::encode).decoder(ListMsg::new)
                .consumerMainThread(ListMsg::handle).add();
        CHANNEL.messageBuilder(SetSignText.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetSignText::encode).decoder(SetSignText::new)
                .consumerMainThread(SetSignText::handle).add();
        CHANNEL.messageBuilder(SetPoster.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetPoster::encode).decoder(SetPoster::new)
                .consumerMainThread(SetPoster::handle).add();
        // 只改牌面比例、不改图：比例按钮点击时单独发这个包，避免把选图流程也牵进来
        CHANNEL.messageBuilder(SetPosterRatio.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetPosterRatio::encode).decoder(SetPosterRatio::new)
                .consumerMainThread(SetPosterRatio::handle).add();
        // 出口编号小牌：选图界面改编号/位置时发这个（每侧独立）
        CHANNEL.messageBuilder(SetExit.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetExit::encode).decoder(SetExit::new)
                .consumerMainThread(SetExit::handle).add();
        CHANNEL.messageBuilder(SetFont.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetFont::encode).decoder(SetFont::new)
                .consumerMainThread(SetFont::handle).add();
        CHANNEL.messageBuilder(RoadSignSet.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RoadSignSet::encode).decoder(RoadSignSet::new)
                .consumerMainThread(RoadSignSet::handle).add();
        CHANNEL.messageBuilder(Push.class, nextId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Push::encode).decoder(Push::new)
                .consumerMainThread(Push::handle).add();
        CHANNEL.messageBuilder(LampVisibility.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LampVisibility::encode).decoder(LampVisibility::new)
                .consumerMainThread(LampVisibility::handle).add();
    }

    public record LampVisibility(BlockPos pos, ResourceLocation dimension, boolean hidden) {
        LampVisibility(FriendlyByteBuf buf) {
            this(buf.readBlockPos(), buf.readResourceLocation(), buf.readBoolean());
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeBlockPos(pos);
            buf.writeResourceLocation(dimension);
            buf.writeBoolean(hidden);
        }

        void handle(Supplier<NetworkEvent.Context> ctx) {
            var c = ctx.get();
            ServerPlayer sp = c.getSender();
            if (sp != null && dimension.equals(sp.serverLevel().dimension().location())) {
                CityLampBlockEntity lamp = editableLamp(sp, pos);
                if (lamp != null) lamp.setAdHidden(hidden);
                else rejectLamp(sp, "无法切换广告牌：请手持扳手并靠近可编辑的路灯");
            }
            c.setPacketHandled(true);
        }
    }

    // 文件名

    /** 只留安全字符，防止 ../ 之类的路径穿越 */
    public static String sanitize(String raw) {
        if (raw == null) return "";
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        StringBuilder sb = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-' || c == ' ') {
                sb.append(c);
            }
        }
        String out = sb.toString().trim();
        if (out.length() > MAX_NAME) out = out.substring(0, MAX_NAME);
        String low = out.toLowerCase(Locale.ROOT);
        if (!(low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg"))) return "";
        return out;
    }

    // 分块

    private static List<byte[]> split(byte[] data) {
        List<byte[]> out = new ArrayList<>();
        for (int off = 0; off < data.length; off += CHUNK) {
            int n = Math.min(CHUNK, data.length - off);
            byte[] part = new byte[n];
            System.arraycopy(data, off, part, 0, n);
            out.add(part);
        }
        if (out.isEmpty()) out.add(new byte[0]);
        return out;
    }

    /** 服务端 → 某玩家：把一个文件整份推下去 */
    public static void pushFile(ServerPlayer player, String name, byte[] data) {
        List<byte[]> parts = split(data);
        for (int i = 0; i < parts.size(); i++) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new Push(name, i, parts.size(), parts.get(i)));
        }
    }

    /** 服务端 → 某玩家：已有文件清单 */
    public static void sendList(ServerPlayer player) {
        List<String> names = new ArrayList<>();
        try (Stream<Path> s = Files.list(PosterLibrary.dir())) {
            s.filter(Files::isRegularFile).forEach(p -> {
                String n = sanitize(p.getFileName().toString());
                if (!n.isEmpty()) names.add(n);
            });
        } catch (IOException e) {
            Lupai.LOG.warn("读取图片牌面目录失败", e);
        }
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ListMsg(names));
    }

    // 服务端存档

    private static final Map<UUID, Session> UPLOADS = new ConcurrentHashMap<>();

    /**
      * 「用这张图」先到了、但图片字节还在上传路上的牌子。
      * <p>
      * 玩家能从文件浏览器里随便挑一张本地新图，那条链路是：
      * 复制进 posters/ → {@link ClientSync#uploadAll} 按 512 字节分块发 → 服务端收齐落盘。
      * 一张 1MB 的图就是两千多个包，落盘明显晚于选图动作，所以不能一发 {@link SetPoster}
      * 就套用（那时 PosterLibrary.indexOfName 还是 -1，牌子会白掉）。
      * 这里记下来，等 {@link #handleUpload} 写完这个文件再补上 —— 不靠延时猜，大图慢也不会漏。
     */
    /**
     * 待办的一项：哪块牌 + 哪一侧（0=左 1=右）+ 选图时带的比例编码。
     * 灯杆广告只借这张队列等图片落盘，不认 side/ratio，另带过期时间。
     */
    private record Pending(BlockPos pos, int side, int ratio, boolean lamp, long expiresAt,
                           ResourceLocation dimension, CityLampBlockEntity lampEntity) {
        static Pending sign(BlockPos pos, int side, int ratio) {
            return new Pending(pos, side, ratio, false, Long.MAX_VALUE, null, null);
        }

        static Pending lamp(ServerLevel level, CityLampBlockEntity lamp, long expiresAt) {
            return new Pending(lamp.getBlockPos(), 0, 0, true, expiresAt,
                    level.dimension().location(), lamp);
        }
    }

    private static final Map<UUID, Map<String, List<Pending>>> PENDING_SET = new ConcurrentHashMap<>();
    private static final long LAMP_PENDING_TTL_MS = 10L * 60L * 1000L;

    private static void queuePending(UUID pid, String name, Pending pending) {
        Map<String, List<Pending>> byName = PENDING_SET.computeIfAbsent(pid, k -> new ConcurrentHashMap<>());
        long now = System.currentTimeMillis();
        if (pending.lamp()) {
            // 同一玩家对同一维度的同一杆只认最新选择；过期的灯杆待办顺手清掉。
            byName.values().forEach(l -> l.removeIf(p -> p.lamp()
                    && (p.expiresAt() < now || (p.pos().equals(pending.pos())
                    && pending.dimension().equals(p.dimension())))));
            byName.entrySet().removeIf(en -> en.getValue().isEmpty());
        }
        byName.computeIfAbsent(name, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(pending);
        Lupai.LOG.info("图片 {} 还没到服务端，先记下{} {} 等上传完成",
                name, pending.lamp() ? "灯杆广告" : "牌子", pending.pos());
    }

    private static List<Pending> takePending(UUID pid, String name) {
        Map<String, List<Pending>> m = PENDING_SET.get(pid);
        if (m == null) return List.of();
        List<Pending> got = m.remove(name);
        if (m.isEmpty()) PENDING_SET.remove(pid, m);
        return got != null ? got : List.of();
    }

    /** 灯杆广告已写入或清除后，丢掉同一玩家还挂在其他图片名下的这盏灯的待办。 */
    private static void dropLampPending(UUID pid, CityLampBlockEntity lamp) {
        Map<String, List<Pending>> byName = PENDING_SET.get(pid);
        if (byName == null) return;
        byName.values().forEach(l -> l.removeIf(p -> p.lamp() && p.lampEntity() == lamp));
        byName.entrySet().removeIf(en -> en.getValue().isEmpty());
        if (byName.isEmpty()) PENDING_SET.remove(pid, byName);
    }

    /**
      * 真正把牌面套到方块实体上。
      * @param side 0=左侧牌面（posterName），1=右侧镜像牌面（posterName2）
      * @param ratio 牌面比例编码（0=6:4 1=5:4 2=4:3），一并写入，保证选图时设置的比例不丢
     */
    private static void applyPoster(ServerPlayer sp, BlockPos pos, String name, int side, int ratio) {
        if (!(sp.level().getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
        sbe.setPosterRatio(side, ratio);
        if (side == 1) {
            sbe.setPosterName2(name);
            sbe.setPosterIndex2(PosterLibrary.indexOfName(name));
        } else {
            sbe.setPosterName(name);
            sbe.setPosterIndex(PosterLibrary.indexOfName(name));
        }
        sbe.setManualEdit(false);
        sbe.setCacheKey("");
        sbe.sync();
        notifyWatchers(sp, pos);
    }

    /** 给目标附近、同维的其他玩家发最新图库清单；缺图的客户端收到后会按需请求。 */
    private static void notifyWatchers(ServerPlayer sp, BlockPos pos) {
        // 跨玩家同步的关键一步：SetPoster 只把 posterName 写进 BE 并广播给客户端，
        // 客户端本地不一定有这张图的文件（比如是别人刚上传的、或自己还没拉过）。
        // 这里顺手把最新清单发给这块牌附近的玩家 —— 缺图的客户端收到 List 后会
        // 主动发 Request 把图拉下来（以前 SetPoster 路径完全不发 List，B 永远不知道
        // 服务端多了这张图，只能一直显示占位图）。
        if (sp.server != null) {
            double r2 = 256.0 * 256.0;
            double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
            for (ServerPlayer other : sp.server.getPlayerList().getPlayers()) {
                if (other == sp) continue;                 // 设置者自己刚上传/本来就有
                if (other.level() != sp.level()) continue; // 不同维度看不到这块牌
                if (other.distanceToSqr(cx, cy, cz) > r2) continue;
                sendList(other);
            }
        }
    }

    // 城市路灯广告

    /** 路灯屏幕挂在灯头，允许从灯下操作；超出这个半径的包一律丢弃。 */
    private static final double LAMP_EDIT_RANGE = 24.0;

    /** 灯杆只认持有扳手、在该维度已加载区块内的可建造玩家；任一条件不满足返回 null。 */
    private static CityLampBlockEntity editableLamp(ServerPlayer sp, BlockPos pos) {
        if (sp == null || pos == null || sp.hasDisconnected() || sp.isSpectator() || !sp.mayBuild()) return null;
        if (!holdsWrench(sp)) return null;
        ServerLevel level = sp.serverLevel();
        if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)) return null;
        if (!(level.getBlockEntity(pos) instanceof CityLampBlockEntity lamp)) return null;
        if (!CityLampSpec.isAd(lamp.lampId())) return null;
        // ServerPlayer.mayInteract 还包含游戏模式交互限制，Level 的检查管出生点保护。
        if (!level.mayInteract(sp, pos) || !sp.mayInteract(level, pos)) return null;
        double dx = sp.getX() - (pos.getX() + 0.5);
        double dy = sp.getY() - (pos.getY() + 0.5);
        double dz = sp.getZ() - (pos.getZ() + 0.5);
        if (dx * dx + dy * dy + dz * dz > LAMP_EDIT_RANGE * LAMP_EDIT_RANGE) return null;
        return lamp;
    }

    private static boolean holdsWrench(ServerPlayer sp) {
        return sp.getMainHandItem().getItem() instanceof SignWrenchItem
                || sp.getOffhandItem().getItem() instanceof SignWrenchItem;
    }

    /** 仅已加载且确为路灯的坐标走灯杆分支，避免拿灯杆包去触碰海报牌或加载未加载区块。 */
    private static boolean isLoadedLamp(ServerPlayer sp, BlockPos pos) {
        if (sp == null || pos == null) return false;
        ServerLevel level = sp.serverLevel();
        return level.isInWorldBounds(pos) && level.isLoaded(pos)
                && level.getBlockEntity(pos) instanceof CityLampBlockEntity;
    }

    /**
     * 只认服务端本地图库里能解码的 png/jpg，文件名本身必须就是白名单形式。
     * 目录 mtime 只有毫秒精度，新落盘的文件索引里查不到时强制重扫一次再认。
     */
    private static PosterLibrary.Entry serverPoster(String rawName) {
        if (rawName == null) return null;
        String name = rawName.trim();
        if (name.isEmpty() || name.length() > MAX_NAME || !name.equals(sanitize(name))) return null;
        Path file = PosterLibrary.dir().resolve(name);
        try {
            if (!Files.isRegularFile(file)) return null;
            long size = Files.size(file);
            if (size <= 0 || size > MAX_FILE_BYTES) return null;
        } catch (IOException e) {
            return null;
        }
        PosterLibrary.Entry entry = PosterLibrary.byName(name);
        if (entry == null) {
            PosterLibrary.rescan();
            entry = PosterLibrary.byName(name);
        }
        return entry;
    }

    public static boolean validCopiedPoster(String name) {
        return name.isEmpty() || name.equals(sanitize(name)) && serverPoster(name) != null;
    }

    public static void applyCopiedPoster(ServerPlayer player, CityLampBlockEntity lamp, String name, boolean hidden) {
        dropLampPending(player.getUUID(), lamp);
        lamp.setPosterName(name);
        if (lamp.isAdHidden() != hidden) lamp.setAdHidden(hidden);
        else lamp.sync();
    }

    /** 调用前必须已通过 editableLamp；文件无效时不写入并返回 false。 */
    private static boolean writeLampPoster(ServerPlayer sp, CityLampBlockEntity lamp, String rawName) {
        PosterLibrary.Entry entry = serverPoster(rawName);
        if (entry == null) return false;
        lamp.setPosterName(entry.fileName);
        lamp.sync();
        dropLampPending(sp.getUUID(), lamp);
        notifyWatchers(sp, lamp.getBlockPos());
        return true;
    }

    /** 落盘后补写只认排队时那盏实体、那个维度；切维后同坐标或拆掉重放的灯都不写。 */
    private static CityLampBlockEntity editablePendingLamp(ServerPlayer sp, Pending pending) {
        if (pending.dimension() == null || pending.lampEntity() == null) return null;
        ServerLevel level = sp.serverLevel();
        if (!level.dimension().location().equals(pending.dimension())) return null;
        CityLampBlockEntity lamp = editableLamp(sp, pending.pos());
        return lamp == pending.lampEntity() ? lamp : null;
    }

    private static void clearLampPoster(ServerPlayer sp, CityLampBlockEntity lamp) {
        lamp.setPosterName("");
        lamp.sync();
        dropLampPending(sp.getUUID(), lamp);
    }

    private static void rejectLamp(ServerPlayer sp, String message) {
        sp.displayClientMessage(Component.literal(message), true);
    }

    private static void handleLampPoster(ServerPlayer sp, BlockPos pos, String rawName) {
        CityLampBlockEntity lamp = editableLamp(sp, pos);
        if (lamp == null) {
            rejectLamp(sp, "路灯广告未更新：需带广告位的款式、手持扳手、可建造状态、同维度已加载且在 24 格内");
            return;
        }
        // 选图界面的“恢复默认”只发精确空串；带空白的名字不算清除。
        if (rawName != null && rawName.isEmpty()) {
            clearLampPoster(sp, lamp);
            return;
        }
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty() || name.length() > MAX_NAME || !name.equals(sanitize(name))) {
            rejectLamp(sp, "路灯广告只接受本地图库里的 png/jpg 文件名");
            return;
        }
        if (!Files.isRegularFile(PosterLibrary.dir().resolve(name))) {
            // 图片字节还在上传：先排队，落盘后再走同一套完整校验写入；这期间灯箱保持原广告。
            queuePending(sp.getUUID(), name,
                    Pending.lamp(sp.serverLevel(), lamp, System.currentTimeMillis() + LAMP_PENDING_TTL_MS));
            return;
        }
        if (!writeLampPoster(sp, lamp, name)) {
            rejectLamp(sp, "路灯广告未更新：这张图在服务端图库里无法识别或超出大小限制");
        }
    }

    private static final class Session {
        final UUID id;
        final String name;
        final int chunkCount;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int next;

        Session(UUID id, String name, int chunkCount) {
            this.id = id;
            this.name = name;
            this.chunkCount = chunkCount;
        }
    }

    private static void handleUpload(ServerPlayer player, Upload msg) {
        if (player == null) return;
        String name = sanitize(msg.name);
        if (name.isEmpty() || msg.chunkCount < 1 || msg.chunkIndex < 0
                || msg.chunkIndex >= msg.chunkCount || msg.data.length > CHUNK) {
            return;
        }
        UUID pid = player.getUUID();
        if (msg.chunkIndex == 0) {
            UPLOADS.put(pid, new Session(msg.uploadId, name, msg.chunkCount));
        }
        Session s = UPLOADS.get(pid);
        if (s == null || !s.id.equals(msg.uploadId) || !s.name.equals(name)
                || s.chunkCount != msg.chunkCount || s.next != msg.chunkIndex) {
            UPLOADS.remove(pid);
            return;
        }
        s.bytes.write(msg.data, 0, msg.data.length);
        s.next++;
        if (s.next < s.chunkCount) {
            if (s.bytes.size() > MAX_FILE_BYTES) UPLOADS.remove(pid);
            return;
        }
        UPLOADS.remove(pid);
        byte[] data = s.bytes.toByteArray();
        if (data.length == 0) return;

        Path target = PosterLibrary.dir().resolve(name);
        try {
            Files.write(target, data);
            // 写完必须强制刷新服务端索引：rescanIfChanged 只看目录 mtime（毫秒），
            // 若和上次扫描落在同一毫秒内，indexOfName 会误判「图不存在」→ SetPoster
            // 被塞进 pending，而 handleUpload 已经走完不会再来补，牌子永远白着。
            PosterLibrary.rescan();
            Lupai.LOG.info("收到图片牌面 {} （{} KB，来自 {}）",
                    name, data.length / 1024, player.getGameProfile().getName());
            // 通知所有人：清单变了（其他人按需拉取）
            for (ServerPlayer other : player.server.getPlayerList().getPlayers()) {
                sendList(other);
            }
            // 有人先点了「用这张图」但当时字节还没到 → 现在落盘了，补上
            for (Pending waiting : takePending(pid, name)) {
                if (waiting.expiresAt() < System.currentTimeMillis()) continue;
                if (waiting.lamp()) {
                    CityLampBlockEntity lamp = editablePendingLamp(player, waiting);
                    if (lamp != null) writeLampPoster(player, lamp, name);
                } else {
                    applyPoster(player, waiting.pos(), name, waiting.side(), waiting.ratio());
                }
            }
        } catch (IOException e) {
            Lupai.LOG.error("保存图片牌面失败 {}", target, e);
        }
    }

    private static void handleRequest(ServerPlayer player, Request msg) {
        if (player == null) return;
        for (String raw : msg.names) {
            String name = sanitize(raw);
            if (name.isEmpty()) continue;
            Path p = PosterLibrary.dir().resolve(name);
            try {
                if (!Files.isRegularFile(p)) continue;
                if (Files.size(p) > MAX_FILE_BYTES) continue;
                pushFile(player, name, Files.readAllBytes(p));
            } catch (IOException e) {
                Lupai.LOG.warn("推送图片失败 {}", p, e);
            }
        }
    }

    // 客户端下载

    private static final Map<String, ByteArrayOutputStream> DOWNLOADS = new ConcurrentHashMap<>();

    private static void handlePush(Push msg) {
        String name = sanitize(msg.name);
        if (name.isEmpty() || msg.chunkCount < 1 || msg.chunkIndex < 0
                || msg.chunkIndex >= msg.chunkCount || msg.data.length > CHUNK) {
            return;
        }
        ByteArrayOutputStream out = DOWNLOADS.computeIfAbsent(name, k -> new ByteArrayOutputStream());
        out.write(msg.data, 0, msg.data.length);
        if (msg.chunkIndex + 1 < msg.chunkCount) {
            if (out.size() > MAX_FILE_BYTES) DOWNLOADS.remove(name);
            return;
        }
        DOWNLOADS.remove(name);
        Path target = PosterLibrary.dir().resolve(name);
        try {
            Files.write(target, out.toByteArray());
            Lupai.LOG.info("已同步图片牌面 {}（{} KB）", name, out.size() / 1024);
            // 客户端图库版本在这里自增（rescan 里 revision++），渲染器的贴图签名会跟着变，
            // 原先显示「把 png/jpg 放进 posters/」占位图的牌会自动重画成真图
            PosterLibrary.rescan();
            // 这一张下完了，解除「下载中」标记，允许多久之后再请求别的/重试
            ClientSync.onDownloadDone(name);
        } catch (IOException e) {
            // 写盘失败也要解除标记，否则这个文件名会永远卡在「下载中」不再重试
            ClientSync.onDownloadDone(name);
            Lupai.LOG.error("写入图片牌面失败 {}", target, e);
        }
    }

    /** 玩家进来先把清单发过去，客户端自己算缺哪些（单人游戏也走这条路） */
    @Mod.EventBusSubscriber(modid = Lupai.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class ServerEvents {
        @SubscribeEvent
        public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
            if (e.getEntity() instanceof ServerPlayer sp) {
                sendList(sp);
            }
        }

        /** 灯杆待办要求玩家在线持扳手等待落盘；下线即作废，海报牌待办保持原语义。 */
        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
            if (!(e.getEntity() instanceof ServerPlayer sp)) return;
            Map<String, List<Pending>> byName = PENDING_SET.get(sp.getUUID());
            if (byName == null) return;
            byName.values().forEach(l -> l.removeIf(Pending::lamp));
            byName.entrySet().removeIf(en -> en.getValue().isEmpty());
            if (byName.isEmpty()) PENDING_SET.remove(sp.getUUID(), byName);
        }
    }

    // 消息体

    /**
      * 客户端 → 服务端：改某个文字槽位的内容（路牌文字编辑界面用）。
      * <p>
      * slot 为空 = 关闭手动编辑并清空全部自定义文字；
      * manual=true = 同时打开手动开关。
     */
    public static final class SetSignText {
        final net.minecraft.core.BlockPos pos;
        final String slot;
        final String text;
        final boolean manual;

        public SetSignText(net.minecraft.core.BlockPos pos, String slot, String text, boolean manual) {
            this.pos = pos;
            this.slot = slot == null ? "" : slot;
            this.text = text == null ? "" : text;
            this.manual = manual;
        }

        static void encode(SetSignText m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.slot, 64);
            buf.writeUtf(m.text, 256);
            buf.writeBoolean(m.manual);
        }

        SetSignText(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.slot = buf.readUtf(64);
            this.text = buf.readUtf(256);
            this.manual = buf.readBoolean();
        }

        static void handle(SetSignText m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
                sbe.setManualEdit(m.manual);
                // 全是问号 = 中文输入法没把字送进游戏（MC 1.20.1 的 EditBox 老问题），给个提示
                if (!m.text.isEmpty() && m.text.matches("\\?+")) {
                    sp.displayClientMessage(net.minecraft.network.chat.Component.literal(
                            "§e中文没能输入进游戏（输入法问题）：请点界面上的「粘贴」按钮，"
                                    + "或用 /lupai sign text " + m.slot + " <文字>"), false);
                }
                if (m.slot.isEmpty()) {
                    // 只有在「关掉手动编辑」时才清空 —— 打开手动编辑这个动作本身
                    // 不能把已经保存的文字擦掉（之前就是这么丢的）
                    if (!m.manual) sbe.clearCustomText();
                } else {
                    sbe.setCustomText(m.slot, m.text);
                }
                sbe.setCacheKey("");
                sbe.sync();
            });
            c.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：把某块海报牌换成指定图片（选图界面点完发这个） */
    /** 客户端 → 服务端：道路标牌方块上下两槽整包（形状 / 图案图标下标 / 底色下标 / 显示开关） */
    public static final class RoadSignSet {
        final net.minecraft.core.BlockPos pos;
        final int sh0, sh1, ic0, ic1, co0, co1;
        final boolean on0, on1;
        final float w0, w1, h0, h1;
        final String p0, p1;

        public RoadSignSet(net.minecraft.core.BlockPos pos, int sh0, int sh1, int ic0, int ic1, int co0, int co1,
                           boolean on0, boolean on1, float w0, float w1, float h0, float h1, String p0, String p1) {
            this.pos = pos;
            this.sh0 = sh0; this.sh1 = sh1;
            this.ic0 = ic0; this.ic1 = ic1;
            this.co0 = co0; this.co1 = co1;
            this.on0 = on0; this.on1 = on1;
            this.w0 = w0; this.w1 = w1; this.h0 = h0; this.h1 = h1;
            this.p0 = p0 == null ? "" : p0; this.p1 = p1 == null ? "" : p1;
        }

        static void encode(RoadSignSet m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeByte(m.sh0); buf.writeByte(m.sh1);
            buf.writeInt(m.ic0); buf.writeInt(m.ic1);
            buf.writeByte(m.co0); buf.writeByte(m.co1);
            buf.writeByte(m.on0 ? 1 : 0); buf.writeByte(m.on1 ? 1 : 0);
            buf.writeFloat(m.w0); buf.writeFloat(m.w1); buf.writeFloat(m.h0); buf.writeFloat(m.h1);
            buf.writeUtf(m.p0, MAX_NAME); buf.writeUtf(m.p1, MAX_NAME);
        }

        RoadSignSet(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.sh0 = buf.readByte(); this.sh1 = buf.readByte();
            this.ic0 = buf.readInt(); this.ic1 = buf.readInt();
            this.co0 = buf.readByte(); this.co1 = buf.readByte();
            this.on0 = buf.readByte() != 0; this.on1 = buf.readByte() != 0;
            this.w0 = buf.readFloat(); this.w1 = buf.readFloat(); this.h0 = buf.readFloat(); this.h1 = buf.readFloat();
            this.p0 = buf.readUtf(MAX_NAME); this.p1 = buf.readUtf(MAX_NAME);
        }

        static void handle(RoadSignSet m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (sp.level().getBlockEntity(m.pos) instanceof com.hzy.lupai.block.RoadSignBlockEntity be) {
                    be.applyAll(m.sh0, m.sh1, m.ic0, m.ic1, m.co0, m.co1, m.on0, m.on1,
                            m.w0, m.w1, m.h0, m.h1, m.p0, m.p1);
                    com.hzy.lupai.data.LastRoadSign.record(sp.serverLevel(), sp.getUUID(), be);
                }
            });
            c.setPacketHandled(true);
        }
    }

    public static final class SetPoster {
        final net.minecraft.core.BlockPos pos;
        final String name;
        /** 0=左侧牌面，1=右侧镜像牌面（海报牌双面） */
        final int side;
        /** 牌面比例编码：0=6:4（默认） 1=5:4 2=4:3 */
        final int ratio;

        public SetPoster(net.minecraft.core.BlockPos pos, String name) {
            this(pos, name, 0, 0);
        }

        /** 兼容旧调用：只给左右侧，比例用默认 6:4 */
        public SetPoster(net.minecraft.core.BlockPos pos, String name, int side) {
            this(pos, name, side, 0);
        }

        public SetPoster(net.minecraft.core.BlockPos pos, String name, int side, int ratio) {
            this.pos = pos;
            this.name = name == null ? "" : name;
            this.side = side == 1 ? 1 : 0;
            this.ratio = ratio < 0 || ratio > 2 ? 0 : ratio;
        }

        static void encode(SetPoster m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.name, MAX_NAME);
            buf.writeByte(m.side);
            buf.writeByte(m.ratio);
        }

        SetPoster(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.name = buf.readUtf(MAX_NAME);
            this.side = buf.readByte() == 1 ? 1 : 0;
            this.ratio = buf.readByte();
        }

        static void handle(SetPoster m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null || m.pos == null) return;
                ServerLevel level = sp.serverLevel();
                if (!level.isInWorldBounds(m.pos) || !level.isLoaded(m.pos)) return;
                // 路灯只沿用这个包的 pos/name；side/ratio 只属于海报牌，灯杆分支不读取。
                if (isLoadedLamp(sp, m.pos)) {
                    handleLampPoster(sp, m.pos, m.name);
                    return;
                }
                String name = sanitize(m.name);
                if (name.isEmpty()) return;
                if (!(level.getBlockEntity(m.pos) instanceof com.hzy.lupai.block.SignBlockEntity)) return;
                if (PosterLibrary.indexOfName(name) < 0) {
                    // 刚在文件浏览器里挑中的本地新图，字节还在上传路上
                    // → 先记下，等 handleUpload 落盘后补上
                    queuePending(sp.getUUID(), name, Pending.sign(m.pos, m.side, m.ratio));
                    return;
                }
                applyPoster(sp, m.pos, name, m.side, m.ratio);
            });
            c.setPacketHandled(true);
        }
    }

    /**
      * 客户端 → 服务端：只改某块海报牌某一侧的比例（不改图片）。
      * <p>
      * 比例是每块牌、每侧独立的，由界面上的「比例」按钮循环发送；
      * 服务端改完 sync() 一次，其他客户端就能从 BE 同步看到新比例。
     */
    public static final class SetPosterRatio {
        final net.minecraft.core.BlockPos pos;
        /** 0=左侧/单面，1=右侧 */
        final int side;
        /** 0=6:4 1=5:4 2=4:3 */
        final int ratio;

        public SetPosterRatio(net.minecraft.core.BlockPos pos, int side, int ratio) {
            this.pos = pos;
            this.side = side == 1 ? 1 : 0;
            this.ratio = ratio < 0 || ratio > 2 ? 0 : ratio;
        }

        static void encode(SetPosterRatio m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeByte(m.side);
            buf.writeByte(m.ratio);
        }

        SetPosterRatio(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.side = buf.readByte() == 1 ? 1 : 0;
            this.ratio = buf.readByte();
        }

        static void handle(SetPosterRatio m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
                // setPosterRatio(side, v) 内部会钳制非法值
                sbe.setPosterRatio(m.side, m.ratio);
                sbe.sync();
            });
            c.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：改这块牌面文字用的字体（系统字体族名，空串 = 模组自带 sign.ttf） */
    public static final class SetFont {
        final BlockPos pos;
        final String family;

        public SetFont(BlockPos pos, String family) {
            this.pos = pos;
            this.family = family == null ? "" : family;
        }

        static void encode(SetFont m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.family, MAX_FONT_NAME);
        }

        SetFont(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.family = buf.readUtf(MAX_FONT_NAME);
        }

        static void handle(SetFont m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
                sbe.setFontFamily(m.family);
                // sync 会把方块实体数据广播给所有客户端 —— 字体是写进 NBT 的，
                // 所以其他玩家那边也会切到同一个字体（前提是他们装了这个字体）
                sbe.sync();
                Lupai.LOG.info("牌面字体已设为「{}」 pos={} by {}",
                        m.family.isEmpty() ? "内置 sign.ttf" : m.family, m.pos,
                        sp.getGameProfile().getName());
            });
            c.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：一块图片数据 */
    public static final class Upload {
        final UUID uploadId;
        final String name;
        final int chunkIndex;
        final int chunkCount;
        final byte[] data;

        Upload(UUID uploadId, String name, int chunkIndex, int chunkCount, byte[] data) {
            this.uploadId = uploadId;
            this.name = name;
            this.chunkIndex = chunkIndex;
            this.chunkCount = chunkCount;
            this.data = data;
        }

        static void encode(Upload m, FriendlyByteBuf buf) {
            buf.writeUUID(m.uploadId);
            buf.writeUtf(m.name, MAX_NAME);
            buf.writeVarInt(m.chunkIndex);
            buf.writeVarInt(m.chunkCount);
            buf.writeByteArray(m.data);
        }

        Upload(FriendlyByteBuf buf) {
            this.uploadId = buf.readUUID();
            this.name = buf.readUtf(MAX_NAME);
            this.chunkIndex = buf.readVarInt();
            this.chunkCount = buf.readVarInt();
            this.data = buf.readByteArray(CHUNK);
        }

        static void handle(Upload m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> handleUpload(sp, m));
            c.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：我需要这些文件 */
    public static final class Request {
        final List<String> names;

        public Request(List<String> names) {
            this.names = names;
        }

        static void encode(Request m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.names.size());
            for (String n : m.names) buf.writeUtf(n, MAX_NAME);
        }

        Request(FriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), MAX_LIST);
            List<String> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(buf.readUtf(MAX_NAME));
            this.names = list;
        }

        static void handle(Request m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> handleRequest(sp, m));
            c.setPacketHandled(true);
        }
    }

    /** 服务端 → 客户端：我这儿有哪些图 */
    public static final class ListMsg {
        final List<String> names;

        ListMsg(List<String> names) {
            this.names = names;
        }

        static void encode(ListMsg m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.names.size());
            for (String n : m.names) buf.writeUtf(n, MAX_NAME);
        }

        ListMsg(FriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), MAX_LIST);
            List<String> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(buf.readUtf(MAX_NAME));
            this.names = list;
        }

        static void handle(ListMsg m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.enqueueWork(() -> ClientSync.onList(m.names));
            c.setPacketHandled(true);
        }
    }

    /** 服务端 → 客户端：一块图片数据 */
    public static final class Push {
        final String name;
        final int chunkIndex;
        final int chunkCount;
        final byte[] data;

        Push(String name, int chunkIndex, int chunkCount, byte[] data) {
            this.name = name;
            this.chunkIndex = chunkIndex;
            this.chunkCount = chunkCount;
            this.data = data;
        }

        static void encode(Push m, FriendlyByteBuf buf) {
            buf.writeUtf(m.name, MAX_NAME);
            buf.writeVarInt(m.chunkIndex);
            buf.writeVarInt(m.chunkCount);
            buf.writeByteArray(m.data);
        }

        Push(FriendlyByteBuf buf) {
            this.name = buf.readUtf(MAX_NAME);
            this.chunkIndex = buf.readVarInt();
            this.chunkCount = buf.readVarInt();
            this.data = buf.readByteArray(CHUNK);
        }

        static void handle(Push m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            c.enqueueWork(() -> handlePush(m));
            c.setPacketHandled(true);
        }
    }

    // 客户端侧

    /** 客户端行为：缺什么拉什么；把自己多出来的推上去 */
    public static final class ClientSync {

        /**
          * 正在向服务端请求/下载中的文件名。
          * <p>
          * 必须去重：一份 List 可能短时间发两次（上传广播 + SetPoster 广播），
          * 渲染器/方块实体同步也可能补发 Request。如果同一个文件名并发请求两遍，
          * 服务端会 pushFile 两遍，而客户端的 DOWNLOADS 是「按文件名一个桶」，
          * 两路分块交错写入会把图片写坏。
         */
        private static final java.util.Set<String> DOWNLOADING = ConcurrentHashMap.newKeySet();
        /** 文件名 → 最近一次请求发出的时间（毫秒）；配合 DOWNLOADING 处理「服务端根本没有」的超时重试 */
        private static final Map<String, Long> REQUEST_AT = new ConcurrentHashMap<>();
        /** 超过这么久没下完就认为请求丢了（或服务端根本没有这张图），允许重发。
          * 设大一些：16MB 的图在慢网下也可能传一分钟以上，超时太短会重发第二路请求，
          * Push 包里没有会话 id、两路分块交错会把图写坏。 */
        private static final long DOWNLOAD_TIMEOUT_MS = 120_000L;

        private ClientSync() {
        }

        /** 一次下载写完（成功或失败）后调用：解除去重标记 */
        static void onDownloadDone(String name) {
            if (name == null) return;
            DOWNLOADING.remove(name);
            REQUEST_AT.remove(name);
        }

        /**
          * 客户端发现本地没有某张图时主动向服务端要。
          * <p>
          * 这是跨玩家同步的兜底入口：以前只有收到 ListMsg 时才会发 Request，可
          * 「玩家 A 选一张服务端已有的图 → SetPoster → BE 同步给 B」这条路完全不发 List，
          * B 本地没有文件就只会一直画占位图，没人去拉。现在渲染器（SignDataProvider）
          * 和方块实体同步（SignBlockEntity.load）发现缺图都会走这里。
         */
        public static void requestMissing(String rawName) {
            if (rawName == null || rawName.isEmpty()) return;
            // 专用服务器上绝不能碰 Minecraft 客户端类；这里再兜一层
            if (net.minecraftforge.fml.loading.FMLEnvironment.dist
                    != net.minecraftforge.api.distmarker.Dist.CLIENT) return;
            String name = sanitize(rawName);
            if (name.isEmpty()) return;
            // 本地已经有（能解码出来的）文件，不用请求
            if (PosterLibrary.byName(name) != null) return;
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc == null || mc.getConnection() == null || mc.player == null) return; // 还没进服
            requestNames(List.of(name));
        }

        /**
          * 发出一批缺图请求；已在下载中（且未超时）的名字会被跳过。
         */
        private static void requestNames(List<String> rawNames) {
            List<String> ask = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (String raw : rawNames) {
                String name = sanitize(raw);
                if (name.isEmpty() || ask.contains(name)) continue;
                Long startedAt = REQUEST_AT.get(name);
                if (DOWNLOADING.contains(name) && startedAt != null
                        && now - startedAt < DOWNLOAD_TIMEOUT_MS) {
                    continue; // 这个文件正在下，别再发一遍（避免两路分块交错写坏）
                }
                DOWNLOADING.add(name);
                REQUEST_AT.put(name, now);
                ask.add(name);
            }
            if (ask.isEmpty()) return;
            CHANNEL.sendToServer(new Request(ask));
        }

        public static void onList(List<String> serverNames) {
            List<String> missing = new ArrayList<>();
            for (String n : serverNames) {
                String name = sanitize(n);
                if (name.isEmpty()) continue;
                Path p = PosterLibrary.dir().resolve(name);
                if (!Files.isRegularFile(p)) missing.add(name);
            }
            if (!missing.isEmpty()) {
                requestNames(missing);
            }
            // 本地有、服务端没有的 → 推上去（"丢进文件夹就同步"）
            List<String> push = new ArrayList<>();
            for (PosterLibrary.Entry e : PosterLibrary.all()) {
                if (!serverNames.contains(e.fileName)) push.add(e.fileName);
            }
            if (!push.isEmpty()) {
                uploadAll(push);
            }
        }

        /** 把本地文件逐块上传（每个文件一个 UUID 会话，顺序发） */
        public static void uploadAll(List<String> names) {
            for (String name : names) {
                Path p = PosterLibrary.dir().resolve(name);
                try {
                    if (!Files.isRegularFile(p)) continue;
                    if (Files.size(p) > MAX_FILE_BYTES) continue;
                    byte[] data = Files.readAllBytes(p);
                    List<byte[]> parts = split(data);
                    UUID id = UUID.randomUUID();
                    for (int i = 0; i < parts.size(); i++) {
                        CHANNEL.sendToServer(new Upload(id, name, i, parts.size(), parts.get(i)));
                    }
                } catch (IOException e) {
                    Lupai.LOG.warn("上传图片失败 {}", p, e);
                }
            }
        }
    }


    /** 客户端 → 服务端：设置海报牌某侧的出口编号小牌（编号文字 + 位置 右上/左上） */
    public static final class SetExit {
        final net.minecraft.core.BlockPos pos;
        final int side;
        final String code;
        final int corner;

        public SetExit(net.minecraft.core.BlockPos pos, int side, String code, int corner) {
            this.pos = pos;
            this.side = side == 1 ? 1 : 0;
            this.code = code == null ? "" : code;
            this.corner = corner == 1 ? 1 : 0;
        }

        static void encode(SetExit m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeByte(m.side);
            buf.writeUtf(m.code, 32);
            buf.writeByte(m.corner);
        }

        SetExit(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.side = buf.readByte() == 1 ? 1 : 0;
            this.code = buf.readUtf(32);
            this.corner = buf.readByte() == 1 ? 1 : 0;
        }

        static void handle(SetExit m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            com.hzy.lupai.Lupai.LOG.debug("SetExit pos={} side={} code='{}' corner={}",
                    m.pos, m.side, m.code, m.corner);
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
                sbe.setExitCode(m.side, m.code == null ? "" : m.code.trim());
                sbe.setExitCorner(m.side, m.corner);
                sbe.sync();
            });
            c.setPacketHandled(true);
        }
    }
}
