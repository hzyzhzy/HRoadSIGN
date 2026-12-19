# -*- coding: utf-8 -*-
"""PosterNet：SetPoster 加 side（0=左 1=右）；待办队列顺带记 side；applyPoster 按 side 写实体。"""
import io, sys

P = r'src\main\java\com\hzy\lupai\net\PosterNet.java'
s = io.open(P, encoding='utf-8').read()
if 'applyPoster(ServerPlayer sp, BlockPos pos, String name, int side)' in s:
    print('已改过'); sys.exit(0)

# ---- 1) PENDING_SET: List<BlockPos> -> List<Pending> ----
old = '''    private static final Map<UUID, Map<String, List<BlockPos>>> PENDING_SET = new ConcurrentHashMap<>();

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
    }'''

new = '''    /** 待办的一项：哪块牌 + 哪一侧（0=左 1=右） */
    private record Pending(BlockPos pos, int side) {
    }

    private static final Map<UUID, Map<String, List<Pending>>> PENDING_SET = new ConcurrentHashMap<>();

    private static void queuePending(UUID pid, String name, BlockPos pos, int side) {
        PENDING_SET.computeIfAbsent(pid, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(name, k -> new java.util.concurrent.CopyOnWriteArrayList<>())
                .add(new Pending(pos, side));
        Lupai.LOG.info("图片 {} 还没到服务端，先记下牌子 {} side={} 等上传完成", name, pos, side);
    }

    private static List<Pending> takePending(UUID pid, String name) {
        Map<String, List<Pending>> m = PENDING_SET.get(pid);
        if (m == null) return List.of();
        List<Pending> got = m.remove(name);
        if (m.isEmpty()) PENDING_SET.remove(pid);
        return got != null ? got : List.of();
    }

    /**
     * 真正把牌面套到方块实体上。
     * @param side 0=左侧牌面（posterName），1=右侧镜像牌面（posterName2）
     */
    private static void applyPoster(ServerPlayer sp, BlockPos pos, String name, int side) {
        if (!(sp.level().getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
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
    }'''
assert old in s, 'PENDING_SET 段未匹配'
s = s.replace(old, new, 1)

# ---- 2) handleUpload 里的 takePending 循环 ----
old2 = '''            for (BlockPos waiting : takePending(pid, name)) {
                applyPoster(player, waiting, name);
            }'''
new2 = '''            for (Pending waiting : takePending(pid, name)) {
                applyPoster(player, waiting.pos(), name, waiting.side());
            }'''
assert old2 in s, 'takePending 循环未匹配'
s = s.replace(old2, new2, 1)

# ---- 3) SetPoster 加 side ----
old3 = '''    public static final class SetPoster {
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
        }'''
new3 = '''    public static final class SetPoster {
        final net.minecraft.core.BlockPos pos;
        final String name;
        /** 0=左侧牌面，1=右侧镜像牌面（海报牌双面） */
        final int side;

        public SetPoster(net.minecraft.core.BlockPos pos, String name) {
            this(pos, name, 0);
        }

        public SetPoster(net.minecraft.core.BlockPos pos, String name, int side) {
            this.pos = pos;
            this.name = name == null ? "" : name;
            this.side = side == 1 ? 1 : 0;
        }

        static void encode(SetPoster m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.name, MAX_NAME);
            buf.writeByte(m.side);
        }

        SetPoster(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.name = buf.readUtf(MAX_NAME);
            this.side = buf.readByte() == 1 ? 1 : 0;
        }'''
assert old3 in s, 'SetPoster 未匹配'
s = s.replace(old3, new3, 1)

# ---- 4) handle 里的调用 ----
s = s.replace('queuePending(sp.getUUID(), name, m.pos);', 'queuePending(sp.getUUID(), name, m.pos, m.side);', 1)
s = s.replace('applyPoster(sp, m.pos, name);', 'applyPoster(sp, m.pos, name, m.side);', 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('PosterNet 已改：SetPoster 带 side，待办带 side，applyPoster 按 side 写字段')
