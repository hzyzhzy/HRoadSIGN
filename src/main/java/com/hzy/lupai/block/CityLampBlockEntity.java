package com.hzy.lupai.block;

import com.hzy.lupai.net.PosterNet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

public class CityLampBlockEntity extends BlockEntity {

    private static final String TAG_POSTER = "PosterName";
    private String posterName = "";
    private boolean adHidden;

    public boolean isAdHidden() { return adHidden; }

    public void setAdHidden(boolean hidden) {
        if (!CityLampSpec.isAd(lampId()) || adHidden == hidden) return;
        adHidden = hidden;
        sync();
    }

    public CityLampBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.CITY_LAMP_BE.get(), pos, state);
    }

    /** 灯款 id 即方块注册名路径，与 {@link CityLampSpec} 的键一致。 */
    public String lampId() {
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(getBlockState().getBlock());
        return key == null ? "" : key.getPath();
    }

    public String getPosterName() {
        return posterName == null ? "" : posterName;
    }

    /** 只有带广告位的款式能写入；文件名经与上传链路相同的白名单过滤。 */
    public void setPosterName(String name) {
        if (!CityLampSpec.isAd(lampId())) return;
        String next = PosterNet.sanitize(name);
        if (next.equals(posterName)) return;
        posterName = next;
        setChanged();
    }

    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    private AABB renderBounds;

    @Override
    public AABB getRenderBoundingBox() {
        if (renderBounds == null) {
            renderBounds = computeRenderBounds();
        }
        return renderBounds;
    }

    private AABB computeRenderBounds() {
        return new AABB(worldPosition).inflate(5.1, 20.5, 5.1);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (!getPosterName().isEmpty()) tag.putString(TAG_POSTER, getPosterName());
        if (adHidden) tag.putBoolean("AdHidden", true);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        String stored = tag.contains(TAG_POSTER) ? PosterNet.sanitize(tag.getString(TAG_POSTER)) : "";
        posterName = CityLampSpec.isAd(lampId()) ? stored : "";
        adHidden = CityLampSpec.isAd(lampId()) && tag.getBoolean("AdHidden");
        // 客户端收到方块实体同步（放置、改图、重进存档）时补取本地还没有的图。
        if (level != null && level.isClientSide) {
            PosterNet.ClientSync.requestMissing(getPosterName());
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
