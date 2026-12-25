package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
  * 道路装饰方块实体：朝向读 BlockState，模型 id 读方块字段；
  * 线形诱导标额外存一个旋转角度（绕杆脚竖直轴，单位：度）。
 */
public class DecorBlockEntity extends BlockEntity {

    private float angle = 0f;

    public DecorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.DECOR_BE.get(), pos, state);
    }

    public float getAngle() {
        return angle;
    }

    public void setAngle(float a) {
        this.angle = a;
        setChanged();
    }

    /** 服务端改完角度后调用：setChanged + 发包给周围客户端 */
    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putFloat("Angle", angle);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains("Angle")) angle = tag.getFloat("Angle");
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private AABB renderBounds;
    private net.minecraft.world.level.block.Block boundsBlock;

    /** 模型沿朝向方向会伸出去 1.5~2 格；路灯 16 格高、±4 格宽 —— 包围盒要放大 */
    @Override
    public AABB getRenderBoundingBox() {
        if (renderBounds == null || boundsBlock != getBlockState().getBlock()) {
            renderBounds = computeRenderBounds();
            boundsBlock = getBlockState().getBlock();
        }
        return renderBounds;
    }

    private AABB computeRenderBounds() {
        if (getBlockState().getBlock() instanceof DecorBlock db) {
            String id = db.getModelId();
            if ("street_lamp".equals(id)) {
                return new AABB(this.worldPosition).inflate(4.5, 17.0, 4.5);
            }
            if (id.startsWith("chevron")) {
                return new AABB(this.worldPosition).inflate(3.0, 5.0, 3.0);
            }
        }
        return new AABB(this.worldPosition).inflate(3.5, 3.0, 3.5);
    }
}
