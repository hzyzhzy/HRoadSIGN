package com.hzy.lupai.net;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.poster.PosterLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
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
 * 思路与参考项目 image_map_builder 一致：<b>把图片字节分块传上服务器</b>，
 * 只不过它落到地图画（MapItem），这里直接落到 {@code config/lupai/posters/}，
 * 省掉生成地图的那一大圈，牌面取图仍然是本地读文件 + 缓存。
 * <p>
 * 协议（每块 512 字节，远低于 Forge 自定义包上限）：
 * <ul>
 *   <li>C→S {@link Upload} —— 客户端把自己目录里的图逐块上传；</li>
 *   <li>S→C {@link ListMsg} —— 服务端已有的文件名清单（登录时 + 有新图时）；</li>
 *   <li>C→S {@link Request} —— 客户端请求自己缺的那几张；</li>
 *   <li>S→C {@link Push} —— 服务端把文件逐块推下来。</li>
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
        CHANNEL.messageBuilder(SetFont.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetFont::encode).decoder(SetFont::new)
                .consumerMainThread(SetFont::handle).add();
        CHANNEL.messageBuilder(Push.class, nextId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Push::encode).decoder(Push::new)
                .consumerMainThread(Push::handle).add();
    }

    // ------------------------------------------------------------------ 文件名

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

    // ------------------------------------------------------------------ 分块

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

    // ------------------------------------------------------------------ 服务端存档

    private static final Map<UUID, Session> UPLOADS = new ConcurrentHashMap<>();

    /**
     * 「用这张图」先到了、但图片字节还在上传路上的牌子。
     * <p>
     * 玩家能从文件浏览器里随便挑一张本地新图，那条链路是：
     * 复制进 posters/ → {@link ClientSync#uploadAll} 按 512 字节分块发 → 服务端收齐落盘。
     * 一张 1MB 的图就是两千多个包，落盘明显晚于选图动作，所以不能一发 {@link SetPoster}
     * 就套用（那时 {@code PosterLibrary.indexOfName} 还是 -1，牌子会白掉）。
     * 这里记下来，等 {@link #handleUpload} 写完这个文件再补上 —— 不靠延时猜，大图慢也不会漏。
     */
    private static final Map<UUID, Map<String, List<BlockPos>>> PENDING_SET = new ConcurrentHashMap<>();

    private static void queuePending(UUID pid, String name, BlockPos pos) {
        PENDING_SET.computeIfAbsent(pid, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(name, k -> new java.util.concurrent.CopyOnWriteArrayList<>())
                .add(pos);
        Lupai.LOG.info("图片 {} 还没到服务端，先记下牌子 {} 等上传完成", name, pos);
    }

    private static List<BlockPos> takePending(UUID pid, String name) {
        Map<String, List<BlockPos>> m = PENDING_SET.get(pid);
        if (m == null) return List.of();
        List<BlockPos> got = m.remove(name);
        if (m.isEmpty()) PENDING_SET.remove(pid);
        return got != null ? got : List.of();
    }

    /** 真正把牌面套到方块实体上（原 SetPoster.handle 的主体，抽出来给待办复用） */
    private static void applyPoster(ServerPlayer sp, BlockPos pos, String name) {
        if (!(sp.level().getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
        sbe.setPosterName(name);
        sbe.setPosterIndex(PosterLibrary.indexOfName(name));
        sbe.setManualEdit(false);
        sbe.setCacheKey("");
        sbe.sync();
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
            Lupai.LOG.info("收到图片牌面 {} （{} KB，来自 {}）",
                    name, data.length / 1024, player.getGameProfile().getName());
            // 通知所有人：清单变了（其他人按需拉取）
            for (ServerPlayer other : player.server.getPlayerList().getPlayers()) {
                sendList(other);
            }
            // 有人先点了「用这张图」但当时字节还没到 → 现在落盘了，补上
            for (BlockPos waiting : takePending(pid, name)) {
                applyPoster(player, waiting, name);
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

    // ------------------------------------------------------------------ 客户端下载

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
            PosterLibrary.rescan();
        } catch (IOException e) {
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
    }

    // ================================================================== 消息体

    /**
     * 客户端 → 服务端：改某个文字槽位的内容（路牌文字编辑界面用）。
     * <p>
     * {@code slot} 为空 = 关闭手动编辑并清空全部自定义文字；
     * {@code manual=true} = 同时打开手动开关。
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
    public static final class SetPoster {
        final net.minecraft.core.BlockPos pos;
        final String name;

        public SetPoster(net.minecraft.core.BlockPos pos, String name) {
            this.pos = pos;
            this.name = name == null ? "" : name;
        }

        static void encode(SetPoster m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.name, MAX_NAME);
        }

        SetPoster(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.name = buf.readUtf(MAX_NAME);
        }

        static void handle(SetPoster m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                String name = sanitize(m.name);
                if (name.isEmpty()) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity)) return;
                if (PosterLibrary.indexOfName(name) < 0) {
                    // 刚在文件浏览器里挑中的本地新图，字节还在上传路上
                    // → 先记下，等 handleUpload 落盘后补上
                    queuePending(sp.getUUID(), name, m.pos);
                    return;
                }
                applyPoster(sp, m.pos, name);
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

    // ------------------------------------------------------------------ 客户端侧

    /** 客户端行为：缺什么拉什么；把自己多出来的推上去 */
    public static final class ClientSync {

        private ClientSync() {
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
                CHANNEL.sendToServer(new Request(missing));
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

}
