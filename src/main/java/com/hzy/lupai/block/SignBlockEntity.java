package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 路牌方块实体。
 * <p>
 * 只存「生成牌面所需的全部参数」，不存贴图本身 —— 渲染层按参数取缓存贴图。
 * 这样数据（howtogo）或主题变化时，只要清 cacheKey 就能自动重画。
 */
public class SignBlockEntity extends BlockEntity {

    /** 0 = 小牌，1 = 大牌（与方块类型对应） */
    private int signType = 0;
    /** 主题名（classic / dark / light ...），由工具切换 */
    private String theme = "classic";
    /** 生成后的贴图缓存 key（空 = 需要重新生成） */
    private String cacheKey = "";
    /** 路名（小牌主路名 / 大牌中央本路） */
    private String roadName = "";
    private String roadEn = "";
    /** 朝向：0 北 1 东 2 南 3 西 */
    private int facing = 0;
    /** 内容构建时的逻辑版本：低于 SignContent.BUILD_VER 的旧牌会强制重算 */
    private int buildVer = 0;
    /** -1 = 普通路牌（按路网绘制）；>=0 = 自定义图片库里的序号 */
    private int posterIndex = -1;      // 图片在库里的序号（切换时的游标 / 兜底）
    private String posterName = "";     // 图片文件名 —— 真正用来取图，跨服/跨客户端更稳
    /**
     * 牌面文字用的字体族名（系统字体名，见 {@code FontLibrary}）。
     * <p>
     * 空串 = 用模组自带的 {@code sign.ttf}。存在方块实体里而不是只存在客户端内存里，
     * 是为了让<b>所有玩家</b>看到的字体一致：编辑的人选完，名字随方块实体同步给服务端、
     * 再由服务端广播给其他客户端，各自去自己系统里找同名字体。
     */
    private String fontFamily = "";
    /** 大牌专用：完整版面参数（JSON） */
    private String layoutJson = "";
    /** 手动编辑开关：开启后牌面文字以 {@link #customText} 为准，不再随路网自动更新 */
    private boolean manualEdit = false;
    /** 手动编辑的文字：槽位名 → 中文字（英文行沿用自动内容） */
    private final java.util.Map<String, String> customText = new java.util.HashMap<>();

