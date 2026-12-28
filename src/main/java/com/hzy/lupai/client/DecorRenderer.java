package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.DecorBlockEntity;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
  * 护栏 / 隔离栏 / 隔离带 / 轮廓桩 / 鱼骨线 的 OBJ 渲染器。
  * <p>
  * 几何与贴图来自 [NTE]交通与道路 资源包，已在 assets/lupai/models/decor 与
  * assets/lupai/textures/decor 下（贴图同目录带 _n 法线 / _s PBR / _e 自发光）。
 */
public class DecorRenderer implements BlockEntityRenderer<DecorBlockEntity> {

    /** 模型 id → 贴图名（textures/decor/<name>.png） */
    static final Map<String, String> TEX_OF = Map.ofEntries(
            Map.entry("delineator_post", "texture3"),
            Map.entry("fishbone_line_a", "texture1"),
            Map.entry("fishbone_line_b", "texture1"),
            Map.entry("guardrail_double_wave", "langan"),
            Map.entry("guardrail_triple_wave", "langan"),
            Map.entry("highway_median", "langan"),
            Map.entry("divider_barrier_1", "langan2"),
            Map.entry("divider_barrier_2", "langan5"),
            Map.entry("divider_barrier_3", "langan6"),
            Map.entry("guardrail_concrete_side", "langan3"),
            Map.entry("guardrail_concrete_center", "langan3"),
            Map.entry("guardrail_bridge_1", "langan10"),
            Map.entry("guardrail_bridge_2", "langan11"),
            Map.entry("divider_barrier_miku", "langan7"),
            Map.entry("road_stud", "road_stud_body"),
            Map.entry("street_lamp", "lamp_satin"),
            Map.entry("chevron_bent_left", "lupai1"),
            Map.entry("chevron_bent_right", "lupai1"),
            Map.entry("chevron_bent_right_rev", "lupai1"),
            Map.entry("chevron_straight_left", "lupai1"),
            Map.entry("chevron_straight_right", "lupai1"),
            Map.entry("chevron_straight_left_s", "lupai2"),
            Map.entry("chevron_straight_right_s", "lupai2"));

    /**
      * 部分隔离栏的放大倍率：每隔 3 格摆放时，相邻两段端部竖杆重合为一体。
      * 目标半长 1.51（1.5 再略大一点点 → 两段竖杆略微互相包住，不共面所以不会闪烁）。
     */
    static final Map<String, Float> SCALE = Map.of(
            "divider_barrier_1", 1.143f,      // langan2：端杆中心 1.366 → 1.561（与 miku 同位置）
            "divider_barrier_2", 1.1353f,     // langan5：端杆中心 1.375 → 1.561
            "divider_barrier_3", 1.1353f,     // langan6：与 miku 相同
            "divider_barrier_miku", 1.1353f); // langan7：半长 1.33 → 1.51

    /** 初音式隔离栏的发光贴图（中间的青绿色部分会亮） */
    static final ResourceLocation MIKU_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan7_e_mask.png");
    /** 波形护栏的黄色小灯发光贴图（只有金色菱形灯像素亮） */
    static final ResourceLocation LAMP_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan_e.png");
    /** 发光道钉：琥珀反光透镜 + 自发光 */
    static final ResourceLocation ROAD_STUD_LENS = new ResourceLocation(Lupai.MOD_ID, "textures/decor/road_stud_lens.png");
    static final ResourceLocation ROAD_STUD_LENS_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/road_stud_lens_e.png");

    /** 诱导标正面牌面的箭头贴图（重画的 64x64 三重箭头） */
    private static final Map<String, String> ARROW_TEX = Map.ofEntries(
            Map.entry("chevron_bent_left", "arrow_left_green"),
            Map.entry("chevron_bent_right", "arrow_right_green"),
            Map.entry("chevron_straight_right", "arrow_right_green"),
            Map.entry("chevron_straight_left", "arrow_left_green"),
            Map.entry("chevron_bent_right_rev", "arrow_right_green"),
            Map.entry("chevron_straight_left_s", "arrow_left_gold"),
            Map.entry("chevron_straight_right_s", "arrow_right_gold"));
    private static final Map<String, ResourceLocation> ARROW_CACHE = new HashMap<>();

