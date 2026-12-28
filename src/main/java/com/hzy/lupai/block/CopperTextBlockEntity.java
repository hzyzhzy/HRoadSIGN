package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public class CopperTextBlockEntity extends BlockEntity {
    private String text = "铜字";
    private String font = "";
    private int color = 0xB87333;
    private float thickness = 1f;
    private float size = 1.5f;
    private boolean glow;
    private boolean vertical;
    private float reflection = 1f, highlightWidth = 1f, brightness = 1f;

    public CopperTextBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.COPPER_TEXT_BE.get(), pos, state);
    }

    public CopperTextConfig config() { return new CopperTextConfig(text, font, color, thickness, size, glow, reflection, highlightWidth, brightness, vertical); }
    public String getText() { return text; }
    public String getFont() { return font; }
    public int getColor() { return color; }
    public float getThickness() { return thickness; }
    public float getSize() { return size; }
    public boolean isGlow() { return glow; }
    public boolean isVertical() { return vertical; }
    public float getReflection() { return reflection; }
    public float getHighlightWidth() { return highlightWidth; }
    public float getBrightness() { return brightness; }

    public void apply(CopperTextConfig c) {
        text = c.text(); font = c.font(); color = c.color(); thickness = c.thickness(); size = c.size(); glow = c.glow();
        reflection = c.reflection(); highlightWidth = c.highlightWidth(); brightness = c.brightness(); vertical = c.vertical();
        sync();
    }

    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("CopperText", text);
        tag.putString("CopperFont", font);
        tag.putInt("CopperColor", color);
        tag.putFloat("CopperThickness", thickness);
        tag.putFloat("CopperSize", size);
        tag.putBoolean("CopperGlow", glow);
        tag.putFloat("CopperReflection", reflection);
        tag.putFloat("CopperHighlightWidth", highlightWidth);
        tag.putFloat("CopperBrightness", brightness);
        tag.putBoolean("CopperVertical", vertical);
    }

    @Override public void load(CompoundTag tag) {
        super.load(tag);
        CopperTextConfig c = new CopperTextConfig(
                tag.contains("CopperText") ? tag.getString("CopperText") : "铜字",
                tag.contains("CopperFont") ? tag.getString("CopperFont") : "",
                tag.contains("CopperColor") ? tag.getInt("CopperColor") : 0xB87333,
                tag.contains("CopperThickness") ? tag.getFloat("CopperThickness") : 1f,
                tag.contains("CopperSize") ? tag.getFloat("CopperSize") : 1.5f,
                tag.getBoolean("CopperGlow"),
                tag.contains("CopperReflection") ? tag.getFloat("CopperReflection") : 1f,
                tag.contains("CopperHighlightWidth") ? tag.getFloat("CopperHighlightWidth") : 1f,
                tag.contains("CopperBrightness") ? tag.getFloat("CopperBrightness") : 1f,
                tag.getBoolean("CopperVertical"));
        text = c.text(); font = c.font(); color = c.color(); thickness = c.thickness(); size = c.size(); glow = c.glow();
        reflection = c.reflection(); highlightWidth = c.highlightWidth(); brightness = c.brightness(); vertical = c.vertical();
    }

    @Override public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag(); saveAdditional(tag); return tag;
    }
    @Override public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    /** 按当前配置估算最大视觉范围，服务端/客户端均可调用。 */
    public static AABB renderBounds(BlockPos pos, CopperTextConfig c) {
        int n = Math.max(1, c.text().codePointCount(0, c.text().length()));
        double halfW = c.vertical() ? Math.max(1.35, c.size() * 0.62 + 0.55) : Math.max(1.35, n * c.size() * 0.62 + 0.55);
        double halfH = c.vertical() ? Math.max(1.35, n * c.size() * 0.8 + 0.55) : Math.max(1.35, c.size() * 0.55 + 0.55);
        double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
        return new AABB(cx - halfW, cy - halfH, cz - halfW, cx + halfW, cy + halfH, cz + halfW);
    }

    @Override public AABB getRenderBoundingBox() { return renderBounds(worldPosition, config()); }
}
