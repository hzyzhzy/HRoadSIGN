package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
  * 高速公路信息屏方块实体。
  * <p>
  * 一根主杆 + 一条横杆（长度 {@link #armLength} 可调，同灯杆），横杆上方挂一块 LED 点阵信息屏，
  * 屏幕长度随横杆长度变化。每块屏各自保存：每页文字、当前页、翻页动画、颜色。
 */
public class HighwayInfoScreenBlockEntity extends BlockEntity {

    /** 横杆长度（格） */
    public static final int MIN_ARM = 1;
    public static final int MAX_ARM = 24;
    public static final int DEFAULT_ARM = 9;

    /** 翻页动画（上滑/左滑 + PPT 风格：淡入/浮入/擦除/缩放/飞入/脉冲） */
    public static final int ANIM_NONE = 0;
    public static final int ANIM_SLIDE = 1;        // 上滑
    public static final int ANIM_SLIDE_LEFT = 2;   // 左滑
    public static final int ANIM_FADE = 3;         // 淡入
    public static final int ANIM_FLOAT = 4;        // 浮入
    public static final int ANIM_WIPE = 5;         // 擦除
    public static final int ANIM_ZOOM = 6;         // 缩放
    public static final int ANIM_FLY = 7;          // 飞入
    public static final int ANIM_PULSE = 8;        // 脉冲
    public static final String[] ANIM_NAMES = {
            "无动画", "上滑", "左滑", "淡入", "浮入", "擦除", "缩放", "飞入", "脉冲"};

    /** 灯珠颜色：0 红 1 黄 2 绿 */
    public static final int COLOR_RED = 0;
    public static final int COLOR_YELLOW = 1;
    public static final int COLOR_GREEN = 2;
    public static final String[] COLOR_NAMES = {"红", "黄", "绿"};

    private int armLength = DEFAULT_ARM;
    private int facing = 0;
    private int anim = ANIM_FADE;
    private int color = COLOR_RED;
    private int currentPage = 0;
    private static final String DEFAULT_PAGE_1 = "车技不佳不要上桥";
    private List<String> pages = new ArrayList<>(List.of(DEFAULT_PAGE_1, "注意行车安全"));

    public HighwayInfoScreenBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.HIGHWAY_INFO_SCREEN_BE.get(), pos, state);
    }

    // getters / setters

    public int getArmLength() {
        armLength = Math.max(MIN_ARM, Math.min(MAX_ARM, armLength));
        return armLength;
    }

    public void setArmLength(int n) {
        armLength = Math.max(MIN_ARM, Math.min(MAX_ARM, n));
        setChanged();
    }

    public int getFacing() { return facing; }

    public void setFacing(int f) { facing = f & 3; setChanged(); }

    public int getAnim() {
        return anim < 0 || anim >= ANIM_NAMES.length ? ANIM_FADE : anim;
    }

    public void setAnim(int a) {
        anim = a < 0 || a >= ANIM_NAMES.length ? ANIM_FADE : a;
        setChanged();
    }

    public int getColor() { return color < 0 || color > 2 ? 0 : color; }

    public void setColor(int c) { color = c < 0 || c > 2 ? 0 : c; setChanged(); }

    public int getCurrentPage() { return currentPage; }

    public void setCurrentPage(int p) { currentPage = Math.max(0, p); setChanged(); }

    public List<String> getPages() {
        if (pages == null) pages = new ArrayList<>();
        return pages;
    }

    public void setPages(List<String> list) {
        pages = new ArrayList<>();
        if (list != null) {
            for (String s : list) pages.add(s == null ? "" : s);
        }
        if (pages.isEmpty()) pages.add("");
        if (currentPage >= pages.size()) currentPage = pages.size() - 1;
        if (currentPage < 0) currentPage = 0;
        setChanged();
    }

    public String pageText(int i) {
        List<String> l = getPages();
        if (l.isEmpty()) return "";
        int idx = Math.floorMod(i, l.size());
        return l.get(idx) == null ? "" : l.get(idx);
    }

    /** 翻页周期（tick）：每页 5 秒 */
    public static final int PAGE_TICKS = 100;

    private net.minecraft.world.phys.AABB renderBounds;

    /**
      * 渲染包围盒：主杆 + 横杆 + 屏幕。默认的 1×1 方块盒会让整个屏幕在视野边缘被整块剔除，
      * 必须撑开（和灯杆 BE 同口径）。
     */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        if (renderBounds == null) {
            renderBounds = computeRenderBounds();
        }
        return renderBounds;
    }

    private net.minecraft.world.phys.AABB computeRenderBounds() {
        BlockPos p = getBlockPos();
        double r = MAX_ARM + 2.0;
        return new net.minecraft.world.phys.AABB(
                p.getX() - r, p.getY() - 2.0, p.getZ() - r,
                p.getX() + 1.0 + r, p.getY() + 12.0, p.getZ() + 1.0 + r);
    }

    // NBT / 同步

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("ArmLength", getArmLength());
        tag.putInt("Facing", facing);
        tag.putInt("Anim", anim);
        tag.putInt("Color", color);
        tag.putInt("CurrentPage", getCurrentPage());
        ListTag list = new ListTag();
        for (String p : getPages()) list.add(StringTag.valueOf(p == null ? "" : p));
        tag.put("Pages", list);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        armLength = tag.contains("ArmLength") ? tag.getInt("ArmLength") : DEFAULT_ARM;
        facing = tag.contains("Facing") ? tag.getInt("Facing") : 0;
        anim = tag.contains("Anim") ? tag.getInt("Anim") : ANIM_FADE;
        color = tag.contains("Color") ? tag.getInt("Color") : COLOR_RED;
        currentPage = tag.contains("CurrentPage") ? tag.getInt("CurrentPage") : 0;
        pages = new ArrayList<>();
        if (tag.contains("Pages", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Pages", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) pages.add(list.getString(i));
        }
        if (pages.isEmpty()) pages.add(DEFAULT_PAGE_1);
        if (currentPage < 0) currentPage = 0;
        if (currentPage >= pages.size()) currentPage = pages.size() - 1;
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }
}
