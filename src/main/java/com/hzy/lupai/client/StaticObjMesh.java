package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
import java.util.function.Consumer;

@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT)
public final class StaticObjMesh {
    @Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static class Reload {
        @SubscribeEvent public static void baked(net.minecraftforge.client.event.ModelEvent.BakingCompleted event) { clear(); }
    }

    private record Key(ObjModel model, int light, boolean panel, boolean shadow, ResourceLocation left, ResourceLocation right) {}
    private record Layer(RenderType type, VertexBuffer buffer, int bytes) {}
    private static final Map<Object, List<Layer>> CACHE = new LinkedHashMap<>(64, .75f, true);
    private static final long LIMIT = 96L << 20;
    private static long bytes;
    private static boolean failed;
    private static boolean lastIris;

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    static void clear() {
        if (!RenderSystem.isOnRenderThread()) { RenderSystem.recordRenderCall(StaticObjMesh::clear); return; }
        CACHE.values().forEach(StaticObjMesh::release);
        CACHE.clear();
        failed = false;
    }

    private static void release(List<Layer> layers) {
        for (Layer layer : layers) {
            layer.buffer.close();
            bytes -= layer.bytes;
        }
    }

    static boolean draw(ObjModel model, PoseStack pose, int light, boolean panel,
                        ResourceLocation left, ResourceLocation right, Consumer<MultiBufferSource> bake) {
        return drawKey(new Key(model, light, panel, TrafficLightRenderer.shadowPassNow(), left, right), pose, bake);
    }

    static boolean drawParts(Object key, PoseStack pose, Consumer<MultiBufferSource> bake) {
        return drawKey(key, pose, bake);
    }

    private static boolean drawKey(Object key, PoseStack pose, Consumer<MultiBufferSource> bake) {
        if (failed) return false;
        boolean iris = TrafficLightRenderer.irisInUse();
        if (iris != lastIris) { clear(); lastIris = iris; }
        try {
            List<Layer> layers = CACHE.get(key);
            if (layers == null) {
                Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
                bake.accept(type -> builders.computeIfAbsent(type, t -> {
                    var builder = new BufferBuilder(16384);
                    builder.begin(t.mode(), t.format());
                    return builder;
                }));
                layers = new ArrayList<>();
                CACHE.put(key, layers);
                for (var e : builders.entrySet()) {
                    var data = e.getValue().end();
                    if (data.isEmpty()) { data.release(); continue; }
                    int size = data.vertexBuffer().remaining();
                    var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    layers.add(new Layer(e.getKey(), buffer, size));
                    bytes += size;
                    buffer.bind();
                    try { buffer.upload(data); } finally { VertexBuffer.unbind(); }
                }
                var it = CACHE.values().iterator();
                while (CACHE.size() > 1 && (CACHE.size() > 512 || bytes > LIMIT)) {
                    release(it.next());
                    it.remove();
                }
            }
            for (Layer layer : layers) {
                layer.type.setupRenderState();
                try {
                    var shader = RenderSystem.getShader();
                    if (shader == null) return false;
                    layer.buffer.bind();
                    layer.buffer.drawWithShader(pose.last().pose(), RenderSystem.getProjectionMatrix(), shader);
                } finally {
                    VertexBuffer.unbind();
                    layer.type.clearRenderState();
                }
            }
            return true;
        } catch (RuntimeException ex) {
            clear();
            failed = true;
            Lupai.LOG.warn("静态模型缓冲不可用，恢复逐顶点绘制", ex);
            return false;
        }
    }
}
