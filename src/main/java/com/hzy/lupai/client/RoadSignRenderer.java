package com.hzy.lupai.client;

import com.hzy.lupai.block.RoadSignBlock;
import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.InputStream;

/**
 * 道路标牌方块渲染：
 *  - 骨架：ylupai2_skeleton.obj（原 ylupai2.obj 剔除上下两块牌位前片后的底座/立杆/夹具）；
 *  - 上下槽各自独立：显示开关关 → 该槽什么都不画；
 *  - 显示开：先铺一块米白牌板（遮住牌位底），再放 Ocelotsign 的形状模型（圆牌/警告三角/让行倒三角/停车八角/矩形，见 OcelotPlateModels），
 *    最后把所选图案图标贴在牌面前。
 */
public class RoadSignRenderer implements BlockEntityRenderer<RoadSignBlockEntity> {
    private static final ResourceLocation SKEL_TEX = new ResourceLocation("lupai", "textures/sign/ylupai2.png");
    private static final ResourceLocation MASK_TEX = new ResourceLocation("lupai", "textures/sign/ocelot/plate_mask.png");
    private static ObjModel MODEL;
    private static boolean tried;

    /** 牌位几何（原 obj 牌板范围，单位=格）：宽 18/16=1.125，上下两槽 y 区间如下 */
    public static final float PLATE_HALF_W = 0.5625f;
    public static final float TOP_Y0 = 2.375f, TOP_Y1 = 3.5f;
    public static final float BOT_Y0 = 1.1875f, BOT_Y1 = 2.3125f;
    public static final float PLATE_Z = 0.0860f;
    /** Ocelot 形状模型 0..16 → 1.125 格 */
    public static final float OCELOT_SCALE = 1.125f / 16f;

    private static final String[] COLOR_KEYS = {"blue", "yellow", "red", "white", "green"};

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
        ensure();
        if (MODEL != null) {
            VertexConsumer vc = buf.getBuffer(RenderType.entityCutout(SKEL_TEX));
            MODEL.feedWorldFiltered(vc, pose.last().pose(), light, 1f, 1f, 1f, 1f, null);
        }
        Matrix4f mat = pose.last().pose();
        for (int slot = 0; slot < 2; slot++) {
            if (!be.isEnabled(slot)) continue;   // 关闭：不显示这一槽的牌
            float y0 = slot == 0 ? TOP_Y0 : BOT_Y0;
            float y1 = slot == 0 ? TOP_Y1 : BOT_Y1;
            float cy = (y0 + y1) / 2f;

            // 1) 牌板底（米白），整块不透明
            VertexConsumer mv = buf.getBuffer(RenderType.entityCutout(MASK_TEX));
            quad(mv, mat, -PLATE_HALF_W, PLATE_HALF_W, y0, y1, PLATE_Z, light);

            // 2) 替换上 Ocelotsign 的形状模型（圆牌按颜色换模型；三角/倒三角/八角固定模型；矩形用蓝 middle）
            String key = modelKey(be.getShape(slot), be.getColor(slot));
            if (key != null) {
                OcelotPlateModels.render(pose, buf, light, key, 0f, cy, PLATE_Z, OCELOT_SCALE);
            }

            // 3) 图案（图标库图标，透明底，居中在牌面前）
            int icon = be.getIcon(slot);
            if (icon >= 0) {
                ResourceLocation itex = RoadSignTextures.getIcon(icon);
                if (itex != null) {
                    float hw = PLATE_HALF_W * 0.70f;
                    VertexConsumer iv = buf.getBuffer(RenderType.entityCutoutNoCull(itex));
                    quad(iv, mat, -hw, hw, cy - hw, cy + hw, PLATE_Z + OCELOT_SCALE * 1.05f, light);
                }
            }
        }
    }

    private static String modelKey(int shape, int color) {
        int c = Math.max(0, Math.min(COLOR_KEYS.length - 1, color));
        return switch (shape) {
            case 0 -> COLOR_KEYS[c] + "_round";   // 圆形
            case 1 -> "warning";                  // 警告三角
            case 2 -> "yield";                    // 让行倒三角
            case 3 -> "stop";                     // 停车八角
            case 4 -> "rect";                     // 矩形
            default -> null;
        };
    }

    /** +Z 朝向的牌面四边形：UV v=0 在顶部 */
    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float x1, float y0, float y1, float z, int light) {
        Matrix3f nm = new Matrix3f(m);
        vc.vertex(m, x0, y0, z).color(255, 255, 255, 255).uv(0f, 1f).overlayCoords(0).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
        vc.vertex(m, x1, y0, z).color(255, 255, 255, 255).uv(1f, 1f).overlayCoords(0).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
        vc.vertex(m, x1, y1, z).color(255, 255, 255, 255).uv(1f, 0f).overlayCoords(0).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
        vc.vertex(m, x0, y1, z).color(255, 255, 255, 255).uv(0f, 0f).overlayCoords(0).uv2(light).normal(nm, 0f, 0f, 1f).endVertex();
    }
}
