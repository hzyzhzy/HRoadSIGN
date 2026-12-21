package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.poster.PosterLibrary;
import com.hzy.lupai.net.PosterNet;
import net.minecraft.client.Minecraft;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public final class CityLampRenderer implements BlockEntityRenderer<CityLampBlockEntity> {
    private static final ResourceLocation ATLAS = texture("city_lamps");
    private final Map<String, ObjModel> models = new HashMap<>();
    private final Map<String, ResourceLocation> screens = new HashMap<>();
    private record PosterKey(String name, int width) {}
    private static final Map<PosterKey, ResourceLocation> POSTERS = new java.util.LinkedHashMap<>(64, .75f, true);
    private static long revision = -1;

    static void clearPosters() {
        var textures = Minecraft.getInstance().getTextureManager();
        POSTERS.values().forEach(textures::release);
        POSTERS.clear();
        WeatherDisplay.clear();
    }

    // 等本帧所有批次提交后再释放，避免同一帧内换图导致已排队的广告缺纹理。
    static void finishFrame() {
        if (revision != PosterLibrary.revision()) {
            clearPosters();
            revision = PosterLibrary.revision();
        }
        while (POSTERS.size() > 64) {
            ResourceLocation old = POSTERS.remove(POSTERS.keySet().iterator().next());
            Minecraft.getInstance().getTextureManager().release(old);
        }
        WeatherDisplay.finishFrame();
    }

    private static ResourceLocation poster(String name, float aspect) {
        PosterKey key = new PosterKey(name, Math.round(768 * aspect));
        ResourceLocation cached = POSTERS.get(key);
        if (cached != null) return cached;
        var entry = PosterLibrary.byName(name);
        if (entry == null) {
            PosterNet.ClientSync.requestMissing(name);
            return null;
        }
        var img = PosterLibrary.fitToCanvas(entry.index, key.width(), 768);
        if (img == null) return null;
        ResourceLocation loc = GantryRenderer.upload(name, img);
        POSTERS.put(key, loc);
        return loc;
    }

    public CityLampRenderer(BlockEntityRendererProvider.Context context) {}

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(Lupai.MOD_ID, "textures/decor/" + name + ".png");
    }

    private ObjModel model(String id) {
        if (!models.containsKey(id)) {
            try (InputStream in = CityLampRenderer.class.getResourceAsStream("/assets/lupai/models/decor/" + id + ".obj")) {
                if (in == null) throw new IOException("缺少模型");
                models.put(id, ObjModel.load(in));
            } catch (IOException | RuntimeException e) {
                models.put(id, null);
                Lupai.LOG.error("路灯模型加载失败：{}", id, e);
            }
        }
        return models.get(id);
    }

    @Override public int getViewDistance() { return 256; }
    @Override public boolean shouldRenderOffScreen(CityLampBlockEntity be) { return false; }

    @Override
    public void render(CityLampBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buf, int light, int overlay) {
        Level level = be.getLevel();
        String id = be.lampId();
        ObjModel body = model(id);
        if (level == null || body == null) return;
        BlockPos pos = be.getBlockPos();
        DecorLodIndex.rememberCityLamp(be);
        if (SignLodRenderer.outside(pos)) return;
        NearLodTracker.mark(NearLodTracker.Kind.CITY_LAMP, pos);
        pose.pushPose();
        pose.translate(.5, 0, .5);
        float yaw = -be.getBlockState().getValue(CityLampBlock.FACING).toYRot();
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        boolean show = !be.isAdHidden();
        body.render(pose, buf, 1, light, m -> "body".equals(m) || show && "frame".equals(m) ? ATLAS : null, true);
        body.render(pose, buf, 1, LightTexture.FULL_BRIGHT, m -> "glow".equals(m) || show && "indicator".equals(m) ? ATLAS : null, true);
        CityLampSpec.Panel p = CityLampSpec.panel(id);
        if (p != null && show) {
            ResourceLocation screen = null;
            String fallback = id + "_default";
            if (id.equals("lamp_weather")) {
                fallback = id + "_" + weather(level, pos.above(8));
                screen = WeatherDisplay.texture(level, pos.above(8));
                ObjModel vane = model("lamp_vane");
                if (vane != null) {
                    // 原版无风场；使用共同的世界时钟，抵消杆朝向，让同一路段的风向一致。
                    double t = (level.getGameTime() + (double)partialTick) * .05;
                    double gust = 4 + 9 * level.getRainLevel(partialTick) + 11 * level.getThunderLevel(partialTick);
                    float angle = (float)(126 * Math.sin(t*.084) + 47 * Math.sin(t*.22) + gust * Math.sin(t*1.62));
                    pose.pushPose();
                    pose.mulPose(Axis.YP.rotationDegrees(angle - yaw));
                    vane.renderWithEmissiveCutout(pose, buf, 1, light, m -> ATLAS, "glow"::equals);
                    pose.popPose();
                }
            } else if (!be.getPosterName().isEmpty()) {
                screen = poster(be.getPosterName(), p.aspect());
            }
            if (screen == null) screen = screens.computeIfAbsent(fallback, CityLampRenderer::texture);
            display(pose.last(), buf.getBuffer(RenderType.entityCutout(screen)), p);
        }
        pose.popPose();
    }

    static String weather(Level level, BlockPos pos) {
        if (!level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling()) return "none";
        Biome.Precipitation kind = level.getBiome(pos).value().getPrecipitationAt(pos);
        if (kind == Biome.Precipitation.NONE) return "dry";
        if (!level.isRaining()) return level.isDay() ? "sun" : "night";
        if (kind == Biome.Precipitation.SNOW) return "snow";
        return level.isThundering() ? "storm" : "rain";
    }

    private static void display(PoseStack.Pose pose, VertexConsumer v, CityLampSpec.Panel p) {
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 4; i++) {
                int u = i == 1 || i == 2 ? 1 : 0, t = i < 2 ? 1 : 0;
                float x = p.x() + side * (u - .5f) * p.width(), y = p.y() + (.5f - t) * p.height();
                v.vertex(pose.pose(), x, y, side * p.z()).color(255,255,255,255).uv(u,t)
                        .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                        .normal(pose.normal(), 0, 0, side).endVertex();
            }
        }
    }
}
