package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
  * 龙门架方块实体：臂长 + 每个槽位独立配置（空 / 违法抓拍牌 / 可编辑图片海报牌 / 带出口编号海报牌 + 尺寸）。
 */
public class GantryBlockEntity extends BlockEntity {

    public static final int MAX_SLOTS = 24;
    /** 可选尺寸（宽:高），用户要求：6×4、5×4、4×4、3.5×3.5、7×4 */
    public static final float[][] SIZES = {{6f, 4f}, {5f, 4f}, {4f, 4f}, {3.5f, 3.5f}, {7f, 4f}};
    public static final String[] SIZE_NAMES = {"6×4", "5×4", "4×4", "3.5×3.5", "7×4"};
    /** 槽位类型 */
    public static final int KIND_EMPTY = 0;
    public static final int KIND_CAPTURE = 1;     // 违法抓拍牌
    public static final int KIND_POSTER = 2;      // 可编辑图片海报牌
    public static final int KIND_POSTER_EXIT = 3; // 带出口编号牌的海报牌
    public static final String[] KIND_NAMES = {"空", "违法抓拍", "海报牌", "海报牌+出口编号"};

    public static final int DEFAULT_ARM = 9;

    private int armLength = DEFAULT_ARM;
    private final int[] kinds = new int[MAX_SLOTS];
    private final int[] sizes = new int[MAX_SLOTS];
    private final String[] posterNames = new String[MAX_SLOTS];
    private final String[] exitCodes = new String[MAX_SLOTS];
    /** 出口编号小牌位置：0=右上，1=左上（与 SignBlockEntity.exitCorner 同义） */
    private final int[] exitCorners = new int[MAX_SLOTS];
    /** 每槽牌面背景色（0蓝 1绿 2黄 3橙 4白 5棕，与 GantrySignEditorScreen.BG 一致） */
    private final int[] bgs = new int[MAX_SLOTS];

    public GantryBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.GANTRY_BE.get(), pos, state);
        for (int i = 0; i < MAX_SLOTS; i++) {
            kinds[i] = KIND_EMPTY; sizes[i] = 0; posterNames[i] = ""; exitCodes[i] = "1";
        }
    }

    public int getFacing() {
        Direction d = getBlockState().getValue(GantryBlock.FACING);
        return switch (d) {
            case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0;
        };
    }

    public int getArmLength() { return armLength; }
    public void setArmLength(int len) {
        armLength = Math.max(1, Math.min(24, len)); setChanged();
    }

    public int getKind(int i) { return i < 0 || i >= MAX_SLOTS ? 0 : kinds[i]; }
    public void setKind(int i, int k) { if (i >= 0 && i < MAX_SLOTS) { kinds[i] = Math.floorMod(k, 4); setChanged(); } }
    public int getSize(int i) { return i < 0 || i >= MAX_SLOTS ? 0 : sizes[i]; }
    public void setSize(int i, int s) { if (i >= 0 && i < MAX_SLOTS) { sizes[i] = Math.floorMod(s, SIZES.length); setChanged(); } }
    public String getPosterName(int i) { return i < 0 || i >= MAX_SLOTS ? "" : posterNames[i] == null ? "" : posterNames[i]; }
    public void setPosterName(int i, String n) { if (i >= 0 && i < MAX_SLOTS) { posterNames[i] = n == null ? "" : n; setChanged(); } }
    public String getExitCode(int i) { return i < 0 || i >= MAX_SLOTS ? "" : exitCodes[i] == null ? "" : exitCodes[i]; }
    public void setExitCode(int i, String c) { if (i >= 0 && i < MAX_SLOTS) { exitCodes[i] = c == null ? "" : c; setChanged(); } }
    public int getBg(int i) { return i < 0 || i >= MAX_SLOTS ? 0 : Math.floorMod(bgs[i], 6); }

    public void setBg(int i, int v) { if (i >= 0 && i < MAX_SLOTS) { bgs[i] = Math.floorMod(v, 6); setChanged(); } }

    public int getExitCorner(int i) { return i < 0 || i >= MAX_SLOTS ? 0 : (exitCorners[i] == 1 ? 1 : 0); }
    public void setExitCorner(int i, int c) { if (i >= 0 && i < MAX_SLOTS) { exitCorners[i] = c == 1 ? 1 : 0; setChanged(); } }

    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("ArmLength", armLength);
        ListTag lk = new ListTag(), ls = new ListTag(), lp = new ListTag(), le = new ListTag(), lc = new ListTag(), lb = new ListTag();
        for (int i = 0; i < MAX_SLOTS; i++) {
            lk.add(net.minecraft.nbt.IntTag.valueOf(kinds[i]));
            ls.add(net.minecraft.nbt.IntTag.valueOf(sizes[i]));
            lp.add(StringTag.valueOf(posterNames[i] == null ? "" : posterNames[i]));
            le.add(StringTag.valueOf(exitCodes[i] == null ? "" : exitCodes[i]));
            lc.add(net.minecraft.nbt.IntTag.valueOf(exitCorners[i]));
            lb.add(net.minecraft.nbt.IntTag.valueOf(bgs[i]));
        }
        tag.put("Kinds", lk); tag.put("Sizes", ls); tag.put("Posters", lp); tag.put("Exits", le);
        tag.put("ExitCorners", lc);
        tag.put("Bgs", lb);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        armLength = tag.contains("ArmLength") ? tag.getInt("ArmLength") : DEFAULT_ARM;
        ListTag lk = tag.getList("Kinds", Tag.TAG_INT);
        ListTag ls = tag.getList("Sizes", Tag.TAG_INT);
        ListTag lp = tag.getList("Posters", Tag.TAG_STRING);
        ListTag le = tag.getList("Exits", Tag.TAG_STRING);
        ListTag lc = tag.getList("ExitCorners", Tag.TAG_INT);
        ListTag lb = tag.getList("Bgs", Tag.TAG_INT);
        for (int i = 0; i < MAX_SLOTS; i++) {
            kinds[i] = i < lk.size() ? lk.getInt(i) : KIND_EMPTY;
            sizes[i] = i < ls.size() ? ls.getInt(i) : 0;
            posterNames[i] = i < lp.size() ? lp.getString(i) : "";
            exitCodes[i] = i < le.size() ? le.getString(i) : "1";
            exitCorners[i] = i < lc.size() && lc.getInt(i) == 1 ? 1 : 0;
            bgs[i] = i < lb.size() ? Math.floorMod(lb.getInt(i), 6) : 0;
        }
    }

    @Override
    public CompoundTag getUpdateTag() { return saveWithoutMetadata(); }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    private AABB renderBounds;

    @Override
    public AABB getRenderBoundingBox() {
        if (renderBounds == null) {
            renderBounds = computeRenderBounds();
        }
        return renderBounds;
    }

    private AABB computeRenderBounds() {
        return new AABB(this.worldPosition).inflate(26.0, 13.0, 26.0);
    }
}