    public SignBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.SIGN_BE.get(), pos, state);
    }

    /**
     * 渲染包围盒 = 整个模型（宽 15 / 高 12 / 深 15）。
     * <p>
     * 默认只有方块自己那 1×1×1。抬头看牌面时方块本体已经出了视锥，
     * 整块牌就跟着不画了 —— 这就是「抬头牌子消失」的原因。
     */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        BlockPos p = getBlockPos();
        return new net.minecraft.world.phys.AABB(
                p.getX() - 7.0, p.getY() - 1.0, p.getZ() - 7.0,
                p.getX() + 8.0, p.getY() + 12.0, p.getZ() + 8.0);
    }

    // ------------------------------------------------------------ 访问器

    public int getSignType() { return signType; }

    public void setSignType(int t) { this.signType = t; setChanged(); }

    public String getTheme() { return theme == null || theme.isEmpty() ? "classic" : theme; }

    public void setTheme(String t) { this.theme = t == null ? "classic" : t; setChanged(); }

    public String getCacheKey() { return cacheKey == null ? "" : cacheKey; }

    public void setCacheKey(String k) { this.cacheKey = k == null ? "" : k; setChanged(); }

    public String getRoadName() { return roadName == null ? "" : roadName; }

    public String getRoadEn() { return roadEn == null ? "" : roadEn; }

    public void setRoad(String cn, String en) {
        this.roadName = cn == null ? "" : cn;
        this.roadEn = en == null ? "" : en;
        setChanged();
    }

    /**
     * 朝向以方块状态为准。
     * <p>
     * 之前只读自己的 {@code facing} 字段，而它是在 {@code onPlace} 里写的 ——
     * {@code /setblock} 不触发 onPlace，于是所有用命令放的牌子都停在默认值 0（北），
     * 牌面上永远是「北 N」。现在直接从 FACING 属性推，怎么放都对。
     */
    public int getFacing() {
        if (level != null) {
            net.minecraft.world.level.block.state.BlockState st = getBlockState();
            if (st != null && st.hasProperty(SignBlock.FACING)) {
                net.minecraft.core.Direction d = st.getValue(SignBlock.FACING);
                return switch (d) {
                    case EAST -> 1;
                    case SOUTH -> 2;
                    case WEST -> 3;
                    default -> 0;
                };
            }
        }
        return facing;
    }

    public void setFacing(int f) { this.facing = f; setChanged(); }

    public int getPosterIndex() { return posterIndex; }

    public void setPosterIndex(int i) { this.posterIndex = i; setChanged(); }

    public String getPosterName() { return posterName == null ? "" : posterName; }

    public void setPosterName(String n) { this.posterName = n == null ? "" : n; setChanged(); }

    /** 牌面字体族名；空串 = 模组自带的 sign.ttf */
    public String getFontFamily() { return fontFamily == null ? "" : fontFamily; }

    public void setFontFamily(String f) { this.fontFamily = f == null ? "" : f; setChanged(); }

    public boolean isManualEdit() { return manualEdit; }

    public void setManualEdit(boolean b) { this.manualEdit = b; setChanged(); }

    /** 只读视图：槽位名 → 文字 */
    public java.util.Map<String, String> getCustomText() { return customText; }

    public void setCustomText(String slot, String text) {
        if (slot == null || slot.isEmpty()) return;
        if (text == null || text.isEmpty()) customText.remove(slot);
        else customText.put(slot, text);
        setChanged();
    }

    public void clearCustomText() {
        customText.clear();
        setChanged();
    }

    public int getBuildVer() { return buildVer; }

    public void setBuildVer(int v) { this.buildVer = v; setChanged(); }

    public String getLayoutJson() { return layoutJson == null ? "" : layoutJson; }

    public void setLayoutJson(String s) { this.layoutJson = s == null ? "" : s; setChanged(); }

    /** 通知客户端刷新（改完内容后调用） */
    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    // ------------------------------------------------------------ NBT

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("SignType", signType);
        tag.putString("Theme", getTheme());
        tag.putString("CacheKey", getCacheKey());
        tag.putString("RoadName", getRoadName());
        tag.putString("RoadEn", getRoadEn());
        tag.putInt("Facing", facing);
        tag.putInt("BuildVer", buildVer);
        tag.putInt("PosterIndex", posterIndex);
        tag.putString("PosterName", getPosterName());
        tag.putString("FontFamily", getFontFamily());
        tag.putBoolean("ManualEdit", manualEdit);
        if (!customText.isEmpty()) {
            CompoundTag ct = new CompoundTag();
            for (java.util.Map.Entry<String, String> en : customText.entrySet()) {
                ct.putString(en.getKey(), en.getValue());
            }
            tag.put("CustomText", ct);
        }
        tag.putString("Layout", getLayoutJson());
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        signType = tag.getInt("SignType");
        theme = tag.contains("Theme") ? tag.getString("Theme") : "classic";
        cacheKey = tag.getString("CacheKey");
        roadName = tag.getString("RoadName");
        roadEn = tag.getString("RoadEn");
        facing = tag.getInt("Facing");
        buildVer = tag.getInt("BuildVer");
        posterIndex = tag.contains("PosterIndex") ? tag.getInt("PosterIndex") : -1;
        posterName = tag.contains("PosterName") ? tag.getString("PosterName") : "";
        fontFamily = tag.contains("FontFamily") ? tag.getString("FontFamily") : "";
        manualEdit = tag.contains("ManualEdit") && tag.getBoolean("ManualEdit");
        customText.clear();
        if (tag.contains("CustomText")) {
            CompoundTag ct = tag.getCompound("CustomText");
            for (String k : ct.getAllKeys()) {
                customText.put(k, ct.getString(k));
            }
        }
        layoutJson = tag.getString("Layout");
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
}
