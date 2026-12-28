package com.hzy.lupai.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.LinkedHashMap;

/** 八向投影按零件选格，杆脚和挂点始终在各自的模型坐标上。 */
final class OctaLod {
    static final int POST = 0, RAIL = 1, PANEL = 2, BADGE = 3, CAMERA = 4, ROAD = 5,
            ROUND = 6, SCREEN = 7, VERTICAL = 8, HORIZONTAL = 9, LENS = 10, TRUSS = 11,
            WAVE_DOUBLE = 12, WAVE_TRIPLE = 13, FENCE = 14, MEDIAN_GREEN = 15;
    private static final int WHITE = 0xffffff;
    private final RenderType[] types = new RenderType[4];
    private final RenderType knotType;
    private final LinkedHashMap<RenderType, BufferBuilder> fixed = new LinkedHashMap<>();
    private final LinkedHashMap<String, CitySheet> citySheets = new LinkedHashMap<>();
    private final LinkedHashMap<String, RenderType> copperTypes = new LinkedHashMap<>();
    private final MultiBufferSource.BufferSource buffers;
    private final Vector3f camera = new Vector3f();
    private PoseStack.Pose pose;
    private int view;
    private float sin, cos;
    private int ambientLight = LightTexture.pack(0, 15);
    private boolean brightAll;

    void worldLight(int packed) {
        ambientLight = packed;
    }

    void brightAll(boolean bright) {
        brightAll = bright;
    }

    OctaLod() {
        for (int i = 0; i < 4; i++) {
            boolean emit = i >= 2;
            String name = (i & 1) == 0 ? "big" : "pole";
            var tex = new ResourceLocation("lupai", "textures/lod/lod_" + name + (emit ? "_emit.png" : "_base.png"));
            types[i] = emit ? RenderType.entityTranslucentEmissive(tex) : RenderType.entityCutoutNoCull(tex);
            fixed.put(types[i], new BufferBuilder(4096));
        }
        knotType = RenderType.entityCutoutNoCull(
                new ResourceLocation("lupai", "textures/decor/festival_pole_bb.png"));
        fixed.put(knotType, new BufferBuilder(1024));
        buffers = MultiBufferSource.immediateWithBuffers(fixed, new BufferBuilder(256));
    }

    private record CitySheet(RenderType type, float inset) {}

    private CitySheet citySheet(String id) {
        CitySheet sheet = citySheets.get(id);
        if (sheet != null) return sheet;
        ResourceLocation tex = new ResourceLocation("lupai", "textures/decor/lod_" + id + ".png");
        RenderType type = RenderType.entityCutoutNoCull(tex);
        fixed.put(type, new BufferBuilder(2048));
        // 两栏紧邻，按总宽 512 像素内缩约半像素，避免边缘采样到邻栏。
        sheet = new CitySheet(type, .5f / 512f);
        citySheets.put(id, sheet);
        return sheet;
    }

    /**
     * 城市路灯远景：正面（左栏）与侧面（右栏）是两片随朝向固定的正交竖片，
     * 按相机方位只用较正对视线的一片，既不在侧视时缩成一条线，也不让两片在斜角叠画。
     */
    void cityLamp(String id) {
        CitySheet sheet = citySheet(id);
        VertexConsumer vc = buffers.getBuffer(sheet.type());
        float inset = sheet.inset();
        boolean tall = "lamp_magnolia".equals(id);
        float half = tall ? 5f : 4f;
        float top = tall ? 20f : 16f;
        if (Math.abs(camera.z) >= Math.abs(camera.x)) {
            float nz = camera.z >= 0f ? 1f : -1f;
            cityVertex(vc, -half, 0f, 0f, inset, 1f, 0f, nz);
            cityVertex(vc, half, 0f, 0f, .5f - inset, 1f, 0f, nz);
            cityVertex(vc, half, top, 0f, .5f - inset, 0f, 0f, nz);
            cityVertex(vc, -half, top, 0f, inset, 0f, 0f, nz);
        } else {
            float nx = camera.x >= 0f ? 1f : -1f;
            cityVertex(vc, 0f, 0f, half, .5f + inset, 1f, nx, 0f);
            cityVertex(vc, 0f, 0f, -half, 1f - inset, 1f, nx, 0f);
            cityVertex(vc, 0f, top, -half, 1f - inset, 0f, nx, 0f);
            cityVertex(vc, 0f, top, half, .5f + inset, 0f, nx, 0f);
        }
    }

