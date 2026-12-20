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
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 道路标牌「照着标志图形建模的牌体」：
 *  - 选中了预制标志（OcelotSignLibrary）时：读该标志贴图的 alpha 轮廓，按中心 240 方向径向采样生成多边形轮廓
 *    （阈值 alpha>8、步长 0.3px），圆角/尖角完全跟随标志图形本身，UV 使用贴图坐标（u=0.5+x, v=0.5-y）；
 *    轮廓外扩 1.5% 且 UV clamp 到 [0.002,0.998]，保证边缘抗锯齿不被裁切；
 *  - 没选图案时：默认形状轮廓（圆/正三角/倒三角/八角）白底板；
 *  - 正面：标志贴图（不改形状）；背面 + 侧边：之前的金属外壳贴图 metal.png（带 metal_n 法线 + metal_s PBR）；
 *  - 牌体厚度 1/64 格。
 */
public final class RoadSignShapes {
    private static final int S = 512;
    private static final int N = 240;
    private static final float THICK = 0.0625f / 4f;
    private static final float EXP = 1.015f;
    private static final ResourceLocation METAL = new ResourceLocation("lupai", "textures/sign/metal.png");
    private static final Map<Integer, float[][]> DEFAULT_OUTLINES = new HashMap<>();
    private static final Map<Integer, float[][]> ICON_OUTLINES = new HashMap<>();
    private static final Map<Integer, ResourceLocation> BLANK = new HashMap<>();

    private RoadSignShapes() {
    }

    /** 默认形状轮廓（没选图案的白底板用）：圆 / 正三角 / 倒三角 / 八角，240 点 */
    private static float[][] defaultOutline(int shape) {
        float[][] o = DEFAULT_OUTLINES.get(shape);
        if (o != null) return o;
        o = new float[N][2];
        if (shape == 1 || shape == 2) {
            double dir = shape == 1 ? 1 : -1;
            double[][] tri = {{0, 0.5 * dir}, {-0.433, -0.25 * dir}, {0.433, -0.25 * dir}};
            for (int i = 0; i < N; i++) {
                double a = Math.PI * 2 * i / N - Math.PI / 2;
                double dx = Math.cos(a), dy = Math.sin(a);
                double best = 0;
                for (int k = 0; k < 3; k++) {
                    double[] p = tri[k], q = tri[(k + 1) % 3];
                    double ex = q[0] - p[0], ey = q[1] - p[1];
                    double den = dx * ey - dy * ex;
                    if (Math.abs(den) < 1e-9) continue;
                    double t = (p[0] * ey - p[1] * ex) / den;
                    double u = (p[0] * dy - p[1] * dx) / den;
                    if (t > 0 && u >= -0.001 && u <= 1.001) best = Math.max(best, t);
                }
                o[i][0] = (float) (dx * best);
                o[i][1] = (float) (dy * best);
            }
        } else {
            double R = 0.5;
            for (int i = 0; i < N; i++) {
                double a = Math.PI * 2 * i / N;
                double rr = R;
                if (shape == 3) {
                    double sector = Math.PI / 4;
                    double rel = ((a % sector) + sector) % sector;
                    double d = Math.abs(rel - sector / 2);
                    rr = Math.min(R / Math.cos(sector / 2), R / Math.cos(d));
                }
                o[i][0] = (float) (rr * Math.cos(a));
                o[i][1] = (float) (rr * Math.sin(a));
            }
        }
        DEFAULT_OUTLINES.put(shape, o);
        return o;
    }

