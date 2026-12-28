package com.hzy.lupai.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/** 铜字专用 RenderType：原版 entityCutout 默认最近邻无 mipmap，高分辨率文字一缩小就闪；贴墙平面另加 polygon offset。 */
final class CopperTextRenderTypes {
    private static final Map<ResourceLocation, RenderType> CUTOUT = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> CUTOUT_NO_CULL = new HashMap<>();

    private CopperTextRenderTypes() {}

    static RenderType cutout(ResourceLocation loc) {
        RenderType type = CUTOUT.get(loc);
        if (type == null) {
            type = create(loc, false, GameRenderer::getRendertypeEntityCutoutShader);
            if (CUTOUT.size() > 512) CUTOUT.clear();
            CUTOUT.put(loc, type);
        }
        return type;
    }

    static RenderType cutoutNoCull(ResourceLocation loc) {
        RenderType type = CUTOUT_NO_CULL.get(loc);
        if (type == null) {
            type = create(loc, true, GameRenderer::getRendertypeEntityCutoutNoCullShader);
            if (CUTOUT_NO_CULL.size() > 1024) CUTOUT_NO_CULL.clear();
            CUTOUT_NO_CULL.put(loc, type);
        }
        return type;
    }

    private static RenderType create(ResourceLocation loc, boolean noCull, Supplier<ShaderInstance> shader) {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(new RenderStateShard.ShaderStateShard(shader))
                .setTextureState(new RenderStateShard.TextureStateShard(loc, true, true))
                .setTransparencyState(new RenderStateShard.TransparencyStateShard("no_transparency",
                        RenderSystem::disableBlend, () -> { }))
                .setCullState(new RenderStateShard.CullStateShard(!noCull))
                .setLightmapState(new RenderStateShard.LightmapStateShard(true))
                .setOverlayState(new RenderStateShard.OverlayStateShard(true))
                .setLayeringState(new RenderStateShard.LayeringStateShard("copper_polygon_offset",
                        () -> {
                            RenderSystem.enablePolygonOffset();
                            RenderSystem.polygonOffset(-1.0f, -2.0f);
                        },
                        () -> {
                            RenderSystem.polygonOffset(0.0f, 0.0f);
                            RenderSystem.disablePolygonOffset();
                        }))
                .createCompositeState(true);
        return RenderType.create("lupai_copper_cutout", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                256, false, false, state);
    }
}
