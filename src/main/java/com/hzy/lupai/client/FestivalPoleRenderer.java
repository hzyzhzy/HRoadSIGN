package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.FestivalPoleBlock;
import com.hzy.lupai.block.FestivalPoleBlockEntity;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;

/** 中国结灯杆：完整渲染 bbmodel 逐元素转换出的单一 OBJ 与内嵌图集。 */
public class FestivalPoleRenderer implements BlockEntityRenderer<FestivalPoleBlockEntity> {
    private static final ResourceLocation ATLAS = new ResourceLocation(Lupai.MOD_ID, "textures/decor/festival_pole_bb.png");
    private static final ResourceLocation LUDENG = new ResourceLocation(Lupai.MOD_ID, "textures/decor/lamp_satin.png");
    private static final ResourceLocation METAL = new ResourceLocation(Lupai.MOD_ID, "textures/sign/lamp_aged.png");
    private static ObjModel model;
    private static boolean tried;

    public FestivalPoleRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static void ensure() {
        if (tried) return;
        tried = true;
        try (InputStream in = FestivalPoleRenderer.class.getResourceAsStream(
                "/assets/lupai/models/decor/festival_pole.obj")) {
            if (in != null) model = ObjModel.load(in);
        } catch (Throwable t) {
            Lupai.LOG.warn("中国结灯杆模型载入失败: {}", t.toString());
        }
    }

    @Override
    public boolean shouldRenderOffScreen(FestivalPoleBlockEntity be) {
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
    public void render(FestivalPoleBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buf, int light, int overlay) {
        ensure();
        if (model == null) return;
        NearLodTracker.mark(NearLodTracker.Kind.FESTIVAL, be.getBlockPos());
        DecorLodIndex.rememberFestival(be);
        Direction d = be.getBlockState().getValue(FestivalPoleBlock.FACING);
        renderPole(pose, buf, light, d, true);
    }

    /** 设置界面用静态预览；与近景使用同一模型、图集、满亮层与朝向公式。 */
    public static void renderPreview(PoseStack pose, MultiBufferSource buf, int light, Direction d) {
        ensure();
        if (model == null) return;
        renderPole(pose, buf, light, d, false);
    }

    private static void renderPole(PoseStack pose, MultiBufferSource buf, int light, Direction d, boolean world) {
        int f = switch (d) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180f - f * 90f));
        if (!world || !StaticObjMesh.draw(model, pose, light, false, null, null,
                target -> drawBody(new PoseStack(), target, light))) {
            drawBody(pose, buf, light);
        }
        pose.popPose();
    }

    private static void drawBody(PoseStack pose, MultiBufferSource buf, int light) {
        model.renderWithEmissiveCutout(pose, buf, 1.0f, light,
                mat -> switch (mat == null ? "" : mat) {
                    case "knot" -> ATLAS;
                    case "metal" -> METAL;
                    default -> LUDENG;
                },
                // 路灯灯头（glow）与中国结塑料灯箱（knot）独立满亮，其余正常受光。
                mat -> "knot".equals(mat) || (mat != null && mat.startsWith("glow")));
    }
}
