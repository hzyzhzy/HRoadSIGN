package com.hzy.lupai.client;

import com.hzy.lupai.block.RoadSignBlock;
import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.block.RoadSignLayout;
import com.hzy.lupai.Lupai;
import com.hzy.lupai.net.PosterNet;
import com.hzy.lupai.poster.PosterLibrary;
import com.hzy.lupai.item.RoadSignItem;
import com.hzy.lupai.render.ObjModel;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.InputStream;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
  * 道路标牌方块渲染：
  * - 骨架：ylupai2_skeleton.obj（原 ylupai2.obj 去掉上下两块牌位前片与地下部分后的底座/立杆/夹具，最低点 y≈0）；
  * - 上下槽各自独立：显示开关关 → 该槽什么都不画（含横杆）；
  * - 显示开：先放牌面背后的金属外壳板（之前的外壳贴图 metal.png，自带 metal_n 法线 + metal_s PBR），
  * 再画按所选标志贴图 alpha 轮廓建模的牌体（正面标志贴图 / 背面与侧边 metal），
  * 最后画牌面背后的横杆（单独模型，按牌体该高度宽度同步缩短，贴图 ylupai2.png）。
 */
public class RoadSignRenderer implements BlockEntityRenderer<RoadSignBlockEntity> {
    private static final ResourceLocation SKEL_TEX = new ResourceLocation("lupai", "textures/sign/ylupai2.png");
    private static ObjModel MODEL;
    private static boolean tried;
    private static ObjModel BASE, SHAFT, CAP, CLAMP, RAIL;
    private static boolean partsTried;
    private static final float SHAFT_HEIGHT = 3.2062f;
    private static final float RAIL_BASE_WIDTH = 0.813f;
    /** 竖杆、杆帽、扣环同步加粗比例，避免杆粗扣环细的错位。 */
    private static final float POLE_THICKNESS = 1.20f;
    private record PicKey(String name, int w, int h) {}
    private record DynKey(String name, int w, int h, int slot, long pos) {}
    private record DynTex(int tag, ResourceLocation loc) {}
    private static final Map<PicKey, ResourceLocation> PICTURES = new LinkedHashMap<>(16, .75f, true);
    private static final Map<DynKey, DynTex> DYNAMIC = new LinkedHashMap<>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<DynKey, DynTex> e) {
            if (size() <= 24) return false;
            Minecraft.getInstance().getTextureManager().release(e.getValue().loc());
            return true;
        }
    };
    private static final Map<Long, ResourceLocation> LIVE = new HashMap<>();
    private static final Deque<ResourceLocation> PICTURE_FREE = new ArrayDeque<>();

    /** 牌位几何（原 obj 牌板范围，单位=格）：宽 18/16=1.125，上下两槽 y 区间如下 */
    public static final float PLATE_HALF_W = 0.5625f;
    public static final float TOP_Y0 = 2.375f, TOP_Y1 = 3.5f;
    public static final float BOT_Y0 = 1.1875f, BOT_Y1 = 2.3125f;
    /** 牌面相对杆轴前移：杆件加粗 20% 后扣环外沿 z≈0.0912，留 0.0048 格净间隙避免穿牌。 */
    public static final float PLATE_Z = 0.0960f;
    /**
     * 整套模型一起向牌面正前方平移。实测原网格：龙门架/信息屏竖杆顶点半径 0.26，牌面背面 z=0.0865；
     * 牌面跨越 x=0，因此不相交要求 D ≥ 0.1735。道路标牌竖杆最大半径 0.066589、扣环 0.076152，
     * 按龙门架八边形逐边约束，竖杆/扣环完全藏入分别允许 D ≤ 0.188885 / 0.177577。
     * 取 0.175 位于可行区间 [0.1735, 0.177577]：牌面与龙门架立柱留 0.0015 间隙且自身竖杆与扣环全藏入。
     * 交通灯杆主柱半径 0.22，牌面间隙 0.0415，自身竖杆仅最尖端外露约 0.022 格作为连接处。
     */
    public static final float MODEL_FORWARD_SHIFT = 0.175f;
    /** RoadSignShapes.renderRectPlate/renderPlate 的 zFront 参数。 */
    public static final float PLATE_BACK_LOCAL_Z = PLATE_Z + 0.0005f;
    /** 与 RoadSignShapes.THICK 相同；贴图正面在 zFront + PLATE_THICKNESS。 */
    public static final float PLATE_THICKNESS = 0.0625f / 4f;
    public static final float PLATE_FACE_LOCAL_Z = PLATE_BACK_LOCAL_Z + PLATE_THICKNESS;

    public RoadSignRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static void ensure() {
        if (tried) return;
        tried = true;
        try (InputStream in = RoadSignRenderer.class.getResourceAsStream("/assets/lupai/models/road_sign/ylupai2_skeleton.obj")) {
            if (in != null) MODEL = ObjModel.load(in);
        } catch (Throwable ignored) {
        }
    }

    private static ObjModel loadPart(String name) {
        try (InputStream in = RoadSignRenderer.class.getResourceAsStream(
                "/assets/lupai/models/road_sign/" + name)) {
            return in == null ? null : ObjModel.load(in);
        } catch (Throwable t) {
            Lupai.LOG.error("道路标牌动态杆件加载失败: {}", name, t);
            return null;
        }
    }

    private static boolean ensureParts() {
        if (partsTried) return BASE != null && SHAFT != null && CAP != null && CLAMP != null && RAIL != null;
        partsTried = true;
        BASE = loadPart("ylupai2_base.obj");
        SHAFT = loadPart("ylupai2_shaft.obj");
        CAP = loadPart("ylupai2_cap.obj");
        CLAMP = loadPart("ylupai2_clamp.obj");
        RAIL = loadPart("ylupai2_rail.obj");
        return BASE != null && SHAFT != null && CAP != null && CLAMP != null && RAIL != null;
    }

    /** 图片牌面缓存随图库版本和登出释放；调用方须等本帧批次结束。 */
    static void clearPictures() {
        var tm = Minecraft.getInstance().getTextureManager();
        PICTURES.values().forEach(tm::release);
        PICTURES.clear();
        DYNAMIC.values().forEach(d -> tm.release(d.loc()));
        DYNAMIC.clear();
        while (!PICTURE_FREE.isEmpty()) tm.release(PICTURE_FREE.poll());
    }

    static void finishPictures() {
        if (PICTURE_FREE.isEmpty()) return;
        var tm = Minecraft.getInstance().getTextureManager();
        while (!PICTURE_FREE.isEmpty()) tm.release(PICTURE_FREE.poll());
    }

    /** 牌面编辑器实时预览：把当前未保存的牌面直接覆盖到世界里的这一槽路牌。 */
    public static void setLivePoster(BlockPos pos, int slot, BufferedImage img) {
        long key = pos.asLong() * 2L + (slot == 1 ? 1 : 0);
        ResourceLocation old = LIVE.remove(key);
        if (old != null) Minecraft.getInstance().getTextureManager().release(old);
        if (img != null) LIVE.put(key, GantryRenderer.upload("roadsign_live", img));
    }

    public static void clearLivePoster(BlockPos pos, int slot) {
        long key = pos.asLong() * 2L + (slot == 1 ? 1 : 0);
        ResourceLocation old = LIVE.remove(key);
        if (old != null) Minecraft.getInstance().getTextureManager().release(old);
    }

    private static ResourceLocation livePoster(BlockPos pos, int slot) {
        return LIVE.get(pos.asLong() * 2L + (slot == 1 ? 1 : 0));
    }

    /** 编辑器生成的图片按矩形实际宽高比裁切为贴图；缺图时请求同步并退回空白矩形。 */
    private static ResourceLocation editorTexture(String name, float aspect, RoadSignBlockEntity be, int slot) {
        ResourceLocation live = livePoster(be.getBlockPos(), slot);
        if (live != null) return live;
        if (name == null || name.isEmpty()) return null;
        int w, h;
        if (aspect >= 1f) { w = 1024; h = Math.max(1, Math.round(1024f / aspect)); }
        else { w = Math.max(1, Math.round(1024f * aspect)); h = 1024; }
        if (GantrySignEditorScreen.hasDynamicText(name)) {
            SignDataProvider.ensureLoaded();
            int tag = com.hzy.lupai.data.SignContent.cacheTag();
            DynKey dk = new DynKey(name, w, h, slot, be.getBlockPos().asLong());
            DynTex old = DYNAMIC.get(dk);
            if (old != null && old.tag() == tag) return old.loc();
            BufferedImage dyn = GantrySignEditorScreen.renderRuntime(be.getBlockPos(), aspect, name, w, slot);
            if (dyn != null) {
                if (old != null) Minecraft.getInstance().getTextureManager().release(old.loc());
                ResourceLocation loc = GantryRenderer.upload("roadsign_dyn", dyn);
                DYNAMIC.put(dk, new DynTex(tag, loc));
                return loc;
            }
        }
        PicKey key = new PicKey(name, w, h);
        ResourceLocation cached = PICTURES.get(key);
        if (cached != null) return cached;
        PosterLibrary.Entry entry = PosterLibrary.byName(name);
        if (entry == null) {
            PosterNet.ClientSync.requestMissing(name);
            return null;
        }
        BufferedImage img = PosterLibrary.fitToCanvas(entry.index, w, h);
        if (img == null) return null;
        ResourceLocation loc = GantryRenderer.upload("roadsign", img);
        PICTURES.put(key, loc);
        while (PICTURES.size() > 48) {
            var it = PICTURES.entrySet().iterator();
            Map.Entry<PicKey, ResourceLocation> oldest = it.next();
            it.remove();
            PICTURE_FREE.add(oldest.getValue());
        }
        return loc;
    }

    /** 模型高约 3.5 格：默认按 1×1×1 方块包围盒做视锥剔除，玩家抬头看牌时方块本体不在视锥 → 整个牌子被剔除消失。与路牌一致：关掉视锥剔除（模型仅几千顶点，代价很小） */
    @Override
    public boolean shouldRenderOffScreen(RoadSignBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        try {
            return (int) Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0);
        } catch (Throwable t) {
            return 512;
        }
    }

    @Override
    public void render(RoadSignBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buf, int light, int overlay) {
        BlockState st = be.getBlockState();
        Direction facing = st.hasProperty(RoadSignBlock.FACING) ? st.getValue(RoadSignBlock.FACING) : Direction.NORTH;
        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-facing.toYRot()));
        renderModel(pose, buf, light, be);
        pose.popPose();
    }

    /** 世界渲染与 GUI 实时预览共用：pose 已处于模型局部坐标系 */
    public static void renderModel(PoseStack pose, MultiBufferSource buf, int light, RoadSignBlockEntity be) {
        pose.pushPose();
        pose.translate(0f, 0f, MODEL_FORWARD_SHIFT);
        try {
            renderModelAt(pose, buf, light, be);
        } finally {
            pose.popPose();
        }
    }

    /**
     * 当前槽正面设计框在世界中的位置，供牌面编辑器取景。
     * 矩形槽的 w/h/cy 就是 renderRectPlate 的牌面外沿；非矩形槽的 w/h 是 layout 的 1.125×1.125
     * 设计方框，实际轮廓由 renderPlate 的 EXP 放大绘制。两者牌面中心在模型局部 x=0。
     */
    public static RoadSignPreviewCamera.Plate previewPlate(BlockPos pos, RoadSignLayout.Slot slot, Direction facing) {
        double nx = facing.getStepX();
        double nz = facing.getStepZ();
        double len = Math.hypot(nx, nz);
        if (len < 1e-9) throw new IllegalArgumentException("Road sign facing must be horizontal: " + facing);
        nx /= len;
        nz /= len;
        double forward = MODEL_FORWARD_SHIFT + PLATE_FACE_LOCAL_Z;
        // renderRectPlate/renderPlate 都把牌面画在模型局部 x=0，layout.cx 不参与当前渲染。
        double cx = pos.getX() + 0.5 + nx * forward;
        double cy = pos.getY() + slot.cy;
        double cz = pos.getZ() + 0.5 + nz * forward;
        return new RoadSignPreviewCamera.Plate(cx, cy, cz, slot.w, slot.h, nx, nz);
    }

    public static RoadSignPreviewCamera.Fit previewFit(BlockPos pos, RoadSignLayout.Slot slot, Direction facing,
                                                        RoadSignPreviewCamera.ScreenBox target, int viewWidth,
                                                        int viewHeight, float fovDeg) {
        return RoadSignPreviewCamera.fit(previewPlate(pos, slot, facing), target, viewWidth, viewHeight, fovDeg);
    }

    /**
     * 牌面编辑器取景入口：读取真实方块朝向、当前 layout 槽位和正面几何，解出最终相机姿势。
     * left/top/width/height 与 viewW/viewH 必须使用同一坐标单位（GUI 逻辑像素或 framebuffer 像素均可）。
     * 牌面与目标矩形宽高比不一致时让牌面长边贴合目标对应边并居中，使四角最大误差最小；
     * 槽位无效或未显示、参数非法时返回 null。
     */
    public static RoadSignPreviewCamera.Fit computeForEditor(BlockPos pos, int slot,
                                                              double left, double top, double width, double height,
                                                              int viewW, int viewH) {
        if (pos == null || (slot != 0 && slot != 1) || viewW <= 0 || viewH <= 0) return null;
        if (!Double.isFinite(left) || !Double.isFinite(top)
                || !(width > 0.0) || !(height > 0.0)
                || !Double.isFinite(width) || !Double.isFinite(height)) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        BlockState state = mc.level.getBlockState(pos);
        if (!(state.getBlock() instanceof RoadSignBlock) || !state.hasProperty(RoadSignBlock.FACING)) return null;
        if (!(mc.level.getBlockEntity(pos) instanceof RoadSignBlockEntity be)) return null;
        RoadSignLayout.Slot p = be.layout().get(slot);
        if (p == null || !p.enabled) return null;
        Direction facing = state.getValue(RoadSignBlock.FACING);
        if (facing.getAxis() == Direction.Axis.Y) return null;
        try {
            return previewFit(pos, p, facing, RoadSignPreviewCamera.box(left, top, width, height),
                    viewW, viewH, CameraRig.PREVIEW_FOV);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static void renderModelAt(PoseStack pose, MultiBufferSource buf, int light, RoadSignBlockEntity be) {
        ensure();
        RoadSignLayout.Layout layout = be.layout();
        // 始终使用拆分杆件：旧 skeleton.obj 里嵌有横杆残面，关闭槽位时会残留贴图。
        if (ensureParts()) {
            boolean hidePole = be.getLevel() != null
                    && RoadSignItem.isSupportedHost(be.getLevel().getBlockState(be.getBlockPos().below()));
            renderDynamic(pose, buf, light, be, layout, hidePole);
            return;
        }
        boolean fallbackHidePole = be.getLevel() != null
                && RoadSignItem.isSupportedHost(be.getLevel().getBlockState(be.getBlockPos().below()));
        if (MODEL != null && !fallbackHidePole) {
            VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(SKEL_TEX));
            MODEL.feedWorldFiltered(vc, pose.last().pose(), light, 1f, 1f, 1f, 1f, null);
        }
        for (int slot = 0; slot < 2; slot++) {
            if (!be.isEnabled(slot)) continue;   // 关闭：不显示这一槽的牌
            float y0 = slot == 0 ? TOP_Y0 : BOT_Y0;
            float y1 = slot == 0 ? TOP_Y1 : BOT_Y1;
            float cy = (y0 + y1) / 2f;
            int shape = be.getShape(slot);
            int icon = be.getIcon(slot);
            if (icon < 0) icon = SignFlagLibrary.firstOfShape(shape);   // 没选 → 默认该形状第一个预制标志
            RoadSignShapes.renderPlate(pose, buf, light, shape, icon, cy, PLATE_BACK_LOCAL_Z, PLATE_HALF_W, be, slot);
        }
        // 牌面背后的横杆：单独模型，按所选标志在该高度的宽度同步缩短
        RoadSignBars.render(pose, buf, light, be);
    }

    private static void feed(ObjModel model, VertexConsumer vc, PoseStack pose, int light) {
        model.feedWorldFiltered(vc, pose.last().pose(), light, 1f, 1f, 1f, 1f, null);
    }

    private static void renderDynamic(PoseStack pose, MultiBufferSource buf, int light,
                                      RoadSignBlockEntity be, RoadSignLayout.Layout layout, boolean hidePole) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(SKEL_TEX));
        float spread = poleSpread(layout, be);
        float[] poleXs = spread > 0f ? new float[]{-spread, spread} : new float[]{0f};
        if (!hidePole) {
            for (float px : poleXs) {
                pose.pushPose();
                pose.translate(px, 0f, 0f);
                pose.scale(POLE_THICKNESS, 1f, POLE_THICKNESS);
                feed(BASE, vc, pose, light);
                pose.popPose();
                // 杆身按原长度分段重复贴图，竖杆要伸多高就叠多少段，不拉伸拉花。
                float y = 0f, remaining = layout.poleTop;
                while (remaining > 1e-4f) {
                    float seg = Math.min(SHAFT_HEIGHT, remaining);
                    pose.pushPose();
                    pose.translate(px, y, 0f);
                    pose.scale(POLE_THICKNESS, seg / SHAFT_HEIGHT, POLE_THICKNESS);
                    feed(SHAFT, vc, pose, light);
                    pose.popPose();
                    y += seg;
                    remaining -= seg;
                }
                pose.pushPose();
                pose.translate(px, layout.poleTop - SHAFT_HEIGHT, 0f);
                pose.scale(POLE_THICKNESS, 1f, POLE_THICKNESS);
                feed(CAP, vc, pose, light);
                pose.popPose();
            }
        }

        for (int s = 0; s < 2; s++) {
            RoadSignLayout.Slot p = layout.get(s);
            if (!p.enabled) continue;
            float[] ys = {p.railTopY(), p.railBottomY()};
            for (int r = 0; r < ys.length; r++) {
                float ry = ys[r];
                // 扣环沿竖杆移到牌面的新高度，不随牌面宽度变形。
                for (float px : poleXs) {
                    pose.pushPose();
                    pose.translate(px, ry, 0f);
                    pose.scale(POLE_THICKNESS, POLE_THICKNESS, POLE_THICKNESS);
                    feed(CLAMP, vc, pose, light);
                    pose.popPose();
                }

                float railW;
                if (p.rect) {
                    railW = Math.max(0.18f, p.w * 0.74f);
                } else {
                    int icon = p.icon;
                    if (icon < 0) icon = SignFlagLibrary.firstOfShape(p.shape);
                    float yn = (ry - p.cy) / RoadSignLayout.LEGACY_SIZE;
                    float contour = RoadSignShapes.halfWidthAt(p.shape, icon, yn) * RoadSignLayout.LEGACY_SIZE;
                    railW = Math.max(0.18f, Math.min(p.w * 0.74f, contour * 2f));
                }
                if (spread > 0f) railW = Math.max(railW, spread * 2f + 0.16f);
                pose.pushPose();
                pose.translate(0f, ry, 0f);
                pose.scale(railW / RAIL_BASE_WIDTH, POLE_THICKNESS, POLE_THICKNESS);
                feed(RAIL, vc, pose, light);
                pose.popPose();
            }
        }
        for (int s = 0; s < 2; s++) {
            RoadSignLayout.Slot p = layout.get(s);
            if (!p.enabled) continue;
            if (p.rect) {
                ResourceLocation tex = editorTexture(be.getPosterName(s), p.aspect(), be, s);
                RoadSignShapes.renderRectPlate(pose, buf, light, tex, p.icon, p.cy, p.w * .5f, p.h * .5f,
                        PLATE_BACK_LOCAL_Z, be, s);
            } else {
                int icon = p.icon;
                if (icon < 0) icon = SignFlagLibrary.firstOfShape(p.shape);
                RoadSignShapes.renderPlate(pose, buf, light, p.shape, icon, p.cy, PLATE_BACK_LOCAL_Z, PLATE_HALF_W, be, s);
            }
        }
    }

    private static float poleSpread(RoadSignLayout.Layout layout, RoadSignBlockEntity be) {
        float widest = 0f;
        for (int s = 0; s < 2; s++) {
            RoadSignLayout.Slot p = layout.get(s);
            if (p.enabled && p.rect && p.w >= 3f - 1e-4f) widest = Math.max(widest, p.w);
        }
        return widest >= 3f - 1e-4f ? widest / 4f : 0f;
    }

    /** +Z 朝向的牌面四边形：UV v=0 在顶部 */
    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float x1, float y0, float y1, float z, int light) {
        Matrix3f nm = new Matrix3f(m);
        vc.vertex(m, x0, y0, z).color(255, 255, 255, 255).uv(0f, 1f).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
        vc.vertex(m, x1, y0, z).color(255, 255, 255, 255).uv(1f, 1f).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
        vc.vertex(m, x1, y1, z).color(255, 255, 255, 255).uv(1f, 0f).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
        vc.vertex(m, x0, y1, z).color(255, 255, 255, 255).uv(0f, 0f).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
    }
}
