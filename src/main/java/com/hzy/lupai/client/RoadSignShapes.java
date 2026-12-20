package com.hzy.lupai.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 道路标牌「圆润形状牌体」：形状类别照 Ocelotsign（圆形 / 正三角 / 倒三角 / 八角形），
 * 但几何是我们这边的平滑圆角多边形挤出的薄牌体（正面/背面/侧边，有厚度）。
 * 圆角半径调小以贴合标志图形自身的圆角：正/倒三角 r=0.030、八角 r=0.020。
 * 牌面贴图直接用选中的预制标志图（OcelotSignLibrary，整图铺到形状包围盒）；没有选图案时用空白白底板。
 */
public final class RoadSignShapes {
    private static final int S = 512;
    private static final float THICK = 0.0625f / 4f;   // 厚度 1/64 格（原 1/16 的 1/4）
    private static final Map<Integer, float[][]> OUTLINES = new HashMap<>();
    private static final Map<Integer, ResourceLocation> BLANK = new HashMap<>();

    private RoadSignShapes() {
    }

    private static double[][] tri(double dir) {
        return new double[][]{{0, 0.5 * dir}, {-0.433, -0.25 * dir}, {0.433, -0.25 * dir}};
    }

    private static double[][] octagon() {
        double[][] p = new double[8][2];
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(22.5 + i * 45.0);
            p[i][0] = 0.5 * Math.cos(a);
            p[i][1] = 0.5 * Math.sin(a);
        }
        return p;
    }

    private static float[][] roundCorners(double[][] poly, double r, int seg) {
        int n = poly.length;
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double[] prev = poly[(i + n - 1) % n], p = poly[i], next = poly[(i + 1) % n];
            double ax = p[0] - prev[0], ay = p[1] - prev[1], bx = next[0] - p[0], by = next[1] - p[1];
            double la = Math.hypot(ax, ay), lb = Math.hypot(bx, by);
            if (la < 1e-9 || lb < 1e-9) { out.add(new float[]{(float) p[0], (float) p[1]}); continue; }
            double cut = Math.min(r, Math.min(0.42 * la, 0.42 * lb));
            double sx = p[0] - ax / la * cut, sy = p[1] - ay / la * cut;
            double ex = p[0] + bx / lb * cut, ey = p[1] + by / lb * cut;
            for (int k = 0; k <= seg; k++) {
                double t = (double) k / seg, u = 1 - t;
                out.add(new float[]{(float) (u * u * sx + 2 * u * t * p[0] + t * t * ex),
                        (float) (u * u * sy + 2 * u * t * p[1] + t * t * ey)});
            }
        }
        return out.toArray(new float[0][]);
    }

    public static float[][] outline(int shape) {
        float[][] o = OUTLINES.get(shape);
        if (o != null) return o;
        switch (shape) {
            case 1 -> o = roundCorners(tri(1), 0.030, 5);     // 正三角（尖朝上）
            case 2 -> o = roundCorners(tri(-1), 0.030, 5);    // 倒三角
            case 3 -> o = roundCorners(octagon(), 0.020, 4);  // 八角形
            default -> {                                      // 圆形
                int n = 72;
                o = new float[n][2];
                for (int i = 0; i < n; i++) {
                    double a = Math.PI * 2 * i / n;
                    o[i][0] = (float) (0.5 * Math.cos(a));
                    o[i][1] = (float) (0.5 * Math.sin(a));
                }
            }
        }
        OUTLINES.put(shape, o);
        return o;
    }

    private static Path2D path(float[][] pts, double scale) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < pts.length; i++) {
            double x = (pts[i][0] * scale + 0.5) * S;
            double y = (0.5 - pts[i][1] * scale) * S;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }

    /** 没选图案时的空白牌面：白底 + 深灰细边（同轮廓） */
    private static synchronized ResourceLocation blank(int shape) {
        ResourceLocation rl = BLANK.get(shape);
        if (rl != null) return rl;
        try {
            BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float[][] o = outline(shape);
            g.setColor(new Color(0xFFF2F2EE, true));
            g.fill(path(o, 1.0));
            g.setColor(new Color(0xAA3A3A3A, true));
            g.setStroke(new BasicStroke(8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path(o, 0.98));
            g.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", bo);
            NativeImage ni = NativeImage.read(new ByteArrayInputStream(bo.toByteArray()));
            net.minecraft.client.renderer.texture.DynamicTexture tex = new net.minecraft.client.renderer.texture.DynamicTexture(ni);
            rl = Minecraft.getInstance().getTextureManager().register("roadsign_blank_" + shape, tex);
            BLANK.put(shape, rl);
        } catch (Throwable t) {
            return null;
        }
        return rl;
    }

    private static void vert(VertexConsumer vc, Matrix4f m, Matrix3f nm, float x, float y, float z, float u, float v,
                             float nx, float ny, float nz, int light) {
        vc.vertex(m, x, y, z).color(255, 255, 255, 255).uv(u, v).overlayCoords(0).uv2(light).normal(nm, nx, ny, nz).endVertex();
    }

    /**
     * 在牌位处画圆角形状牌体（正面在 zFront+THICK，背面 zFront）：
     * @param cy   牌位中心 Y（上槽 2.9375 / 下槽 1.75）
     * @param half 牌位半宽 0.5625
     */
    public static void renderPlate(PoseStack pose, MultiBufferSource buf, int light, int shape, int icon,
                                   float cy, float zFront, float half) {
        ResourceLocation rl = icon >= 0 ? OcelotSignLibrary.rl(icon) : null;
        if (rl == null) rl = blank(shape);
        if (rl == null) return;
        float[][] o = outline(shape);
        int n = o.length;
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(rl));
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        float zf = zFront + THICK, zb = zFront;
        float[][] w = new float[n][2];
        float[][] uv = new float[n][2];
        for (int i = 0; i < n; i++) {
            w[i][0] = o[i][0] * 2f * half;
            w[i][1] = cy + o[i][1] * 2f * half;
            uv[i][0] = o[i][0] + 0.5f;
            uv[i][1] = 0.5f - o[i][1];
        }
        // 正面（+Z）
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            vert(vc, m, nm, 0f, cy, zf, 0.5f, 0.5f, 0f, 0f, 1f, light);
            vert(vc, m, nm, w[i][0], w[i][1], zf, uv[i][0], uv[i][1], 0f, 0f, 1f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zf, uv[j][0], uv[j][1], 0f, 0f, 1f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zf, uv[j][0], uv[j][1], 0f, 0f, 1f, light);
        }
        // 背面（-Z）
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            vert(vc, m, nm, 0f, cy, zb, 0.5f, 0.5f, 0f, 0f, -1f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zb, uv[j][0], uv[j][1], 0f, 0f, -1f, light);
            vert(vc, m, nm, w[i][0], w[i][1], zb, uv[i][0], uv[i][1], 0f, 0f, -1f, light);
            vert(vc, m, nm, w[i][0], w[i][1], zb, uv[i][0], uv[i][1], 0f, 0f, -1f, light);
        }
        // 侧边（厚度）
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ex = w[j][0] - w[i][0], ey = w[j][1] - w[i][1];
            float l = (float) Math.hypot(ex, ey);
            if (l < 1e-6f) continue;
            float nx = ey / l, ny = -ex / l;
            float uu = (uv[i][0] + uv[j][0]) / 2f, vv = (uv[i][1] + uv[j][1]) / 2f;
            vert(vc, m, nm, w[i][0], w[i][1], zf, uu, vv, nx, ny, 0f, light);
            vert(vc, m, nm, w[i][0], w[i][1], zb, uu, vv, nx, ny, 0f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zb, uu, vv, nx, ny, 0f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zf, uu, vv, nx, ny, 0f, light);
        }
    }
}
