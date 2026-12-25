package com.hzy.lupai.block;

import com.hzy.lupai.net.PosterNet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
  * 道路标牌方块（单柱、上下两个槽位，每槽一块单面标牌，无正反面）。
  * 槽位 0 = 上槽，1 = 下槽；每槽保存：形状 / 图案图标下标 / 底色下标。
 */
public class RoadSignBlockEntity extends BlockEntity {
    /** 形状：0 圆形，1 正三角，2 倒三角，3 八角形，4 任意比例矩形（编辑图片或图标底板）。 */
    public static final String[] SHAPE_NAMES = {"圆形", "正三角", "倒三角", "八角形", "矩形"};
    public static final int SHAPE_COUNT = 5;
    public static final String[] COLOR_NAMES = {"蓝", "黄", "红", "白", "绿"};
    public static final int[] COLORS = {0xFF1B4EA9, 0xFFFFC20E, 0xFFD7263D, 0xFFFFFFFF, 0xFF007A33};

    private final int[] shape = {0, 0};
    private final int[] icon = {-1, -1};
    private final int[] color = {0, 0};
    /** 上下两槽的显示开关：默认上槽开、第二块（下槽）关 */
    private final boolean[] enabled = {true, false};
    /** 矩形槽的物理宽高（格）；非矩形槽忽略。 */
    private final float[] rectW = {RoadSignLayout.DEFAULT_WIDTH, RoadSignLayout.DEFAULT_WIDTH};
    private final float[] rectH = {RoadSignLayout.DEFAULT_HEIGHT, RoadSignLayout.DEFAULT_HEIGHT};
    /** 由路牌编辑器生成的牌面图片名；空 = 空白矩形（或选中图标）。 */
    private final String[] posterName = {"", ""};

    public RoadSignBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.ROAD_SIGN_BE.get(), pos, state);
    }

    private AABB renderBounds;

    /**
     * 道路标牌最大实际体积：矩形宽最高 4 格、上下避让后杆顶约 8.28 格，整模前移 0.175。
     * 用旋转无关的保守范围覆盖任意 FACING，避免视角移动时被提前剔除。
     */
    @Override
    public AABB getRenderBoundingBox() {
        if (renderBounds == null) {
            renderBounds = computeRenderBounds();
        }
        return renderBounds;
    }

    private AABB computeRenderBounds() {
        double half = 2.65;
        double cx = worldPosition.getX() + 0.5, cz = worldPosition.getZ() + 0.5;
        return new AABB(cx - half, worldPosition.getY() - 0.05, cz - half,
                cx + half, worldPosition.getY() + 8.5, cz + half);
    }

    private static int idx(int s) { return s == 1 ? 1 : 0; }

    public boolean isEnabled(int s) { return enabled[idx(s)]; }
    public void setEnabled(int s, boolean v) { enabled[idx(s)] = v; setChanged(); }
    public int getShape(int s) { return shape[idx(s)]; }
    public int getIcon(int s) { return icon[idx(s)]; }
    public int getColor(int s) { return color[idx(s)]; }
    public float getRectW(int s) { return rectW[idx(s)]; }
    public float getRectH(int s) { return rectH[idx(s)]; }
    public String getPosterName(int s) { return posterName[idx(s)]; }

    public void setShape(int s, int v) { shape[idx(s)] = Math.max(0, Math.min(SHAPE_COUNT - 1, v)); setChanged(); }
    public void setIcon(int s, int v) { icon[idx(s)] = v; setChanged(); }
    public void setColor(int s, int v) { color[idx(s)] = Math.max(0, Math.min(COLORS.length - 1, v)); setChanged(); }
    public void setRectSize(int s, float w, float h) {
        rectW[idx(s)] = RoadSignLayout.clampWidth(w);
        rectH[idx(s)] = RoadSignLayout.clampHeight(h);
        setChanged();
    }
    public void setPosterName(int s, String name) {
        String clean = PosterNet.sanitize(name);
        posterName[idx(s)] = clean;
        setChanged();
    }

    /** 服务端：整包覆盖并同步给周围客户端 */
    public void applyAll(int sh0, int sh1, int ic0, int ic1, int co0, int co1, boolean on0, boolean on1,
                         float w0, float w1, float h0, float h1, String p0, String p1) {
        shape[0] = Math.max(0, Math.min(SHAPE_COUNT - 1, sh0));
        shape[1] = Math.max(0, Math.min(SHAPE_COUNT - 1, sh1));
        icon[0] = ic0;
        icon[1] = ic1;
        color[0] = Math.max(0, Math.min(COLORS.length - 1, co0));
        color[1] = Math.max(0, Math.min(COLORS.length - 1, co1));
        enabled[0] = on0;
        enabled[1] = on1;
        rectW[0] = RoadSignLayout.clampWidth(w0);
        rectW[1] = RoadSignLayout.clampWidth(w1);
        rectH[0] = RoadSignLayout.clampHeight(h0);
        rectH[1] = RoadSignLayout.clampHeight(h1);
        posterName[0] = PosterNet.sanitize(p0);
        posterName[1] = PosterNet.sanitize(p1);
        sync();
    }

    public RoadSignLayout.Layout layout() {
        return RoadSignLayout.compute(enabled, shape, icon, rectW, rectH);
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
        tag.putFloat("rs_w0", rectW[0]);
        tag.putFloat("rs_w1", rectW[1]);
        tag.putFloat("rs_h0", rectH[0]);
        tag.putFloat("rs_h1", rectH[1]);
        if (!posterName[0].isEmpty()) tag.putString("rs_poster0", posterName[0]);
        if (!posterName[1].isEmpty()) tag.putString("rs_poster1", posterName[1]);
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
        for (int s = 0; s < 2; s++) {
            rectW[s] = RoadSignLayout.clampWidth(tag.contains("rs_w" + s) ? tag.getFloat("rs_w" + s) : RoadSignLayout.DEFAULT_WIDTH);
            rectH[s] = RoadSignLayout.clampHeight(tag.contains("rs_h" + s) ? tag.getFloat("rs_h" + s) : RoadSignLayout.DEFAULT_HEIGHT);
            posterName[s] = PosterNet.sanitize(tag.getString("rs_poster" + s));
            if (level != null && level.isClientSide && !posterName[s].isEmpty())
                PosterNet.ClientSync.requestMissing(posterName[s]);
        }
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
