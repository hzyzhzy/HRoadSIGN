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

      * 海报牌右侧那张图（主杆另一侧镜像出来的那块牌面）。
      * <p>
      * 两张图各存各的：选图界面可以左右分别选，渲染时 m_panel 用左图、m_panel_r 用右图。
     */
    private int posterIndex2 = -1;
    private String posterName2 = "";
    /**
      * 牌面比例编码（宽/高）：0 = 6:4（默认）、1 = 5:4、2 = 4:3。
      * <p>
      * 左右各存一份：双面海报牌的两块牌面可以各自设置不同比例，
      * 所以不能只存一个字段（否则改一边会把另一边也改掉）。
     */
    private int posterRatio = 0;
    private int posterRatio2 = 0;
    /** 出口编号小牌：编号文字（空 = 不显示）；位置 0=右上角 1=左上角（每侧独立） */
    private String exitCode = "";
    private String exitCode2 = "";
    private int exitCorner = 0;
    private int exitCorner2 = 0;
    /**
      * 牌面文字用的字体族名（系统字体名，见 FontLibrary）。
      * <p>
      * 空串 = 用模组自带的 sign.ttf。存在方块实体里而不是只存在客户端内存里，
      * 是为了让所有玩家看到的字体一致：编辑的人选完，名字随方块实体同步给服务端、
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

    private net.minecraft.world.phys.AABB renderBounds;

    /**
      * 渲染包围盒 = 整个模型（宽 15 / 高 12 / 深 15）。
      * <p>
      * 默认只有方块自己那 1×1×1。抬头看牌面时方块本体已经出了视锥，
      * 整块牌就跟着不画了 —— 这就是「抬头牌子消失」的原因。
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
        if (getBlockState().getBlock() instanceof RegionalSignBlock r) {
            double span = r.style.x + r.style.width / 2 + .12;
            return new net.minecraft.world.phys.AABB(p.getX()+.5-span, p.getY()-.05, p.getZ()+.5-span,
                    p.getX()+.5+span, p.getY()+2.8, p.getZ()+.5+span);
        }
        return new net.minecraft.world.phys.AABB(
                p.getX() - 7.0, p.getY() - 1.0, p.getZ() - 7.0,
                p.getX() + 8.0, p.getY() + 12.0, p.getZ() + 8.0);
    }

    // 访问器

    private String textureSignature;
    private BlockState textureState;
    private long textureRevision;
    private int textureTextHash;

    public String textureSignature(long revision, int textHash) {
        return textureState == getBlockState() && textureRevision == revision && textureTextHash == textHash
                ? textureSignature : null;
    }

    public void rememberTextureSignature(long revision, int textHash, String signature) {
        textureState = getBlockState();
        textureRevision = revision;
        textureTextHash = textHash;
        textureSignature = signature;
    }

    @Override
    public void setChanged() {
        textureSignature = null;
        super.setChanged();
    }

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
      * 之前只读自己的 facing 字段，而它是在 onPlace 里写的 ——
      * /setblock 不触发 onPlace，于是所有用命令放的牌子都停在默认值 0（北），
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

    public int getPosterIndex2() { return posterIndex2; }

    public void setPosterIndex2(int i) { this.posterIndex2 = i; setChanged(); }

    public String getPosterName2() { return posterName2 == null ? "" : posterName2; }

    public void setPosterName2(String n) { this.posterName2 = n == null ? "" : n; setChanged(); }

    /** 选图界面按 side 取/设：side=0 左，side=1 右 */
    public void setPosterName(int side, String n) {
        if (side == 1) setPosterName2(n); else setPosterName(n);
    }

    public String getPosterName(int side) { return side == 1 ? getPosterName2() : getPosterName(); }

    /**
      * 牌面比例编码 → 实际宽/高。
      * <p>
      * 集中放在这里，渲染层和界面共用同一套换算，避免两处各写一份导致不一致。
      * 越界编码按默认 6:4 处理。
     */
    public static double ratioWH(int code) {
        switch (code) {
            case 1: return 1.25;       // 5:4
            case 2: return 4.0 / 3.0;  // 4:3
            default: return 1.5;       // 6:4（默认）
        }
    }

    /** 把任意值钳到合法的比例编码范围（0/1/2），非法值当默认 6:4 */
    private static int clampRatio(int v) {
        return v < 0 || v > 2 ? 0 : v;
    }

    /** 左侧（单面牌）牌面比例编码：0=6:4 1=5:4 2=4:3 */
    public int getPosterRatio() { return posterRatio; }

    public void setPosterRatio(int v) { this.posterRatio = clampRatio(v); setChanged(); }

    /** 右侧（双面牌的镜像牌面）牌面比例编码 */
    public int getPosterRatio2() { return posterRatio2; }

    public void setPosterRatio2(int v) { this.posterRatio2 = clampRatio(v); setChanged(); }

    /** 按 side 取/设比例：side=0 左/单面，side=1 右；与选图界面的左右对应 */
    public int getPosterRatio(int side) { return side == 1 ? posterRatio2 : posterRatio; }

    public void setPosterRatio(int side, int v) {
        if (side == 1) setPosterRatio2(v); else setPosterRatio(v);
    }

    /** 出口编号（空串 = 该侧不显示小牌） */
    public String getExitCode() { return exitCode == null ? "" : exitCode; }

    public void setExitCode(String v) { this.exitCode = v == null ? "" : v; setChanged(); }

    public String getExitCode2() { return exitCode2 == null ? "" : exitCode2; }

    public void setExitCode2(String v) { this.exitCode2 = v == null ? "" : v; setChanged(); }

    /** 出口小牌位置：0=右上角 1=左上角 */
    public int getExitCorner() { return exitCorner == 0 ? 0 : 1; }

    public void setExitCorner(int v) { this.exitCorner = v == 1 ? 1 : 0; setChanged(); }

    public int getExitCorner2() { return exitCorner2 == 0 ? 0 : 1; }

    public void setExitCorner2(int v) { this.exitCorner2 = v == 1 ? 1 : 0; setChanged(); }

    public String getExitCode(int side) { return side == 1 ? getExitCode2() : getExitCode(); }

    public void setExitCode(int side, String v) {
        if (side == 1) setExitCode2(v); else setExitCode(v);
    }

    public int getExitCorner(int side) { return side == 1 ? getExitCorner2() : getExitCorner(); }

    public void setExitCorner(int side, int v) {
        if (side == 1) setExitCorner2(v); else setExitCorner(v);
    }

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

    // NBT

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
        tag.putInt("PosterIndex2", posterIndex2);
        tag.putString("PosterName2", getPosterName2());
        // 牌面比例：旧存档没有这两个键，读取时按默认 0（6:4）处理，不会崩
        tag.putInt("PosterRatio", posterRatio);
        tag.putInt("PosterRatio2", posterRatio2);
        tag.putString("ExitCode", getExitCode());
        tag.putString("ExitCode2", getExitCode2());
        tag.putInt("ExitCorner", exitCorner);
        tag.putInt("ExitCorner2", exitCorner2);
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
        textureSignature = null;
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
        posterIndex2 = tag.contains("PosterIndex2") ? tag.getInt("PosterIndex2") : -1;
        posterName2 = tag.contains("PosterName2") ? tag.getString("PosterName2") : "";
        // 旧存档缺省为 0（6:4）；非法值也钳回默认，防止外部写入越界编码
        posterRatio = clampRatio(tag.contains("PosterRatio") ? tag.getInt("PosterRatio") : 0);
        posterRatio2 = clampRatio(tag.contains("PosterRatio2") ? tag.getInt("PosterRatio2") : 0);
        exitCode = tag.contains("ExitCode") ? tag.getString("ExitCode") : "";
        exitCode2 = tag.contains("ExitCode2") ? tag.getString("ExitCode2") : "";
        exitCorner = tag.contains("ExitCorner") && tag.getInt("ExitCorner") == 1 ? 1 : 0;
        exitCorner2 = tag.contains("ExitCorner2") && tag.getInt("ExitCorner2") == 1 ? 1 : 0;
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
        // 客户端收到服务端同步过来的方块实体数据（或首次加载区块里的 BE）后，
        // 如果这张海报牌的文件在本地图片库里还没有 → 立刻向服务端请求。
        // 只走客户端分支；服务端加载存档时 level.isClientSide 为 false，不会碰客户端类。
        // 两边都查：左面板 posterName、双面牌右面板 posterName2。
        if (level != null && level.isClientSide) {
            com.hzy.lupai.net.PosterNet.ClientSync.requestMissing(getPosterName());
            com.hzy.lupai.net.PosterNet.ClientSync.requestMissing(getPosterName2());
        }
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
