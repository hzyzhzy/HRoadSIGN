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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.InputStream;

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

    /** 牌位几何（原 obj 牌板范围，单位=格）：宽 18/16=1.125，上下两槽 y 区间如下 */
    public static final float PLATE_HALF_W = 0.5625f;
    public static final float TOP_Y0 = 2.375f, TOP_Y1 = 3.5f;
    public static final float BOT_Y0 = 1.1875f, BOT_Y1 = 2.3125f;
    public static final float PLATE_Z = 0.0860f;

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

    /** 模型高约 3.5 格：默认按 1×1×1 方块包围盒做视锥剔除，玩家抬头看牌时方块本体不在视锥 → 整个牌子被剔除消失。与路牌一致：关掉视锥剔除（模型仅几千顶点，代价很小） */
    @Override
    public boolean shouldRenderOffScreen(RoadSignBlockEntity be) {
        return true;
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
            RoadSignShapes.renderPlate(pose, buf, light, shape, icon, cy, PLATE_Z + 0.0005f, PLATE_HALF_W);
        }
        // 牌面背后的横杆：单独模型，按所选标志在该高度的宽度同步缩短
        RoadSignBars.render(pose, buf, light, be);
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
