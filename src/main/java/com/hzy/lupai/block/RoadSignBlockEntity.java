package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 道路标牌方块（单柱、上下两个槽位，每槽一块单面标牌，无正反面）。
 * 槽位 0 = 上槽，1 = 下槽；每槽保存：形状 / 图案图标下标 / 底色下标。
 */
public class RoadSignBlockEntity extends BlockEntity {
    /** 形状（对应 Ocelotsign 模组的形状模型）：0 圆形，1 警告三角，2 让行倒三角，3 停车八角，4 矩形 */
    public static final String[] SHAPE_NAMES = {"圆形", "警告三角", "让行倒三角", "停车八角", "矩形"};
    public static final int SHAPE_COUNT = 5;
    public static final String[] COLOR_NAMES = {"蓝", "黄", "红", "白", "绿"};
    public static final int[] COLORS = {0xFF1B4EA9, 0xFFFFC20E, 0xFFD7263D, 0xFFFFFFFF, 0xFF007A33};

    private final int[] shape = {0, 0};
    private final int[] icon = {-1, -1};
    private final int[] color = {0, 0};
    /** 上下两槽的显示开关：默认上槽开、第二块（下槽）关 */
    private final boolean[] enabled = {true, false};

    public RoadSignBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.ROAD_SIGN_BE.get(), pos, state);
    }

    private static int idx(int s) { return s == 1 ? 1 : 0; }

    public boolean isEnabled(int s) { return enabled[idx(s)]; }
    public void setEnabled(int s, boolean v) { enabled[idx(s)] = v; setChanged(); }
    public int getShape(int s) { return shape[idx(s)]; }
    public int getIcon(int s) { return icon[idx(s)]; }
    public int getColor(int s) { return color[idx(s)]; }

    public void setShape(int s, int v) { shape[idx(s)] = Math.max(0, Math.min(SHAPE_COUNT - 1, v)); setChanged(); }
    public void setIcon(int s, int v) { icon[idx(s)] = v; setChanged(); }
    public void setColor(int s, int v) { color[idx(s)] = Math.max(0, Math.min(COLORS.length - 1, v)); setChanged(); }

    /** 服务端：整包覆盖并同步给周围客户端 */
    public void applyAll(int sh0, int sh1, int ic0, int ic1, int co0, int co1, boolean on0, boolean on1) {
        shape[0] = Math.max(0, Math.min(SHAPE_COUNT - 1, sh0));
        shape[1] = Math.max(0, Math.min(SHAPE_COUNT - 1, sh1));
        icon[0] = ic0;
        icon[1] = ic1;
        color[0] = Math.max(0, Math.min(COLORS.length - 1, co0));
        color[1] = Math.max(0, Math.min(COLORS.length - 1, co1));
        enabled[0] = on0;
        enabled[1] = on1;
        sync();
    }

    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putIntArray("rs_shape", shape);
        tag.putIntArray("rs_icon", icon);
        tag.putIntArray("rs_color", color);
        tag.putByteArray("rs_on", new byte[]{(byte) (enabled[0] ? 1 : 0), (byte) (enabled[1] ? 1 : 0)});
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        int[] a = tag.getIntArray("rs_shape");
        int[] b = tag.getIntArray("rs_icon");
        int[] c = tag.getIntArray("rs_color");
        if (a.length >= 2) { shape[0] = a[0]; shape[1] = a[1]; }
        if (b.length >= 2) { icon[0] = b[0]; icon[1] = b[1]; }
        if (c.length >= 2) { color[0] = c[0]; color[1] = c[1]; }
        byte[] on = tag.getByteArray("rs_on");
        if (on.length >= 2) { enabled[0] = on[0] != 0; enabled[1] = on[1] != 0; }
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
