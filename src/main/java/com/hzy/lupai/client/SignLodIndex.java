package com.hzy.lupai.client;

import com.hzy.lupai.block.SignBlockEntity;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * 路牌位置索引（客户端）。
 * <p>
 * 方块实体只存在于<b>已加载的区块</b>里，超出视距一旦区块卸载，牌子就从渲染列表里消失了。
 * 所以这里在每次 BE 正常渲染时把它的位置记下来，之后即使区块卸载，
 * 也能在 {@link SignLodRenderer} 里按记录的位置继续画一个低模（牌面薄板 + 立柱）。
 * <p>
 * 记的是"见过的地方"，不是凭空推测 —— 所以只有玩家实际探索过的区域才会有远景牌子。
 */
public final class SignLodIndex {

    /** 一条记录：位置 + 朝向 + 是不是大牌 */
    public record Entry(int x, int y, int z, int facing, boolean big) {
        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }
    }

    private static final Map<Long, Entry> MAP = new HashMap<>();

    private SignLodIndex() {
    }

    private static long key(BlockPos p) {
        return p.asLong();
    }

    /** BE 每次渲染时调一次；已经记过就直接返回，开销只有一次哈希 */
    public static void remember(SignBlockEntity be) {
        BlockPos p = be.getBlockPos();
        long k = key(p);
        Entry old = MAP.get(k);
        if (old != null && old.facing() == be.getFacing()) return;
        boolean big = be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && sb.kind() != com.hzy.lupai.block.SignBlock.Kind.SMALL;
        MAP.put(k, new Entry(p.getX(), p.getY(), p.getZ(), be.getFacing(), big));
    }

    public static void forget(BlockPos p) {
        MAP.remove(key(p));
    }

    public static Collection<Entry> all() {
        return new ArrayList<>(MAP.values());
    }

    public static int size() {
        return MAP.size();
    }
}
