package com.hzy.lupai.client;

import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.block.RoadSignLayout;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
  * 牌面背后的横杆（从完整 ylupai2.obj 拆出来的 32 个横杆/夹具面片，单独成 ylupai2_bars.obj）：
  * 渲染时按当前槽所选标志轮廓在该高度的宽度同步缩短（x 向中心收），三角/倒三角等窄形状后面不再凸出一根；
  * 贴图用原模型贴图 ylupai2.png，RenderType 与其它渲染器一致用 entityCutoutNoCull。
 */
public final class RoadSignBars {
    private static final class Face {
        final float[] x = new float[4], y = new float[4], z = new float[4];
        final float[] u = new float[4], v = new float[4];
        final float[] nx = new float[4], ny = new float[4], nz = new float[4];
    }

    private static final ResourceLocation TEX = new ResourceLocation("lupai", "textures/sign/ylupai2.png");
    private record Clip(int slot, int shape, int icon) {}
    private record Clipped(Face face, float[] xs) {}
    private static final java.util.Map<Clip, List<Clipped>> CLIPS = new java.util.HashMap<>();
    private static final float BAR_FRONT_Z = 0.059375f;
    private static final float BAR_TO_PLATE_SHIFT = RoadSignRenderer.PLATE_BACK_LOCAL_Z - BAR_FRONT_Z;
    private static List<Face> FACES;
    private static boolean tried;

    private RoadSignBars() {
    }

    private static void ensure() {
        if (tried) return;
        tried = true;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                RoadSignBars.class.getResourceAsStream("/assets/lupai/models/road_sign/ylupai2_bars.obj"), StandardCharsets.UTF_8))) {
            List<float[]> vs = new ArrayList<>(), vts = new ArrayList<>(), vns = new ArrayList<>();
            List<Face> faces = new ArrayList<>();
            String line;
            while ((line = br.readLine()) != null) {
                String[] a = line.trim().split("\\s+");
                if (a.length == 0) continue;
                try {
                    if (a[0].equals("v") && a.length >= 4) {
                        vs.add(new float[]{Float.parseFloat(a[1]), Float.parseFloat(a[2]), Float.parseFloat(a[3])});
                    } else if (a[0].equals("vt") && a.length >= 3) {
                        vts.add(new float[]{Float.parseFloat(a[1]), Float.parseFloat(a[2])});
                    } else if (a[0].equals("vn") && a.length >= 4) {
                        vns.add(new float[]{Float.parseFloat(a[1]), Float.parseFloat(a[2]), Float.parseFloat(a[3])});
                    } else if (a[0].equals("f") && a.length >= 4) {
                        Face f = new Face();
                        int cnt = Math.min(4, a.length - 1);
                        for (int i = 0; i < 4; i++) {
                            String[] p = a[1 + Math.min(i, cnt - 1)].split("/");
                            float[] pv = vs.get(Integer.parseInt(p[0]) - 1);
                            f.x[i] = pv[0]; f.y[i] = pv[1]; f.z[i] = pv[2];
                            if (p.length > 1 && !p[1].isEmpty()) {
                                float[] t = vts.get(Integer.parseInt(p[1]) - 1);
                                f.u[i] = t[0]; f.v[i] = t[1];
                            }
                            if (p.length > 2 && !p[2].isEmpty()) {
                                float[] n = vns.get(Integer.parseInt(p[2]) - 1);
                                f.nx[i] = n[0]; f.ny[i] = n[1]; f.nz[i] = n[2];
                            } else {
                                f.nx[i] = 0; f.ny[i] = 0; f.nz[i] = 1;
                            }
                        }
                        faces.add(f);
                    }
                } catch (Throwable ignored) {
                }
            }
            FACES = faces;
        } catch (Throwable t) {
            FACES = null;
        }
    }

    /** 在 renderModel 里调用（pose 已是模型局部坐标）；牌位关闭时对应横杆也不画 */
    public static void render(PoseStack pose, MultiBufferSource buf, int light, RoadSignBlockEntity be) {
        ensure();
        if (FACES == null || FACES.isEmpty()) return;
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(TEX));
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        for (int slot = 0; slot < 2; slot++) {
            if (!be.isEnabled(slot)) continue;
            int shape = be.getShape(slot), icon = be.getIcon(slot);
            if (icon < 0) icon = SignFlagLibrary.firstOfShape(shape);
            boolean rect = shape == RoadSignLayout.RECT_SHAPE;
            float rectHalf = Math.max(0.18f, be.getRectW(slot) * 0.5f - 0.08f);
            for (Clipped part : CLIPS.computeIfAbsent(new Clip(slot, shape, icon), RoadSignBars::clip)) {
                Face f = part.face;
                float[] xs = part.xs;
                for (int i = 0; i < 4; i++) {
                    float z = f.z[i];
                    if (z > 0f) z += BAR_TO_PLATE_SHIFT;
                    float x = xs[i];
                    if (rect) {
                        // 矩形牌后横支撑按实际牌宽展开，不沿用旧固定轮廓宽度。
                        final float origCenter = -0.0155f, origHalf = 0.4065f;
                        x = Math.max(-rectHalf, Math.min(rectHalf, (f.x[i] - origCenter) / origHalf * rectHalf));
                    }
                    vc.vertex(m, x, f.y[i], z).color(255, 255, 255, 255)
                            .uv(f.u[i], f.v[i]).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(light)
                            .normal(nm, f.nx[i], f.ny[i], f.nz[i]).endVertex();
                }
            }
        }
    }

    private static List<Clipped> clip(Clip key) {
        List<Clipped> result = new ArrayList<>();
        int slot = key.slot, shape = key.shape, icon = key.icon;
        for (Face f : FACES) {
            float yc = (f.y[0]+f.y[1]+f.y[2]+f.y[3])*.25f;
            if (slot != (yc >= 2.34f ? 0 : 1)) continue;
            float cy = slot == 0 ? (RoadSignRenderer.TOP_Y0 + RoadSignRenderer.TOP_Y1) * 0.5f
                    : (RoadSignRenderer.BOT_Y0 + RoadSignRenderer.BOT_Y1) * 0.5f;
            // 逐顶点按轮廓在该高度的半宽裁剪：超出标志轮廓的部分直接删掉，不残留任何贴图片
            float[] xs = new float[4];
            float minx = Float.MAX_VALUE, maxx = -Float.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                float yn = (f.y[i] - cy) / 1.125f;
                float hw = Math.max(0f, RoadSignShapes.halfWidthAt(shape, icon, yn) * 1.125f);
                float xx = Math.max(-hw, Math.min(hw, f.x[i]));
                xs[i] = xx;
                minx = Math.min(minx, xx);
                maxx = Math.max(maxx, xx);
            }
            if (maxx - minx < 1e-4f) continue;   // 整面都被裁掉 → 不画
            result.add(new Clipped(f, xs));
        }
        return result;
    }
}