    /** 从标志贴图 alpha 轮廓采样（240 方向；阈值 8；步长 0.3px）；坐标直接是贴图相对中心的坐标（u=0.5+x, v=0.5-y） */
    private static synchronized float[][] iconOutline(int icon) {
        if (ICON_OUTLINES.containsKey(icon)) return ICON_OUTLINES.get(icon);
        try {
            OcelotSignLibrary.Entry en = OcelotSignLibrary.at(icon);
            if (en == null) { ICON_OUTLINES.put(icon, null); return null; }
            try (InputStream in = RoadSignShapes.class.getResourceAsStream(
                    "/assets/lupai/textures/sign/ocelot_icons/" + en.shape + "/" + en.name)) {
                BufferedImage img = javax.imageio.ImageIO.read(in);
                if (img == null) { ICON_OUTLINES.put(icon, null); return null; }
                int W = img.getWidth(), H = img.getHeight();
                int[] alpha = new int[W * H];
                for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) alpha[y * W + x] = (img.getRGB(x, y) >>> 24) & 255;
                float[][] o = new float[N][2];
                double cx = (W - 1) / 2.0, cy = (H - 1) / 2.0;
                double tTop = Math.hypot(W, H) * 0.6;
                for (int i = 0; i < N; i++) {
                    double th = Math.PI * 2 * i / N;
                    double dx = Math.cos(th), dy = -Math.sin(th);
                    double maxT = 0;
                    for (double t = tTop; t >= 0; t -= 0.3) {
                        int px = (int) Math.round(cx + dx * t), py = (int) Math.round(cy + dy * t);
                        if (px < 0 || py < 0 || px >= W || py >= H) continue;
                        if (alpha[py * W + px] > 8) { maxT = t; break; }
                    }
                    o[i][0] = (float) (dx * maxT / W);
                    o[i][1] = (float) (-dy * maxT / H);
                }
                ICON_OUTLINES.put(icon, o);
                return o;
            }
        } catch (Throwable t) {
            ICON_OUTLINES.put(icon, null);
            return null;
        }
    }

    /** 形状+图标的实际轮廓（有标志图时按标志图形轮廓，否则用默认形状轮廓） */
    public static float[][] outlineFor(int shape, int icon) {
        if (icon >= 0 && OcelotSignLibrary.at(icon) != null) {
            float[][] o = iconOutline(icon);
            if (o != null) return o;
        }
        return defaultOutline(shape);
    }

    /** 轮廓在归一化高度 yn（相对中心，单位=牌位宽 1.125）处的半宽（同一单位），用于横杆同步缩短 */
    public static float halfWidthAt(int shape, int icon, float yn) {
        float[][] o = outlineFor(shape, icon);
        int n = o.length;
        float best = 0;
        for (int i = 0; i < n; i++) {
            float[] p = o[i], q = o[(i + 1) % n];
            float y1 = p[1], y2 = q[1];
            if (yn >= Math.min(y1, y2) - 1e-5f && yn <= Math.max(y1, y2) + 1e-5f) {
                float t = Math.abs(y2 - y1) < 1e-7f ? 0f : (yn - y1) / (y2 - y1);
                float x = p[0] + (q[0] - p[0]) * t;
                best = Math.max(best, Math.abs(x));
            }
        }
        return best;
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

    private static synchronized ResourceLocation blank(int shape) {
        ResourceLocation rl = BLANK.get(shape);
        if (rl != null) return rl;
        try {
            BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float[][] o = defaultOutline(shape);
            g.setColor(new Color(0xFFF2F2EE, true));
            g.fill(path(o, 1.0));
            g.setColor(new Color(0xAA3A3A3A, true));
            g.setStroke(new BasicStroke(8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path(o, 0.98));
            g.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", bo);
            NativeImage ni = NativeImage.read(new ByteArrayInputStream(bo.toByteArray()));
            rl = Minecraft.getInstance().getTextureManager().register("roadsign_blank_" + shape,
                    new net.minecraft.client.renderer.texture.DynamicTexture(ni));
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
     * 在牌位处画牌体：正面为标志图形轮廓（贴图=所选预制标志），背面/侧边用 metal.png（带法线/PBR）。
     * @param cy    牌位中心 Y（上槽 2.9375 / 下槽 1.75）
     * @param half  牌位半宽 0.5625
     */
    public static void renderPlate(PoseStack pose, MultiBufferSource buf, int light, int shape, int icon,
                                   float cy, float zFront, float half) {
        ResourceLocation rl = icon >= 0 ? OcelotSignLibrary.rl(icon) : null;
        float[][] o = outlineFor(shape, icon);
        if (rl == null || icon < 0) {
            rl = blank(shape);
            o = defaultOutline(shape);
        }
        if (rl == null || o == null) return;
        int n = o.length;
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(rl));
        VertexConsumer vm = buf.getBuffer(RenderType.entityCutoutNoCull(METAL));
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        float zf = zFront + THICK, zb = zFront;
        float[][] w = new float[n][2];
        float[][] uv = new float[n][2];
        float[][] mUv = new float[n][2];
        for (int i = 0; i < n; i++) {
            w[i][0] = o[i][0] * 2f * half * EXP;
            w[i][1] = cy + o[i][1] * 2f * half * EXP;
            uv[i][0] = Math.max(0.002f, Math.min(0.998f, 0.5f + o[i][0] * EXP));
            uv[i][1] = Math.max(0.002f, Math.min(0.998f, 0.5f - o[i][1] * EXP));
            mUv[i][0] = o[i][0] + 0.5f;
            mUv[i][1] = 0.5f - o[i][1];
        }
        // 正面（+Z）：标志贴图
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            vert(vc, m, nm, 0f, cy, zf, 0.5f, 0.5f, 0f, 0f, 1f, light);
            vert(vc, m, nm, w[i][0], w[i][1], zf, uv[i][0], uv[i][1], 0f, 0f, 1f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zf, uv[j][0], uv[j][1], 0f, 0f, 1f, light);
            vert(vc, m, nm, w[j][0], w[j][1], zf, uv[j][0], uv[j][1], 0f, 0f, 1f, light);
        }
        // 背面（-Z）：metal.png（带 metal_n 法线 + metal_s PBR）
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            vert(vm, m, nm, 0f, cy, zb, 0.5f, 0.5f, 0f, 0f, -1f, light);
            vert(vm, m, nm, w[j][0], w[j][1], zb, mUv[j][0], mUv[j][1], 0f, 0f, -1f, light);
            vert(vm, m, nm, w[i][0], w[i][1], zb, mUv[i][0], mUv[i][1], 0f, 0f, -1f, light);
            vert(vm, m, nm, w[i][0], w[i][1], zb, mUv[i][0], mUv[i][1], 0f, 0f, -1f, light);
        }
        // 侧边：metal.png
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ex = w[j][0] - w[i][0], ey = w[j][1] - w[i][1];
            float l = (float) Math.hypot(ex, ey);
            if (l < 1e-6f) continue;
            float nx = ey / l, ny = -ex / l;
            float uu = mUv[i][0], vv = mUv[i][1];
            vert(vm, m, nm, w[i][0], w[i][1], zf, uu, vv, nx, ny, 0f, light);
            vert(vm, m, nm, w[i][0], w[i][1], zb, uu, vv, nx, ny, 0f, light);
            vert(vm, m, nm, w[j][0], w[j][1], zb, uu, vv, nx, ny, 0f, light);
            vert(vm, m, nm, w[j][0], w[j][1], zf, uu, vv, nx, ny, 0f, light);
        }
    }
}