    static ResourceLocation arrowTex(String id) {
        String n = ARROW_TEX.getOrDefault(id, "arrow_right_green");
        return ARROW_CACHE.computeIfAbsent(n, k ->
                new ResourceLocation(Lupai.MOD_ID, "textures/decor/" + k + ".png"));
    }

    /** 诱导标正面的透明反光膜贴图（带同目录 film_overlay_n.png / film_overlay_s.png） */
    static final ResourceLocation FILM_OVERLAY =
            new ResourceLocation(Lupai.MOD_ID, "textures/decor/film_overlay.png");

    private static final Map<String, ObjModel> MODELS = new HashMap<>();
    private static final Map<String, ResourceLocation> TEX = new HashMap<>();
    private static final Map<String, float[]> SHADOW_BOUNDS = new HashMap<>();
    /** 阴影盒用的全不透明贴图：原贴图的透明背景会把 cutout 阴影盒裁成碎片。 */
    private static final ResourceLocation SHADOW_BOX_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan2.png");

    /** 护栏 / 隔离栏 / 高速隔离带：shadow pass 直接用真实模型，投出梁、立柱与镂空对应的轮廓。 */
    private static boolean preciseShadow(String id) {
        return id.startsWith("guardrail_") || id.startsWith("divider_barrier_") || "highway_median".equals(id);
    }

    private static boolean inShadowPass() {
        try {
            return TrafficLightRenderer.shadowPassNow();
        } catch (Throwable t) {
            return false;
        }
    }

    private static RenderType cut(ResourceLocation tex) {
        return RenderType.entityCutoutNoCull(tex);
    }

    public DecorRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static final java.util.Map<String, ObjModel> EMISSIVE_MODELS = new java.util.HashMap<>();

    /** LAMP_E 发光层子模型（只含 langan_e.png 上有亮像素的 quad），按 id 缓存 */
    static ObjModel emissiveLampModel(String id) {
        ObjModel cached = EMISSIVE_MODELS.get(id);
        if (cached != null) return cached;
        ObjModel base = model(id);
        if (base == null) return null;
        ObjModel sub = base.emissiveSubset("/assets/lupai/textures/decor/langan_e.png");
        EMISSIVE_MODELS.put(id, sub);
        return sub;
    }

    static ObjModel emissiveSubsetModel(String id, String texPath) {
        String key = id + "|" + texPath;
        ObjModel cached = EMISSIVE_MODELS.get(key);
        if (cached != null) return cached;
        ObjModel base = model(id);
        if (base == null) return null;
        ObjModel sub = base.emissiveSubset(texPath);
        EMISSIVE_MODELS.put(key, sub);
        return sub;
    }

    static ObjModel model(String id) {
        if (MODELS.containsKey(id)) return MODELS.get(id);
        ObjModel m = null;
        try (InputStream in = DecorRenderer.class
                .getResourceAsStream("/assets/lupai/models/decor/" + id + ".obj")) {
            if (in != null) m = ObjModel.load(in);
            else Lupai.LOG.error("装饰 OBJ 缺失: {}", id);
        } catch (Exception e) {
            Lupai.LOG.error("装饰 OBJ 载入失败: {}", id, e);
        }
        MODELS.put(id, m);
        return m;
    }

    static ResourceLocation tex(String id) {
        String name = TEX_OF.getOrDefault(id, "langan");
        return TEX.computeIfAbsent(name, n ->
                new ResourceLocation(Lupai.MOD_ID, "textures/decor/" + n + ".png"));
    }