    /** 铜字远景：平面位置、内退量与近景共用同一公式，正反面按相机侧选正确可读的那面。 */
    void copper(com.hzy.lupai.block.CopperTextConfig cfg) {
        CopperTextTextures.LodTex tex = CopperTextTextures.lod(cfg);
        RenderType type = copperTypes.get(tex.hash());
        if (type == null) {
            type = CopperTextRenderTypes.cutoutNoCull(tex.loc());
            fixed.put(type, new BufferBuilder(1024));
            copperTypes.put(tex.hash(), type);
        }
        VertexConsumer vc = buffers.getBuffer(type);
        float hw = tex.widthBlocks() * .5f, hh = tex.heightBlocks() * .5f;
        float x0 = -hw, x1 = hw, y0 = -hh, y1 = hh;
        float halfDepth = Math.max(.025f, .025f + cfg.thickness() * .012f);
        float zFront = -.5f + CopperTextRenderer.SURFACE_OFFSET;
        float zBack = zFront - Math.min(.06f, Math.max(.03f, halfDepth * .8f));
        boolean front = camera.z >= (zFront + zBack) * .5f;
        float nz = front ? 1f : -1f;
        float z = front ? zFront : zBack;
        int light = cfg.glow() ? LightTexture.FULL_BRIGHT : ambientLight;
        if (front) {
            vc.vertex(pose.pose(), x0, y0, z).color(255,255,255,255).uv(0,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
            vc.vertex(pose.pose(), x1, y0, z).color(255,255,255,255).uv(1,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
            vc.vertex(pose.pose(), x1, y1, z).color(255,255,255,255).uv(1,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
            vc.vertex(pose.pose(), x0, y1, z).color(255,255,255,255).uv(0,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
        } else {
            vc.vertex(pose.pose(), x1, y0, z).color(255,255,255,255).uv(0,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
            vc.vertex(pose.pose(), x0, y0, z).color(255,255,255,255).uv(1,1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
            vc.vertex(pose.pose(), x0, y1, z).color(255,255,255,255).uv(1,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
            vc.vertex(pose.pose(), x1, y1, z).color(255,255,255,255).uv(0,0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),0,0,nz).endVertex();
        }
    }

    /** 铜字按完整方块朝向进入，支持侧/顶/底与 ROT；局部原点在方块中心。 */
    void beginCopper(PoseStack stack, Vec3 eye, double x, double y, double z, net.minecraft.core.Direction facing, int rot) {
        double dx = x + .5 - eye.x, dy = y + .5 - eye.y, dz = z + .5 - eye.z;
        stack.translate(dx, dy, dz);
        stack.mulPoseMatrix(CopperTextRenderer.orientation(facing, rot));
        pose = stack.last();
        camera.set(0f, 0f, (float) ((eye.x - (x + .5)) * facing.getStepX()
                + (eye.y - (y + .5)) * facing.getStepY()
                + (eye.z - (z + .5)) * facing.getStepZ()));
        sin = 0f;
        cos = 1f;
        view = 0;
    }

    private void cityVertex(VertexConsumer vc, float x, float y, float z, float u, float v,
                            float nx, float nz) {
        vc.vertex(pose.pose(), x, y, z)
                .color(255, 255, 255, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(), nx, 0f, nz)
                .endVertex();
    }

    void begin(PoseStack stack, Vec3 eye, SignLodIndex.Entry entry) {
        beginAt(stack, eye, entry.x(), entry.y(), entry.z(), 180f - entry.facing() * 90f);
    }

    void beginAt(PoseStack stack, Vec3 eye, double x, double y, double z, float yaw) {
        double dx = x + .5 - eye.x, dy = y - eye.y, dz = z + .5 - eye.z;
        stack.translate(dx, dy, dz);
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        pose = stack.last();
        camera.set((float) -dx, (float) -dy, (float) -dz).rotateY((float) Math.toRadians(-yaw));
        float inv = 1f / (float) Math.hypot(camera.x, camera.z);
        sin = camera.x * inv;
        cos = camera.z * inv;
        view = (int) Math.round(Math.atan2(sin, cos) * 4 / Math.PI) & 7;
    }

    void finish() {
        buffers.endBatch();
        pose = null;
    }

    void post(float x, float bottom, float top, float width) {
        quad(POST, 0, x, (bottom + top) / 2, 0, cos * width, -sin * width, top - bottom, WHITE, false);
    }

    void rail(float x0, float x1, float y, float height) {
        part(RAIL, (x0+x1)/2, y, 0, Math.abs(x1-x0), height, height);
    }

    void part(int row, float x, float y, float z, float w, float h, float depth) {
        part(row, x, y, z, w, h, depth, WHITE);
    }

    void part(int row, float x, float y, float z, float w, float h, float depth, int rgb) {
        boolean front = camera.z >= z;
        // 正面/背面是固定在模型朝向里的平面，不能再用斜视图二次透视（会在大牌上裁出空洞）。
        quad(row, front ? 0 : 4, x, y, z + (front ? depth : -depth) * .5f, front ? w : -w, 0, h, rgb, false);
        if (depth > 0 && Math.abs(camera.x - x) > w*.5f) {
            boolean right = camera.x > x;
            quad(row, right ? 2 : 6, x + (right ? w : -w) * .5f, y, z, 0, right ? -depth : depth, h, rgb, false);
        }
        // 镂空护栏/防眩板是薄片，不需要顶部纹理；只给灯箱/桁架等实心件保留顶底面。
        if (row < WAVE_DOUBLE && depth > 0 && Math.abs(camera.y-y) > h*.5f) {
            float ny = camera.y > y ? 1 : -1;
            VertexConsumer vc = buffers.getBuffer(types[0]);
            for (int i = 0; i < 4; i++) {
                float k = i == 1 || i == 2 ? .5f : -.5f;
                vc.vertex(pose.pose(), x+k*w, y+ny*h*.5f, z+(i < 2 ? .5f : -.5f)*depth*ny)
                        .color(255, 255, 255, 255).uv(.0625f, .1875f).overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(ambientLight).normal(pose.normal(), 0, ny, 0).endVertex();
            }
        }
    }

    void emit(int row, float x, float y, float z, float w, float h, int color) {
        if (camera.z > z) quad(row, 0, x, y, z, w, 0, h, color, true);
    }

    /** 远景中国结：朝向相机的单个 cutout 贴片（图集左半为 bbmodel 内嵌中国结）。 */
    void knot(float x, float y, float z, float w, float h) {
        VertexConsumer vc = buffers.getBuffer(knotType);
        float hw = w * .5f, hh = h * .5f;
        for (int i = 0; i < 4; i++) {
            boolean right = i == 1 || i == 2;
            float k = right ? hw : -hw;
            vc.vertex(pose.pose(), x + k * cos, y + (i < 2 ? -hh : hh), z - k * sin)
                    .color(255, 255, 255, 255)
                    .uv(right ? .5f : 0f, i < 2 ? 1f : 0f)
                    .overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(LightTexture.FULL_BRIGHT)
                    .normal(pose.normal(), sin, 0, cos).endVertex();
        }
    }

    private void quad(int row, int col, float x, float y, float z, float dx, float dz, float h, int rgb, boolean emit) {
        boolean pole = row >= 8;
        VertexConsumer vc = buffers.getBuffer(types[(pole ? 1 : 0) + (emit ? 2 : 0)]);
        float rows = pole ? 16 : 8;
        int localRow = pole ? row - 8 : row;
        float inset = .5f / 32;
        float u0 = (col + inset) / 8, u1 = (col + 1 - inset) / 8;
        float v0 = (localRow + inset) / rows, v1 = (localRow + 1 - inset) / rows;
        float nx = dx == 0 ? -Math.signum(dz) : dz == 0 ? 0 : sin;
        float nz = dz == 0 ? Math.signum(dx) : dx == 0 ? 0 : cos;
        int light = (emit || brightAll) ? LightTexture.FULL_BRIGHT : ambientLight;
        for (int i = 0; i < 4; i++) {
            boolean right = i == 1 || i == 2;
            float k = right ? .5f : -.5f;
            vc.vertex(pose.pose(), x + k*dx, y + (i < 2 ? -.5f : .5f)*h, z + k*dz)
                    .color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, 255)
                    .uv(right ? u1 : u0, i < 2 ? v1 : v0).overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(light).normal(pose.normal(), nx, 0, nz).endVertex();
        }
    }
}
