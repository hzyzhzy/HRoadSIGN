package com.hzy.lupai.client;

import com.hzy.lupai.block.RoadSignBlockEntity;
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
 * 道路标牌「圆润形状牌体」：形状参照 Ocelotsign（圆牌 / 警告三角 / 让行倒三角 / 停车八角 / 矩形），
 * 但改成我们这边的平滑模型——每个形状是「圆角多边形轮廓」挤出的薄牌体（正反面 + 一圈侧边，有厚度），
 * 锐角按标志边框的圆角半径做圆角过渡（三角/倒三角 r=0.075，八角 r=0.055，矩形 r=0.085）。
 * 贴图与几何使用同一轮廓：外圈边框色 + 内填底色（三角=黄底黑边，倒三角=白底红边，八角=红底白边，圆/矩形=白边+所选底色）。
 */
public final class RoadSignShapes {
    private static final int S = 512;
    private static final float THICK = 0.0625f;   // 牌体厚度（1/16 格）
    private static final Map<Integer, float[][]> OUTLINES = new HashMap<>();
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();

    private RoadSignShapes() {
    }

    // ---------------------------------------------------------------- 轮廓（单位：中心 0，±0.5；y 向上为正）

    private static double[][] tri(double dir) {
        // 等边三角形：外接半径 0.5；dir=+1 尖朝上，dir=-1 尖朝下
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

    private static double[][] rect() {
        return new double[][]{{-0.5, -0.33}, {0.5, -0.33}, {0.5, 0.33}, {-0.5, 0.33}};
    }

    /** 多边形每顶点用二次贝塞尔圆角（切点距离 = min(r, 0.42*相邻边长)），锐角变成与边框一致的圆角 */
    private static float[][] roundCorners(double[][] poly, double r, int seg) {
        int n = poly.length;
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double[] prev = poly[(i + n - 1) % n], p = poly[i], next = poly[(i + 1) % n];
            double ax = p[0] - prev[0], ay = p[1] - prev[1], bx = next[0] - p[0], by = next[1] - p[1];
            double la = Math.hypot(ax, ay), lb = Math.hypot(bx, by);
            if (la < 1e-9 || lb < 1e-9) { out.add(new float[]{(float) p[0], (float) p[1]}); continue; }
            double cut = Math.min(r, Math.min(0.42 * la, 0.42 * lb));
            double axn = ax / la, ayn = ay / la, bxn = bx / lb, byn = by / lb;
            double sx = p[0] - axn * cut, sy = p[1] - ayn * cut;
            double ex = p[0] + bxn * cut, ey = p[1] + byn * cut;
            for (int k = 0; k <= seg; k++) {
                double t = (double) k / seg, u = 1 - t;
                double x = u * u * sx + 2 * u * t * p[0] + t * t * ex;
                double y = u * u * sy + 2 * u * t * p[1] + t * t * ey;
                out.add(new float[]{(float) x, (float) y});
            }
        }
        return out.toArray(new float[0][]);
    }

    public static float[][] outline(int shape) {
        float[][] o = OUTLINES.get(shape);
        if (o != null) return o;
        switch (shape) {
            case 0 -> { // 圆形：72 边平滑轮廓
                int n = 72;
                o = new float[n][2];
                for (int i = 0; i < n; i++) {
                    double a = Math.PI * 2 * i / n;
                    o[i][0] = (float) (0.5 * Math.cos(a));
                    o[i][1] = (float) (0.5 * Math.sin(a));
                }
            }
            case 1 -> o = roundCorners(tri(1), 0.075, 6);       // 警告三角（尖朝上）
            case 2 -> o = roundCorners(tri(-1), 0.075, 6);      // 让行倒三角
            case 3 -> o = roundCorners(octagon(), 0.055, 5);    // 停车八角
            default -> o = roundCorners(rect(), 0.085, 5);      // 矩形 → 圆角矩形
        }
        OUTLINES.put(shape, o);
        return o;
    }

    // ---------------------------------------------------------------- 贴图（同轮廓描边 + 底色）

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

