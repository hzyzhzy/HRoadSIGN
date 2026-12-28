package com.hzy.lupai.client;

import com.hzy.lupai.block.WarningSignBlock;
import com.hzy.lupai.block.WarningSignBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
  * 施工警示立牌渲染器。
  * <p>
  * 几何全部来自 WarningSignModel.ELEMS —— 那张表是从用户的 bbmodel 原样导出的，
  * 这里不许再手写尺寸。之前反复出问题（字反、穿模、斜杆变水平、背对玩家），
  * 根因都是手算几何/UV 搞错；改成遍历 bbmodel 数据表之后就没有这些推导了。
 */
public class WarningSignRenderer implements BlockEntityRenderer<WarningSignBlockEntity> {

    private static final ResourceLocation TEX =
            new ResourceLocation("lupai", "textures/sign/warning_sign.png");
    private static final ResourceLocation METAL =
            new ResourceLocation("lupai", "textures/sign/metal.png");

    /** bbmodel 单位 → 格 */
    private static final float U = 1f / 16f;

    public WarningSignRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public void render(WarningSignBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buf, int packedLight, int packedOverlay) {
        Direction dir = be.getBlockState().getValue(WarningSignBlock.FACING);

        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180f - dir.toYRot()));

        ResourceLocation faceTex = PlateFinish.face(be, 0, TEX);
        for (int layer = 0; layer <= 1; layer++) {
            VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(layer == 0 ? faceTex : METAL));
            renderLayer(layer, vc, pose, packedLight, packedOverlay);
        }
        pose.popPose();
    }

    private static void renderLayer(int layer, VertexConsumer vc, PoseStack pose, int packedLight, int packedOverlay) {
        for (float[] e : WarningSignModel.ELEMS) {
            int mask = (int) e[10];
            if (mask == 0 || (int) e[11] != layer) continue;
            float rotX = e[6];
            if (rotX != 0f) {
                pose.pushPose();
                float ox = e[7] * U, oy = e[8] * U, oz = e[9] * U;
                pose.translate(ox, oy, oz);
                pose.mulPose(Axis.XP.rotationDegrees(rotX));
                pose.translate(-ox, -oy, -oz);
            }
            Matrix4f m = pose.last().pose();

            float x0 = e[0] * U, y0 = e[1] * U, z0 = e[2] * U;
            float x1 = e[3] * U, y1 = e[4] * U, z1 = e[5] * U;
            float u0 = e[12], v0 = e[13], u1 = e[14], v1 = e[15];

            // 位序：0=down 1=up 2=north 3=south 4=west 5=east
            if ((mask & 1) != 0) face(vc, m, x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1, u0,u1,v0,v1, packedLight, packedOverlay);
            if ((mask & 2) != 0) face(vc, m, x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z0, u0,u1,v0,v1, packedLight, packedOverlay);
            if ((mask & 4) != 0) face(vc, m, x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y1,z0, u0,u1,v0,v1, packedLight, packedOverlay);
            if ((mask & 8) != 0) face(vc, m, x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1, u0,u1,v0,v1, packedLight, packedOverlay);
            if ((mask & 16) != 0) face(vc, m, x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0, u0,u1,v0,v1, packedLight, packedOverlay);
            if ((mask & 32) != 0) face(vc, m, x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y1,z1, u0,u1,v0,v1, packedLight, packedOverlay);

            if (rotX != 0f) pose.popPose();
        }
    }

    /** 一个四边形；uv 已经归一化，顺序是 [u0,v0]~[u1,v1] */
    private static void face(VertexConsumer vc, Matrix4f m,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float u0, float u1, float v0, float v1,
                             int light, int overlay) {
        vtx(vc, m, ax, ay, az, u0, v1, light, overlay);
        vtx(vc, m, bx, by, bz, u1, v1, light, overlay);
        vtx(vc, m, cx, cy, cz, u1, v0, light, overlay);
        vtx(vc, m, dx, dy, dz, u0, v0, light, overlay);
    }

    private static void vtx(VertexConsumer vc, Matrix4f m, float x, float y, float z,
                            float u, float v, int light, int overlay) {
        vc.vertex(m, x, y, z)
                .color(255, 255, 255, 255)
                .uv(u, v)
                .overlayCoords(overlay)
                .uv2(light)
                .normal(0f, 0f, 1f)
                .endVertex();
    }
}
