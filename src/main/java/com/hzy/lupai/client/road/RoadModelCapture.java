package com.hzy.lupai.client.road;

import com.hzy.lupai.block.*;
import com.hzy.lupai.client.CityLampRenderer;
import com.hzy.lupai.client.DecorRenderer;
import com.hzy.lupai.client.FestivalPoleRenderer;
import com.hzy.lupai.road.RoadData;
import com.hzy.lupai.road.RoadTemplateView;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.List;

/** 在局部空间收集同一方块状态的材质和顶点，不触发实体登记、远景或阴影替身。 */
final class RoadModelCapture implements MultiBufferSource, VertexConsumer {
    record Quad(RenderType layer, Direction side, boolean bright, int color, float[] vertices) {}
    final List<Quad> faces = new ArrayList<>();
    private RenderType layer;
    private float[] data = new float[32];
    private int i, color = -1;
    private boolean bright;

    static final class View extends RoadTemplateView implements net.minecraft.world.level.BlockAndTintGetter {
        View(RoadData.Template t) { super(t); }
        @Override public float getShade(Direction d, boolean shade) { return Minecraft.getInstance().level.getShade(d, shade); }
        @Override public net.minecraft.world.level.lighting.LevelLightEngine getLightEngine() { return Minecraft.getInstance().level.getLightEngine(); }
        @Override public int getBlockTint(net.minecraft.core.BlockPos p, net.minecraft.world.level.ColorResolver resolver) {
            var mc = Minecraft.getInstance();
            return mc.level.getBlockTint(mc.player.blockPosition(), resolver);
        }
    }

    static boolean randomModel(RoadData.Cell cell) {
        var block = cell.state().getBlock();
        return !(block instanceof DecorBlock || block instanceof RoadStudBlock
                || block instanceof CityLampBlock || block instanceof FestivalPoleBlock)
                && cell.state().getRenderShape() == RenderShape.MODEL;
    }

    static List<Quad> capture(RoadData.Cell cell, BlockState state, View view, long seed) {
        var sink = new RoadModelCapture();
        var pose = new PoseStack();
        var block = state.getBlock();
        if (block instanceof DecorBlock || block instanceof RoadStudBlock) {
            DecorRenderer.renderModel(state, 0, pose, sink, 0, false);
            if (block instanceof DecorBlock decor && decor.isRail()) sink.seatRail();
        } else if (block instanceof CityLampBlock) {
            CityLampRenderer.renderPreview(pose, sink, 0, BuiltInRegistries.BLOCK.getKey(block).getPath(),
                    state.getValue(CityLampBlock.FACING), "", false);
        } else if (block instanceof FestivalPoleBlock) {
            FestivalPoleRenderer.renderPreview(pose, sink, 0, state.getValue(FestivalPoleBlock.FACING));
        } else if (state.getRenderShape() == RenderShape.MODEL) {
            var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            var random = RandomSource.create(seed);
            var modelData = model.getModelData(view, view.pos(cell), state, ModelData.EMPTY);
            var types = model.getRenderTypes(state, random, modelData);
            for (RenderType type : types) {
                RenderType layer = type == RenderType.solid() || type == RenderType.cutout() || type == RenderType.cutoutMipped()
                        ? type
                        : type == RenderType.translucent() ? RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS)
                        : RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS);
                for (int side = 0; side <= 6; side++) {
                    Direction dir = side == 6 ? null : Direction.values()[side];
                    var pick = RandomSource.create(seed);
                    for (var quad : model.getQuads(state, dir, pick, modelData, type)) {
                        int[] raw = quad.getVertices();
                        int stride = raw.length / 4;
                        if (stride < 6) continue;
                        float[] v = new float[32];
                        Direction n = quad.getDirection();
                        for (int k = 0; k < 4; k++) {
                            int p = k * stride, o = k * 8;
                            for (int a = 0; a < 3; a++) v[o + a] = Float.intBitsToFloat(raw[p + a]);
                            v[o + 3] = Float.intBitsToFloat(raw[p + 4]);
                            v[o + 4] = Float.intBitsToFloat(raw[p + 5]);
                            v[o + 5] = n.getStepX(); v[o + 6] = n.getStepY(); v[o + 7] = n.getStepZ();
                        }
                        int tint = quad.isTinted() ? Minecraft.getInstance().getBlockColors().getColor(state, view, view.pos(cell), quad.getTintIndex()) : -1;
                        sink.faces.add(new Quad(layer, dir, false, tint | 0xff000000, v));
                    }
                }
            }
        }
        var id = BuiltInRegistries.BLOCK.getKey(block);
        if (id.getNamespace().equals("yuushya") && id.getPath().startsWith("ramp_marking_")) {
            // 斜坡划线自带固定坡度和负高度，贴连续路面时只保留其平面投影和 UV。
            for (var q : sink.faces) for (int i = 0; i < 32; i += 8) {
                q.vertices[i + 1] = .01f;
                q.vertices[i + 5] = q.vertices[i + 7] = 0;
                q.vertices[i + 6] = q.vertices[i + 6] < 0 ? -1 : 1;
            }
        }
        if (sink.i != 0) throw new IllegalStateException("道路模型存在不完整面");
        double seat = view.supportOffset(cell);
        if (seat != 0) for (var q : sink.faces) for (int j = 1; j < 32; j += 8) q.vertices[j] += (float) seat;
        return List.copyOf(sink.faces);
    }

    void seatRail() {
        float min = Float.POSITIVE_INFINITY;
        for (var q : faces) for (int j = 1; j < 32; j += 8) min = Math.min(min, q.vertices[j]);
        for (var q : faces) for (int j = 1; j < 32; j += 8) q.vertices[j] -= min;
    }

    @Override public VertexConsumer getBuffer(RenderType type) { layer = type; return this; }
    @Override public VertexConsumer vertex(double x, double y, double z) {
        data[i] = (float) x; data[i + 1] = (float) y; data[i + 2] = (float) z; return this;
    }
    @Override public VertexConsumer color(int r, int g, int b, int a) {
        color = a << 24 | r << 16 | g << 8 | b; return this;
    }
    @Override public VertexConsumer uv(float u, float v) { data[i + 3] = u; data[i + 4] = v; return this; }
    @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
    @Override public VertexConsumer uv2(int u, int v) { bright = (u | v << 16) == LightTexture.FULL_BRIGHT; return this; }
    @Override public VertexConsumer normal(float x, float y, float z) {
        data[i + 5] = x; data[i + 6] = y; data[i + 7] = z; return this;
    }
    @Override public void endVertex() {
        i += 8;
        if (i == 32) {
            faces.add(new Quad(layer, null, bright, color, data));
            data = new float[32]; i = 0;
        }
    }
    @Override public void defaultColor(int r, int g, int b, int a) { color(r, g, b, a); }
    @Override public void unsetDefaultColor() { color = -1; }
}