    public static synchronized ResourceLocation getTexture(int shape, int color) {
        String key = shape + "|" + color;
        ResourceLocation rl = CACHE.get(key);
        if (rl != null) return rl;
        try {
            BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            int border, fill;
            switch (shape) {
                case 1 -> { border = 0xFF101010; fill = 0xFFFFC20E; }   // 警告：黄底黑边
                case 2 -> { border = 0xFFD7263D; fill = 0xFFFFFFFF; }   // 让行：白底红边
                case 3 -> { border = 0xFFFFFFFF; fill = 0xFFC8102E; }   // 停车：红底白边
                default -> {
                    border = 0xFFFFFFFF;
                    fill = RoadSignBlockEntity.COLORS[Math.max(0, Math.min(RoadSignBlockEntity.COLORS.length - 1, color))];
                }
            }
            float[][] o = outline(shape);
            g.setColor(new Color(border, true));
            g.fill(path(o, 1.0));
            g.setColor(new Color(fill, true));
            g.fill(path(o, 0.86));
            // 外轮廓一圈细深线，边界更利落
            g.setColor(new Color(0x55000000, true));
            g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path(o, 1.0));
            g.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", bo);
            NativeImage ni = NativeImage.read(new ByteArrayInputStream(bo.toByteArray()));
            net.minecraft.client.renderer.texture.DynamicTexture tex = new net.minecraft.client.renderer.texture.DynamicTexture(ni);
            rl = Minecraft.getInstance().getTextureManager().register("roadsign_shape_" + shape + "_" + color, tex);
            CACHE.put(key, rl);
        } catch (Throwable t) {
            return null;
        }
        return rl;
    }

    // ---------------------------------------------------------------- 渲染：挤出的圆角牌体

    private static void vert(VertexConsumer vc, Matrix4f m, Matrix3f nm, float x, float y, float z, float u, float v,
                             float nx, float ny, float nz, int light) {
        vc.vertex(m, x, y, z).color(255, 255, 255, 255).uv(u, v).overlayCoords(0).uv2(light).normal(nm, nx, ny, nz).endVertex();
    }

    /**
     * 在牌位处画圆角形状牌体（正面在 zFront，厚 THICK）：
     * @param cy 牌位中心 Y（上槽 2.9375 / 下槽 1.75）
     * @param half 牌位半宽 0.5625
     */
    public static void renderPlate(PoseStack pose, MultiBufferSource buf, int light, int shape, int color,
                                   float cy, float zFront, float half) {
        ResourceLocation rl = getTexture(shape, color);
        if (rl == null) return;
        float[][] o = outline(shape);
        int n = o.length;
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(rl));
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        float zf = zFront + THICK, zb = zFront;
        float[][] w = new float[n][3];  // world 坐标（x, y）
        float[][] uv = new float[n][2];
        for (int i = 0; i < n; i++) {
            w[i][0] = o[i][0] * 2f * half;
            w[i][1] = cy + o[i][1] * 2f * half;
            uv[i][0] = o[i][0] + 0.5f;
            uv[i][1] = 0.5f - o[i][1];
        }
        // 正面（+Z）：扇形三角（QUADS 顶点格式；每片写 center,a,b,b 退化四边形）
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
        // 侧边：每条轮廓边一个四边形（带厚度），法线朝外
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ex = w[j][0] - w[i][0], ey = w[j][1] - w[i][1];
            float l = (float) Math.hypot(ex, ey);
            if (l < 1e-6f) continue;
            float nx = ey / l, ny = -ex / l;
            // 侧边取轮廓 uv 中点（颜色跟边框）
            float uu = (uv[i][0] + uv[j][0]) / 2f, vv = (uv[i][1] + uv[j][1]) / 2f;
            vert(vc, m, nm, w[i][0], w[i][1], zf, uu, vv, nx, ny, 0f, light);
            vert(vc, m, nm, w[i][0], w[i][1], zb, uu, vv, nx, ny, 0f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zb, uu, vv, nx, ny, 0f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zf, uu, vv, nx, ny, 0f, light);
        }
    }
}