    /** 渲染距离随玩家视距（与路牌 / 灯杆同口径）：BlockEntityRenderer 默认 64 格是写死的，超了整块不画。 */
    @Override
    public int getViewDistance() {
        try {
            return (int) Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0);
        } catch (Throwable t) {
            return 512;
        }
    }

    @Override
    public void render(DecorBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buf, int light, int overlay) {
        NearLodTracker.mark(NearLodTracker.Kind.DECOR, be.getBlockPos());
        DecorLodIndex.remember(be);
        // VBO 优化：与红绿灯灯箱同一套（静态 VertexBuffer + 帧末 drawWithShader）。
        // 返回 true = 已登记到 VBO 队列，本帧不再逐顶点提交；失败/不可用时自动走下面原来的逐顶点路径。
        if (DecorVbo.trySubmit(be, light, pose)) return;
        renderModel(be.getBlockState(), be.getAngle(), pose, buf, light, inShadowPass(), PlateFinish.mix(be.getBlockPos().asLong()+1));
    }

    public static void renderModel(BlockState st, float angle, PoseStack pose, MultiBufferSource buf,
                                   int light, boolean shadow) {
        renderModel(st, angle, pose, buf, light, shadow, 0);
    }

    private static void renderModel(BlockState st, float angle, PoseStack pose, MultiBufferSource buf,
                                    int light, boolean shadow, long seed) {
        if (st.getBlock() instanceof com.hzy.lupai.block.RoadStudBlock) {
            // 发光道钉：按 FACING（贴着的面）摆正——上/下/东南西北 6 向
            ObjModel m0 = model("road_stud");
            if (m0 == null) return;
            ObjModel m = m0;
            Direction face = st.getValue(com.hzy.lupai.block.RoadStudBlock.FACING);
            pose.pushPose();
            switch (face) {
                case UP -> pose.translate(0.5, 0.0, 0.5);
                case DOWN -> { pose.translate(0.5, 1.0, 0.5); pose.mulPose(Axis.XP.rotationDegrees(180f)); }
                case NORTH -> { pose.translate(0.5, 0.5, 1.0); pose.mulPose(Axis.XP.rotationDegrees(-90f)); }
                case SOUTH -> { pose.translate(0.5, 0.5, 0.0); pose.mulPose(Axis.XP.rotationDegrees(90f)); }
                case EAST -> { pose.translate(0.0, 0.5, 0.5); pose.mulPose(Axis.ZP.rotationDegrees(-90f)); }
                case WEST -> { pose.translate(1.0, 0.5, 0.5); pose.mulPose(Axis.ZP.rotationDegrees(90f)); }
            }
            // 绕所贴面的法线（模型局部 Y 轴）旋转：按放置时的玩家朝向
            pose.mulPose(Axis.YP.rotationDegrees(st.getValue(com.hzy.lupai.block.RoadStudBlock.ROT) * 90f));
            m.render(pose, buf, 1.0f, light, mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS : tex("road_stud"));
            if (!shadow) m.renderEmissiveOverlay(pose, buf, 1.0f, mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS_E : null);
            pose.popPose();
            return;
        }
        if (!(st.getBlock() instanceof DecorBlock db)) return;
        String id = db.getModelId();
        ObjModel m0 = model(id);
        if (m0 == null) return;
        ObjModel m = m0;

        Direction dir = st.getValue(DecorBlock.FACING);
        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        // 这些模型的原朝向与玩家放置朝向相反：再转 180°
        // 鱼骨线：开口背对玩家；轮廓桩：朝左；线形诱导标：画箭头的一面正对玩家
        boolean flip180 = db.isMarking() || db.isChevron() || "delineator_post".equals(id);
        float yaw = 180f - dir.toYRot() + (flip180 ? 180f : 0f);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        float sc = SCALE.getOrDefault(id, 1f);
        if (sc != 1f) pose.scale(sc, sc, sc);
        if (db.isChevron()) {
            // 绕杆脚固定点的竖直轴旋转：模型导入时已把杆脚底部中心拉到局部原点 (0,0,0)，
            // 这里 translate(0.5,0,0.5) 之后原点就在方块中心 (0.5,0,0.5) = 杆脚固定点
            pose.mulPose(Axis.YP.rotationDegrees(angle));
        }
        // shadow pass：护栏/隔离栏外形镂空，必须按真实模型投影；其余小件仍用 AABB 盒省顶点，
        // 但盒子改用不透明贴图，不能再让原贴图的透明背景把阴影裁碎。
        if (shadow && !preciseShadow(id) && !"road_stud".equals(id)) {
            drawShadowBox(pose.last(), buf.getBuffer(cut(SHADOW_BOX_TEX)), SHADOW_BOUNDS.computeIfAbsent(id, key -> m0.bounds()), light);
            pose.popPose();
            return;
        }
        if ("road_stud".equals(id)) {
            // 发光道钉：钉体金属 + 琥珀透镜（透镜自发光叠加）
            m.render(pose, buf, 1.0f, light, mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS : tex(id));
            m.renderEmissiveOverlay(pose, buf, 1.0f,
                    mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS_E : null);
        } else if ("street_lamp".equals(id)) {
            // 路灯：灯头（glow 材质）满亮自发暖白光
            m.renderWithEmissive(pose, buf, 1.0f, light, mat -> tex(id),
                    mat -> mat.startsWith("glow"));
        } else if ("divider_barrier_miku".equals(id)) {
            // 初音式隔离栏：本体 + 自发光叠加层（中间的青绿色发光）
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
            if (!shadow) m.renderEmissiveOverlay(pose, buf, 1.0f, mat -> MIKU_E);
        } else if ("guardrail_double_wave".equals(id) || "guardrail_triple_wave".equals(id)
                || "highway_median".equals(id)) {
            // 波形护栏/高速隔离带：本体正常光照 + 只有金色小灯像素的自发光层
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
            if (!shadow) emissiveLampModel(id).renderEmissiveOverlay(pose, buf, 1.0f, mat -> LAMP_E);
        } else if (db.isChevron()) {
            // 诱导标：原本体（原牌面颜色）+ 正面叠一层透明反光膜（film 材质，带法线/PBR）
            m.renderTranslucentOverlay(pose, buf, 1.0f, light,
                    mat -> "film".equals(mat) ? FILM_OVERLAY : tex(id),
                    mat -> "film".equals(mat), seed);
        } else {
            m.render(pose, buf, 1.0f, light, mat -> "arrow".equals(mat) ? arrowTex(id) : tex(id));
        }
        pose.popPose();
    }

    private static final float[] BOX_CORNERS = new float[24];
    private static final float[] BOX_NORMALS = new float[18];

    /** shadow pass 用的简化影子：模型包围盒的 6 个面（每面 4 顶点，法线轴向） */
    private static void drawShadowBox(PoseStack.Pose p, VertexConsumer vc, float[] b, int light) {
        float x0 = b[0], y0 = b[1], z0 = b[2], x1 = b[3], y1 = b[4], z1 = b[5];
        org.joml.Matrix4f m = p.pose();
        float[] c = BOX_CORNERS;
        int k = 0;
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? x0 : x1;
            float y = (i & 2) == 0 ? y0 : y1;
            float z = (i & 4) == 0 ? z0 : z1;
            c[k++] = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
            c[k++] = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
            c[k++] = m.m02() * x + m.m12() * y + m.m22() * z + m.m32();
        }
        org.joml.Matrix3f n = p.normal();
        float[] ns = BOX_NORMALS;
        ns[0] = n.m02(); ns[1] = n.m12(); ns[2] = n.m22();
        ns[3] = -n.m02(); ns[4] = -n.m12(); ns[5] = -n.m22();
        ns[6] = n.m00(); ns[7] = n.m10(); ns[8] = n.m20();
        ns[9] = -n.m00(); ns[10] = -n.m10(); ns[11] = -n.m20();
        ns[12] = n.m01(); ns[13] = n.m11(); ns[14] = n.m21();
        ns[15] = -n.m01(); ns[16] = -n.m11(); ns[17] = -n.m21();
        quad(c, vc, 4, 5, 7, 6, ns, 0, light);
        quad(c, vc, 1, 0, 2, 3, ns, 3, light);
        quad(c, vc, 0, 4, 6, 2, ns, 6, light);
        quad(c, vc, 5, 1, 3, 7, ns, 9, light);
        quad(c, vc, 6, 7, 3, 2, ns, 12, light);
        quad(c, vc, 0, 1, 5, 4, ns, 15, light);
    }

    private static void quad(float[] c, VertexConsumer vc, int a, int b, int d, int e,
                             float[] ns, int no, int light) {
        float nx = ns[no], ny = ns[no + 1], nz = ns[no + 2];
        svtx(vc, c[a * 3], c[a * 3 + 1], c[a * 3 + 2], 0f, 0f, nx, ny, nz, light);
        svtx(vc, c[b * 3], c[b * 3 + 1], c[b * 3 + 2], 1f, 0f, nx, ny, nz, light);
        svtx(vc, c[d * 3], c[d * 3 + 1], c[d * 3 + 2], 1f, 1f, nx, ny, nz, light);
        svtx(vc, c[e * 3], c[e * 3 + 1], c[e * 3 + 2], 0f, 1f, nx, ny, nz, light);
    }

    private static void svtx(VertexConsumer vc, float x, float y, float z,
                             float u, float v, float nx, float ny, float nz, int light) {
        vc.vertex(x, y, z).color(1f, 1f, 1f, 1f).uv(u, v)
                .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .uv2(light).normal(nx, ny, nz).endVertex();
    }
}
