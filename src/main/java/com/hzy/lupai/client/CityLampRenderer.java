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
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import com.mojang.blaze3d.platform.NativeImage;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public final class CityLampRenderer implements BlockEntityRenderer<CityLampBlockEntity> {
    private static final ResourceLocation ATLAS = texture("city_lamps");
    private static final Map<String, ObjModel> MODELS = new HashMap<>();
    private final Map<String, ResourceLocation> screens = new HashMap<>();
    private record PosterKey(String name, int width) {}
    private static final Map<PosterKey, ResourceLocation> POSTERS = new java.util.LinkedHashMap<>(64, .75f, true);
    private static final class LiveTex {
        final ResourceLocation location;
        final int width, height;

        LiveTex(ResourceLocation location, int width, int height) {
            this.location = location;
            this.width = width;
            this.height = height;
        }
    }
    private static final Map<Long, LiveTex> LIVE_POSTERS = new HashMap<>();
    // 等本帧已提交的顶点批次结束后再释放，避免关掉编辑器的瞬间抢走正在绘制的纹理。
    private static final java.util.ArrayDeque<ResourceLocation> LIVE_FREE = new java.util.ArrayDeque<>();
    private static int liveSeq;

    public static void setLivePoster(net.minecraft.core.BlockPos pos, java.awt.image.BufferedImage img) {
        if (pos == null || img == null) return;
        int w = img.getWidth(), h = img.getHeight();
        if (w <= 0 || h <= 0) return;
        long key = pos.asLong();
        NativeImage ni = null;
        try {
            TextureManager tm = Minecraft.getInstance().getTextureManager();
            LiveTex cur = LIVE_POSTERS.get(key);
            if (cur != null && cur.width == w && cur.height == h
                    && tm.getTexture(cur.location) instanceof DynamicTexture dt
                    && dt.getPixels() != null) {
                // 同尺寸沿用同一 ResourceLocation，已烘焙的 VBO / 渲染批次不用换纹理。
                writePixels(dt.getPixels(), img, w, h);
                dt.upload();
                PlateFinish.changed(cur.location);
                return;
            }
            ni = toNative(img, w, h);
            ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "lamp_live_" + (liveSeq++));
            tm.register(loc, new DynamicTexture(ni));
            ni = null;
            LIVE_POSTERS.put(key, new LiveTex(loc, w, h));
            // 窗口缩放后旧 NativeImage 装不下新尺寸；旧纹理延迟到本帧绘制结束再释放。
            if (cur != null) LIVE_FREE.add(cur.location);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 灯杆实时预览贴图更新失败: {}", t.toString());
        } finally {
            if (ni != null) ni.close();
        }
    }

    private static NativeImage toNative(java.awt.image.BufferedImage img, int w, int h) {
        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        try {
            writePixels(ni, img, w, h);
            return ni;
        } catch (RuntimeException | Error t) {
            ni.close();
            throw t;
        }
    }

    /** BufferedImage 的 ARGB 转 NativeImage.setPixelRGBA 的 ABGR 布局；整行取像素。 */
    private static void writePixels(NativeImage ni, java.awt.image.BufferedImage img, int w, int h) {
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            img.getRGB(0, y, w, 1, row, 0, w);
            for (int x = 0; x < w; x++) {
                int argb = row[x];
                ni.setPixelRGBA(x, y, (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF));
            }
        }
    }

    public static void clearLivePoster(net.minecraft.core.BlockPos pos) {
        if (pos == null) return;
        LiveTex old = LIVE_POSTERS.remove(pos.asLong());
        if (old != null) LIVE_FREE.add(old.location);
    }
    private static long revision = -1;

    static void clearPosters() {
        var textures = Minecraft.getInstance().getTextureManager();
        POSTERS.values().forEach(textures::release);
        POSTERS.clear();
        WeatherDisplay.clear();
        RoadSignRenderer.clearPictures();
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
        RoadSignRenderer.finishPictures();
        if (!LIVE_FREE.isEmpty()) {
            var textures = Minecraft.getInstance().getTextureManager();
            while (!LIVE_FREE.isEmpty()) {
                try {
                    textures.release(LIVE_FREE.poll());
                } catch (Throwable t) {
                    Lupai.LOG.warn("[lupai] 释放灯杆实时预览贴图失败: {}", t.toString());
                }
            }
        }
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

    private static ObjModel model(String id) {
        if (!MODELS.containsKey(id)) {
            try (InputStream in = CityLampRenderer.class.getResourceAsStream("/assets/lupai/models/decor/" + id + ".obj")) {
                if (in == null) throw new IOException("缺少模型");
                MODELS.put(id, ObjModel.load(in));
            } catch (IOException | RuntimeException e) {
                MODELS.put(id, null);
                Lupai.LOG.error("路灯模型加载失败：{}", id, e);
            }
        }
        return MODELS.get(id);
    }

    /**
     * 设置界面用的静态灯杆预览：与游戏内近景使用同一模型、朝向和广告板逻辑；
     * 不依赖世界里的方块实体，天气屏固定显示晴天，风向标停在预览角度。
     */
    public static void renderPreview(PoseStack pose, MultiBufferSource buf, int light, String id,
                                     Direction facing, String posterName, boolean adHidden) {
        ObjModel body = model(id);
        if (body == null) return;
        pose.pushPose();
        applyModelTransform(pose, facing);
        boolean show = !adHidden;
        drawBody(body, pose, buf, light, show);
        CityLampSpec.Panel p = CityLampSpec.panel(id);
        if (p != null && show) {
            ResourceLocation screen = null;
            String fallback = id + "_default";
            if ("lamp_weather".equals(id)) {
                fallback = "lamp_weather_sun";
                ObjModel vane = model("lamp_vane");
                if (vane != null) {
                    pose.pushPose();
                    pose.mulPose(Axis.YP.rotationDegrees(28f));
                    vane.renderWithEmissiveCutout(pose, buf, 1, light, m -> ATLAS, "glow"::equals);
                    pose.popPose();
                }
            } else if (posterName != null && !posterName.isEmpty()) {
                screen = poster(posterName, p.aspect());
            }
            if (screen == null) screen = texture(fallback);
            display(pose.last(), buf.getBuffer(RenderType.entityCutout(screen)), p);
        }
        pose.popPose();
    }

    @Override public int getViewDistance() {
        try {
            return (int) Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0);
        } catch (Throwable t) {
            return 512;
        }
    }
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
        Direction facing = be.getBlockState().getValue(CityLampBlock.FACING);
        applyModelTransform(pose, facing);
        float yaw = modelYawDegrees(facing);
        LiveTex liveTex = LIVE_POSTERS.get(pos.asLong());
        ResourceLocation live = liveTex == null ? null : liveTex.location;
        // 编辑中的实时牌面必须可见，即使方块当前被切换成隐藏广告。
        boolean show = !be.isAdHidden() || live != null;
        if (!StaticObjMesh.draw(body, pose, light, show, null, null,
                target -> drawBody(body, new PoseStack(), target, light, show))) {
            drawBody(body, pose, buf, light, show);
        }
        CityLampSpec.Panel p = CityLampSpec.panel(id);
        if (p != null && show) {
            // 实时牌面优先级最高：编辑中存档里的海报名可能为空，或广告被设为隐藏。
            ResourceLocation screen = live;
            String fallback = id + "_default";
            if (id.equals("lamp_weather")) {
                if (screen == null) {
                    fallback = id + "_" + weather(level, pos.above(8));
                    screen = WeatherDisplay.texture(level, pos.above(8));
                }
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
            } else if (screen == null && !be.getPosterName().isEmpty()) {
                screen = poster(be.getPosterName(), p.aspect());
            }
            if (screen == null) screen = screens.computeIfAbsent(fallback, CityLampRenderer::texture);
            screen = PlateFinish.face(be, 0, screen);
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

    /** 模型原点到方块原点的平移；render / renderPreview 与 LampPreviewCamera 共用。 */
    static final double MODEL_PIVOT_X = .5;
    static final double MODEL_PIVOT_Y = 0.0;
    static final double MODEL_PIVOT_Z = .5;

    /** 模型局部 +Z 方向经 Axis.YP 旋转到世界后的角度；pose.mulPose 使用。 */
    static float modelYawDegrees(Direction facing) {
        return -facing.toYRot();
    }

    private static void applyModelTransform(PoseStack pose, Direction facing) {
        pose.translate(MODEL_PIVOT_X, MODEL_PIVOT_Y, MODEL_PIVOT_Z);
        pose.mulPose(Axis.YP.rotationDegrees(modelYawDegrees(facing)));
    }

    private static void drawBody(ObjModel body, PoseStack pose, MultiBufferSource buf, int light, boolean show) {
        body.render(pose, buf, 1, light, m -> "body".equals(m) || show && "frame".equals(m) ? ATLAS : null, true);
        body.render(pose, buf, 1, LightTexture.FULL_BRIGHT, m -> "glow".equals(m) || show && "indicator".equals(m) ? ATLAS : null, true);
    }
}
