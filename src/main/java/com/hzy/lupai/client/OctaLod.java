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

/**
 * 八面体 LOD impostor：8 个三角面对应 8 个对角方向 (±1,±1,±1)/√3，每面贴该方向的正交投影低分辨率图。
 * 贴图为 4 列 × 2 行 atlas，格序 idx = (sx>0?1:0)|(sy>0?2:0)|(sz>0?4:0)。
 * 视平面基 / UV 归一化必须与 tools/bake_lod_impostor.py 完全一致：
 *   up=(0,1,0)（|n.y|>0.99 时取 (0,0,1)）；u=normalize(cross(up,n))；v=cross(n,u)；
 *   R=sqrt(hx²+hy²+hz²)；u01=0.5+dot(P-C,u)/(2R)；v01=0.5-dot(P-C,v)/(2R)。
 * 面顶点顺序按外法线逆时针（+Z 面 CCW）；法线为对角面法线，避免 Oculus 光影把背面翻法线变暗。
 */
public final class OctaLod {
    private OctaLod() {}

    private static final float INVSQRT3 = 1f / (float) Math.sqrt(3.0);

    /** 不发光层：普通 cutout 材质 + 传入 light（调用方按方块位置光照取）。 */
    public static void drawBase(MultiBufferSource.BufferSource buf, PoseStack pose, ResourceLocation tex,
                                float cx, float cy, float hx, float hy, float hz, int light) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(tex));
        emitFaces(vc, pose, cx, cy, hx, hy, hz, 255, 255, 255, 255, light);
    }

    /** 发光层：自发光材质 + 满亮 lightmap + 顶点色（红绿灯相位色 / 暖白）。 */
    public static void drawEmit(MultiBufferSource.BufferSource buf, PoseStack pose, ResourceLocation tex,
                                float cx, float cy, float hx, float hy, float hz, int r, int g, int b) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucentEmissive(tex));
        emitFaces(vc, pose, cx, cy, hx, hy, hz, r, g, b, 255, LightTexture.FULL_BRIGHT);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static void emitFaces(VertexConsumer vc, PoseStack pose, float cx, float cy,
                                  float hx, float hy, float hz, int r, int g, int b, int a, int light) {
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        float R = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (R <= 1e-4f) return;
        float inv2R = 1f / (2f * R);

        for (int idx = 0; idx < 8; idx++) {
            int sx = (idx & 1) != 0 ? 1 : -1;
            int sy = (idx & 2) != 0 ? 1 : -1;
            int sz = (idx & 4) != 0 ? 1 : -1;

            // 面法线（八面体对角方向）
            float nx = sx * INVSQRT3, ny = sy * INVSQRT3, nz = sz * INVSQRT3;

            // 视平面基，与烘焙工具同公式
            float upx = 0f, upy = 1f, upz = 0f;
            if (Math.abs(ny) > 0.99f) { upx = 0f; upy = 0f; upz = 1f; }
            float ux = upy * nz - upz * ny;
            float uy = upz * nx - upx * nz;
            float uz = upx * ny - upy * nx;
            float ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
            if (ul < 1e-6f) continue;
            ux /= ul; uy /= ul; uz /= ul;
            float vx = ny * uz - nz * uy;
            float vy = nz * ux - nx * uz;
            float vz = nx * uy - ny * ux;

            // 面三个顶点（相对八面体中心 C 的偏移）
            float[] p0 = {sx * hx, 0f, 0f};   // P±x
            float[] p1 = {0f, sy * hy, 0f};   // P±y
            float[] p2 = {0f, 0f, sz * hz};   // P±z

            // 顶点绕序：外法线与 (p1-p0)×(p2-p0) 同向的条件是 sx*sy*sz>0；否则交换后两个顶点
            int i0 = 0, i1 = 1, i2 = 2;
            if (sx * sy * sz < 0) { i1 = 2; i2 = 1; }

            int col = idx % 4, row = idx / 4;
            for (int k = 0; k < 3; k++) {
                float[] p = k == 0 ? p0 : (k == 1 ? (i1 == 1 ? p1 : p2) : (i2 == 2 ? p2 : p1));
                float dx = p[0], dy = p[1], dz = p[2];
                float uu = 0.5f + (dx * ux + dy * uy + dz * uz) * inv2R;
                float vv = 0.5f - (dx * vx + dy * vy + dz * vz) * inv2R;
                float tu = (col + clamp01(uu)) * 0.25f;
                float tv = (row + clamp01(vv)) * 0.5f;
                vc.vertex(m, cx + dx, cy + dy, dz)
                        .color(r, g, b, a)
                        .uv(tu, tv)
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(nm, nx, ny, nz)
                        .endVertex();
            }
        }
    }
}
