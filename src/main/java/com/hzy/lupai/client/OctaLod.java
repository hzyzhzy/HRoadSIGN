package com.hzy.lupai.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 八面体 LOD impostor（octahedral impostor）。
 * 贴图 atlas：4 列 × 2 行共 8 个「视角格」，格序 idx=(sx>0?1:0)|(sy>0?2:0)|(sz>0?4:0)，
 * 每格 = 该对角方向对模型做的正交投影（透明底），出图见 tools/bake_lod_impostor.py。
 * 渲染：每帧按「相机相对物体中心的方向」所在卦限选一个视角格，所有面统一采这格；
 * 只画外法线朝向相机的 4 个三角面；面内点 P 沿视线 -n 投到包围球面（R=sqrt(hx²+hy²+hz²)）得 q，
 * UV = 0.5±dot(q,u/v)/(2R)。视平面基：up=(0,1,0)（|n.y|>0.99 取 (0,0,1)）；u=normalize(cross(up,n))；v=cross(n,u)。
 * 面顶点绕序保证外法线 CCW；法线取面法线，避免 Oculus 把背面翻法线变暗。
 */
public final class OctaLod {
    private OctaLod() {}

    private static final float INVSQRT3 = 1f / (float) Math.sqrt(3.0);

    /** 世界相机位置 → 实例局部（与调用方 pose 的 translate(bx+0.5,by,bz+0.5)·rotY(180°-facing·90°) 对应）。 */
    public static Vector3f toLocal(double camX, double camY, double camZ, int bx, int by, int bz, int facing) {
        return new Vector3f((float) (camX - (bx + 0.5)), (float) (camY - by), (float) (camZ - (bz + 0.5)))
                .rotateY((float) Math.toRadians(-(180f - facing * 90f)));
    }

    /** 不发光层：cutout 材质 + 传入的位置光照。 */
    public static void drawBase(MultiBufferSource.BufferSource buf, PoseStack pose, ResourceLocation tex,
                                float cx, float cy, float hx, float hy, float hz, int light, Vector3f camLocal) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(tex));
        emitFaces(vc, pose, cx, cy, hx, hy, hz, 255, 255, 255, 255, light, camLocal);
    }

    /** 发光层：自发光材质 + 满亮 lightmap + 顶点色（红绿灯相位色 / 暖白）。 */
    public static void drawEmit(MultiBufferSource.BufferSource buf, PoseStack pose, ResourceLocation tex,
                                float cx, float cy, float hx, float hy, float hz, int r, int g, int b, Vector3f camLocal) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucentEmissive(tex));
        emitFaces(vc, pose, cx, cy, hx, hy, hz, r, g, b, 255, LightTexture.FULL_BRIGHT, camLocal);
    }

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }

    private static void emitFaces(VertexConsumer vc, PoseStack pose, float cx, float cy,
                                  float hx, float hy, float hz, int r, int g, int b, int a, int light, Vector3f camLocal) {
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        float R = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (R <= 1e-4f) return;
        float inv2R = 1f / (2f * R);

        // 相机相对八面体中心的方向 → 选视角格（卦限）
        float dirx = camLocal.x - cx, diry = camLocal.y - cy, dirz = camLocal.z;
        if (dirx * dirx + diry * diry + dirz * dirz < 1e-6f) { dirx = 0f; diry = 0f; dirz = 1f; }
        int vx = dirx >= 0f ? 1 : -1, vy = diry >= 0f ? 1 : -1, vz = dirz >= 0f ? 1 : -1;
        int viewIdx = (vx > 0 ? 1 : 0) | (vy > 0 ? 2 : 0) | (vz > 0 ? 4 : 0);
        int col = viewIdx % 4, row = viewIdx / 4;

        // 视角格方向的视平面基
        float nx = vx * INVSQRT3, ny = vy * INVSQRT3, nz = vz * INVSQRT3;
        float upx = 0f, upy = 1f, upz = 0f;
        if (Math.abs(ny) > 0.99f) { upx = 0f; upy = 0f; upz = 1f; }
        float ux = upy * nz - upz * ny;
        float uy = upz * nx - upx * nz;
        float uz = upx * ny - upy * nx;
        float ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (ul < 1e-6f) return;
        ux /= ul; uy /= ul; uz /= ul;
        float wx = ny * uz - nz * uy;
        float wy = nz * ux - nx * uz;
        float wz = nx * uy - ny * ux;

        for (int idx = 0; idx < 8; idx++) {
            int sx = (idx & 1) != 0 ? 1 : -1;
            int sy = (idx & 2) != 0 ? 1 : -1;
            int sz = (idx & 4) != 0 ? 1 : -1;
            float fnx = sx * INVSQRT3, fny = sy * INVSQRT3, fnz = sz * INVSQRT3;
            // 只画外法线朝向相机的面
            if (fnx * dirx + fny * diry + fnz * dirz <= 0f) continue;

            float[] p0 = {sx * hx, 0f, 0f};
            float[] p1 = {0f, sy * hy, 0f};
            float[] p2 = {0f, 0f, sz * hz};
            int i1 = 1, i2 = 2;
            if (sx * sy * sz < 0) { i1 = 2; i2 = 1; }
            for (int k = 0; k < 3; k++) {
                float[] p = k == 0 ? p0 : (k == 1 ? (i1 == 1 ? p1 : p2) : (i2 == 2 ? p2 : p1));
                float dx = p[0], dy = p[1], dz = p[2];
                // 视差校正：沿视线 -n 投到包围球面
                float pdn = dx * nx + dy * ny + dz * nz;
                float p2n = dx * dx + dy * dy + dz * dz;
                float disc = R * R - p2n + pdn * pdn;
                if (disc < 0f) disc = 0f;
                float s = pdn + (float) Math.sqrt(disc);
                float qx = dx - s * nx, qy = dy - s * ny, qz = dz - s * nz;
                float uu = 0.5f + (qx * ux + qy * uy + qz * uz) * inv2R;
                float vv = 0.5f - (qx * wx + qy * wy + qz * wz) * inv2R;
                float tu = (col + clamp01(uu)) * 0.25f;
                float tv = (row + clamp01(vv)) * 0.5f;
                vc.vertex(m, cx + dx, cy + dy, dz)
                        .color(r, g, b, a)
                        .uv(tu, tv)
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(nm, fnx, fny, fnz)
                        .endVertex();
            }
        }
    }
}
