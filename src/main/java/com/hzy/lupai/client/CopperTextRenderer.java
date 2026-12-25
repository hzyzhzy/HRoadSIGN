package com.hzy.lupai.client;

import com.hzy.lupai.block.CopperTextBlock;
import com.hzy.lupai.block.CopperTextBlockEntity;
import com.hzy.lupai.block.CopperTextConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** 铜字近景：正反双面动态铜质贴图，视角高光直接合成在主 albedo 中。 */
public class CopperTextRenderer implements BlockEntityRenderer<CopperTextBlockEntity> {
    /** 贴面内退量，防止与墙面共面以及远距离深度精度不足造成穿模。 */
    public static final float SURFACE_OFFSET = 0.035f;
    public CopperTextRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public int getViewDistance() {
        // 与装饰/标牌近景一致覆盖到 LOD 起点，避免默认 64 格到视距之间出现无人绘制的空档。
        return (int) Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0);
    }

    @Override
    public void render(CopperTextBlockEntity be, float partial, PoseStack pose, MultiBufferSource buf,
                       int light, int overlay) {
        DecorLodIndex.rememberCopper(be);
        NearLodTracker.mark(NearLodTracker.Kind.DECOR, be.getBlockPos());
        CopperTextConfig cfg = be.config();
        CopperTextTextures.Tex tex = CopperTextTextures.ensure(cfg);
        Direction facing = be.getBlockState().hasProperty(CopperTextBlock.FACING)
                ? be.getBlockState().getValue(CopperTextBlock.FACING) : Direction.NORTH;
        int rot = be.getBlockState().hasProperty(CopperTextBlock.ROT)
                ? be.getBlockState().getValue(CopperTextBlock.ROT) : 0;
        float halfW = tex.layout().widthBlocks() * .5f, halfH = tex.layout().heightBlocks() * .5f;
        float halfD = Math.max(.025f, .025f + cfg.thickness() * .012f);
        pose.pushPose();
        pose.translate(.5f, .5f, .5f);
        Matrix4f basis = orientation(facing, rot);
        pose.mulPoseMatrix(basis);
        Matrix4f m = pose.last().pose();

        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 center = Vec3.atCenterOf(be.getBlockPos());
        float zFront = -.5f + SURFACE_OFFSET;
        float zBack = zFront - Math.min(.022f, halfD * .35f);
        Vector3f delta = new Vector3f((float) (cam.x - center.x), (float) (cam.y - center.y), (float) (cam.z - center.z));
        new org.joml.Matrix3f(basis).transformTranspose(delta);
        boolean viewingFront = delta.z >= (zFront + zBack) * .5f;
        float faceZ = viewingFront ? zFront : zBack;
        var loc = CopperTextTextures.applyView(cfg, tex, be.getBlockPos(), delta.x, delta.y, delta.z - faceZ, viewingFront);

        VertexConsumer vc = buf.getBuffer(RenderType.entityCutout(loc));
        int layers = Math.max(1, Math.min(4, Math.round(cfg.thickness() * .35f) + 1));
        // mulPoseMatrix 只更新位置矩阵，法线需另乘方块朝向。
        Vector3f normal = pose.last().normal().transform(new Vector3f(facing.getStepX(), facing.getStepY(), facing.getStepZ())).normalize();
        float fnx = normal.x, fny = normal.y, fnz = normal.z;
        if (TrafficLightRenderer.shadowPassNow()) {
            // 大面片在 shadow pass 的阴影坐标插值会畸变自阴影；用一张零厚度细分片替代前后多层。
            float midZ = (zFront + zBack) * .5f;
            shadowSheet(vc, m, -halfW, halfW, -halfH, halfH, midZ, light, fnx, fny, fnz);
            pose.popPose();
            return;
        }
        for (int i = 0; i < layers; i++) {
            float fz = zFront - i * Math.min(.025f, halfD * .25f);
            face(vc, m, -halfW, halfW, -halfH, halfH, fz, true, light, fnx, fny, fnz);
            face(vc, m, -halfW, halfW, -halfH, halfH, zBack, false, light, -fnx, -fny, -fnz);
        }
        boolean night = isNight(be);
        if (cfg.glow() && night) {
            // 发光层与主层共用同一张已含高光的贴图，方向与白天一致；只在镜头侧叠一层防重影。
            VertexConsumer glow = buf.getBuffer(RenderType.entityTranslucentEmissive(loc));
            if (viewingFront) face(glow, m, -halfW, halfW, -halfH, halfH, zFront + .001f, true, LightTexture.FULL_BRIGHT, fnx, fny, fnz);
            else face(glow, m, -halfW, halfW, -halfH, halfH, zBack - .001f, false, LightTexture.FULL_BRIGHT, -fnx, -fny, -fnz);
        }
        pose.popPose();
    }

    /** 本地 +Z 指向所贴面朝外法线，+Y 为文字上方，+X 为视觉右方。 */
    private static Matrix4f orientation(Direction facing, int rot) {
        Vector3f z = new Vector3f(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        Vector3f y;
        if (facing.getAxis().isHorizontal()) {
            y = new Vector3f(0, 1, 0);
        } else {
            y = switch (rot & 3) {
                case 0 -> new Vector3f(0, 0, 1);
                case 1 -> new Vector3f(-1, 0, 0);
                case 2 -> new Vector3f(0, 0, -1);
                default -> new Vector3f(1, 0, 0);
            };
        }
        Vector3f x = new Vector3f(y).cross(z).normalize();
        y = new Vector3f(z).cross(x).normalize();
        return new Matrix4f().identity()
                .m00(x.x).m01(x.y).m02(x.z)
                .m10(y.x).m11(y.y).m12(y.z)
                .m20(z.x).m21(z.y).m22(z.z);
    }

    private static boolean isNight(CopperTextBlockEntity be) {
        if (be.getLevel() == null) return false;
        long t = Math.floorMod(be.getLevel().getDayTime(), 24000L);
        return t >= 13000L && t <= 23000L;
    }

    private static void face(VertexConsumer vc, Matrix4f m, float x0, float x1, float y0, float y1,
                             float z, boolean front, int light, float nx, float ny, float nz) {
        faceAlpha(vc, m, x0, x1, y0, y1, z, front, light, 255, nx, ny, nz);
    }

    private static void faceAlpha(VertexConsumer vc, Matrix4f m, float x0, float x1, float y0, float y1,
                                  float z, boolean front, int light, int alpha, float nx, float ny, float nz) {
        // 不能用 0：overlay 第 0 行是原版受伤红(0xB20000FF, alpha≈0.70)，会把所有颜色整体染红。
        if (front) {
            vc.vertex(m, x0, y0, z).color(255,255,255,alpha).uv(0,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
            vc.vertex(m, x1, y0, z).color(255,255,255,alpha).uv(1,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
            vc.vertex(m, x1, y1, z).color(255,255,255,alpha).uv(1,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
            vc.vertex(m, x0, y1, z).color(255,255,255,alpha).uv(0,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
        } else {
            vc.vertex(m, x1, y0, z).color(255,255,255,alpha).uv(0,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
            vc.vertex(m, x0, y0, z).color(255,255,255,alpha).uv(1,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
            vc.vertex(m, x0, y1, z).color(255,255,255,alpha).uv(1,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
            vc.vertex(m, x1, y1, z).color(255,255,255,alpha).uv(0,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
        }
    }

    private static void shadowSheet(VertexConsumer vc, Matrix4f m, float x0, float x1, float y0, float y1,
                                    float z, int light, float nx, float ny, float nz) {
        int sx = 16, sy = 8;
        for (int j = 0; j < sy; j++) {
            float ya = y0 + (y1 - y0) * j / sy, yb = y0 + (y1 - y0) * (j + 1) / sy;
            float va = 1f - (float) j / sy, vb = 1f - (float) (j + 1) / sy;
            for (int i = 0; i < sx; i++) {
                float xa = x0 + (x1 - x0) * i / sx, xb = x0 + (x1 - x0) * (i + 1) / sx;
                float ua = (float) i / sx, ub = (float) (i + 1) / sx;
                vc.vertex(m, xa, ya, z).color(255,255,255,255).uv(ua, va).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
                vc.vertex(m, xb, ya, z).color(255,255,255,255).uv(ub, va).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
                vc.vertex(m, xb, yb, z).color(255,255,255,255).uv(ub, vb).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
                vc.vertex(m, xa, yb, z).color(255,255,255,255).uv(ua, vb).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(nx,ny,nz).endVertex();
                // 阴影背面也按正面字序采样，避免太阳从背面照时影子文字左右颠倒。
                vc.vertex(m, xb, ya, z).color(255,255,255,255).uv(ub, va).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(-nx,-ny,-nz).endVertex();
                vc.vertex(m, xa, ya, z).color(255,255,255,255).uv(ua, va).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(-nx,-ny,-nz).endVertex();
                vc.vertex(m, xa, yb, z).color(255,255,255,255).uv(ua, vb).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(-nx,-ny,-nz).endVertex();
                vc.vertex(m, xb, yb, z).color(255,255,255,255).uv(ub, vb).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(-nx,-ny,-nz).endVertex();
            }
        }
    }
}
