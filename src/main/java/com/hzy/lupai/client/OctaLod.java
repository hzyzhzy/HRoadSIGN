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
 * 八面体 LOD impostor：8 个三角面对应 8 个对角方向 (±1,±1,±1)/√3，每面直接贴该方向的正交投影整格透明图。
 * atlas 4 列 × 2 行（格序 idx=(sx>0?1:0)|(sy>0?2:0)|(sz>0?4:0)）；三角面三顶点(k=0,1,2) 在格内 UV 固定为
 * (0,1),(1,1),(0.5,0) → 整格投影图铺进三角面，透明底由 alpha cutout 裁掉。出图见 tools/bake_lod_impostor.py。
 * 只画外法线朝向相机的 4 个面；顶点绕序按外法线 CCW；法线为面法线（避免 Oculus 光影翻法线变暗）。
 */
public final class OctaLod {
    private OctaLod() {}

    private static final float INVSQRT3 = 1f / (float) Math.sqrt(3.0);

    /** 世界相机位置 → 实例局部（对应 pose 的 translate(bx+0.5,by,bz+0.5)·rotY(180°-facing·90°)）。 */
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

    private static void emitFaces(VertexConsumer vc, PoseStack pose, float cx, float cy,
                                  float hx, float hy, float hz, int r, int g, int b, int a, int light, Vector3f camLocal) {
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        // 相机相对中心方向（只用于判断哪些面朝向相机）
        float dirx = camLocal.x - cx, diry = camLocal.y - cy, dirz = camLocal.z;
        if (dirx * dirx + diry * diry + dirz * dirz < 1e-6f) { dirx = 0f; diry = 0f; dirz = 1f; }

        // 三角内 UV（k=0,1,2）→ 格内 (0,1),(1,1),(0.5,0)
        float[] ucs = {0f, 1f, 0.5f};
        float[] vcs = {1f, 1f, 0f};

        for (int idx = 0; idx < 8; idx++) {
            int sx = (idx & 1) != 0 ? 1 : -1;
            int sy = (idx & 2) != 0 ? 1 : -1;
            int sz = (idx & 4) != 0 ? 1 : -1;
            float fnx = sx * INVSQRT3, fny = sy * INVSQRT3, fnz = sz * INVSQRT3;
            if (fnx * dirx + fny * diry + fnz * dirz <= 0f) continue;   // 只画外法线朝向相机的面

            float[] p0 = {sx * hx, 0f, 0f};
            float[] p1 = {0f, sy * hy, 0f};
            float[] p2 = {0f, 0f, sz * hz};
            // 顶点绕序：外法线与 (p1-p0)×(p2-p0) 同向需 sx*sy*sz>0；否则交换后两个顶点
            int i1 = 1, i2 = 2;
            if (sx * sy * sz < 0) { i1 = 2; i2 = 1; }
            int col = idx % 4, row = idx / 4;
            for (int k = 0; k < 3; k++) {
                float[] p = k == 0 ? p0 : (k == 1 ? (i1 == 1 ? p1 : p2) : (i2 == 2 ? p2 : p1));
                float dx = p[0], dy = p[1], dz = p[2];
                float tu = (col + ucs[k]) * 0.25f;
                float tv = (row + vcs[k]) * 0.5f;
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
