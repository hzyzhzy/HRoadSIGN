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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
  * 道路标牌「照着标志图形建模的牌体」：
  * - 选中了预制标志（SignFlagLibrary）时：读该标志贴图的 alpha，逐行扫描出左右边界点链
  * （左链自上而下 + 右链自下而上），Douglas-Peucker 简化：直线边保持纯直线、圆弧保留密集弧点，
  * UV 就是贴图坐标（与几何一一对应），边缘不会裁切也不会歪扭；
  * - 没选图案时：用默认形状轮廓（圆 / 正三角 / 倒三角 / 八角）白底板；
  * - 牌体是挤出的薄板（正面 + 背面 + 侧边），厚度 1/64 格；正面标志贴图，背面/侧边用之前的 metal.png（带金属法线/PBR）。
 */
public final class RoadSignShapes {
    private static final int S = 512;
    private static final int N = 240;
    private static final float THICK = 0.0625f / 4f;
    private static final Map<Integer, float[][]> ICON_OUTLINES = new HashMap<>();
    /** 圆形图标贴图的 UV 放大倍数：模型圆边界落在原图红环中线上（红环一半超出模型被裁→变细，外圈白被裁掉） */
    private static final Map<Integer, Float> ICON_ZOOM = new HashMap<>();
    private static final Map<Integer, ResourceLocation> BLANK = new HashMap<>();
    private static ResourceLocation RECT_BLANK;

    private RoadSignShapes() {
    }

    // 默认形状（无图案白底板）

    private static final Map<Integer, float[][]> DEFAULTS = new HashMap<>();
    private static final ResourceLocation METAL = new ResourceLocation("lupai", "textures/sign/metal.png");

    private static float[][] defaultOutline(int shape) {
        return DEFAULTS.computeIfAbsent(shape, RoadSignShapes::makeOutline);
    }

    private static float[][] makeOutline(int shape) {
        float[][] o = new float[N][2];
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
            return o;
        }
        for (int i = 0; i < N; i++) {
            double a = Math.PI * 2 * i / N;
            double rr = 0.5;
            if (shape == 3) {
                double sector = Math.PI / 4;
                double rel = ((a % sector) + sector) % sector;
                double d = Math.abs(rel - sector / 2);
                rr = Math.min(0.5 / Math.cos(sector / 2), 0.5 / Math.cos(d));
            }
            o[i][0] = (float) (rr * Math.cos(a));
            o[i][1] = (float) (rr * Math.sin(a));
        }
        return o;
    }

    // 按贴图 alpha 扫描线提取轮廓

    private static double distToSeg(double px, double py, double[] a, double[] b) {
        double dx = b[0] - a[0], dy = b[1] - a[1];
        double l2 = dx * dx + dy * dy;
        if (l2 < 1e-12) return Math.hypot(px - a[0], py - a[1]);
        double t = ((px - a[0]) * dx + (py - a[1]) * dy) / l2;
        t = Math.max(0, Math.min(1, t));
        return Math.hypot(px - (a[0] + t * dx), py - (a[1] + t * dy));
    }

    private static void dpMark(List<double[]> pts, int i, int j, double eps, boolean[] keep) {
        if (j <= i + 1) return;
        double maxd = -1;
        int idx = -1;
        for (int k = i + 1; k < j; k++) {
            double d = distToSeg(pts.get(k)[0], pts.get(k)[1], pts.get(i), pts.get(j));
            if (d > maxd) { maxd = d; idx = k; }
        }
        if (maxd > eps && idx > 0) {
            keep[idx] = true;
            dpMark(pts, i, idx, eps, keep);
            dpMark(pts, idx, j, eps, keep);
        }
    }

    private static List<double[]> simplify(List<double[]> pts, double eps) {
        int n = pts.size();
        if (n < 3) return pts;
        boolean[] keep = new boolean[n];
        keep[0] = true;
        keep[n - 1] = true;
        dpMark(pts, 0, n - 1, eps, keep);
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) if (keep[i]) out.add(pts.get(i));
        return out;
    }

    /** 读标志贴图 alpha：逐行左右边界 → 左链(上→下)+右链(下→上) → DP 简化 → 统一为相对中心的坐标（u=0.5+x, v=0.5-y） */
    private static synchronized float[][] iconOutline(int icon) {
        float[][] c = ICON_OUTLINES.get(icon);
        if (c != null) return c;
        try (InputStream in = RoadSignShapes.class.getResourceAsStream(
                "/assets/lupai/textures/sign/sign_flag_icons/" + SignFlagLibrary.at(icon).shape + "/" + SignFlagLibrary.at(icon).name)) {
            BufferedImage img = javax.imageio.ImageIO.read(in);
            if (img == null) { ICON_OUTLINES.put(icon, null); return null; }
            int W = img.getWidth(), H = img.getHeight();
            int[] ar = new int[W * H];
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) ar[y * W + x] = (img.getRGB(x, y) >>> 24) & 255;
            // 圆形标志：扫描线折线会让圆边看起来弯曲/有棱角 → 按 alpha 包围盒拟合圆心与半径，生成均匀的 192 边理想圆
            if (SignFlagLibrary.at(icon).shape == 0) {
                int minx = W, maxx = -1, miny = H, maxy = -1;
                for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                    if (ar[y * W + x] > 24) {
                        if (x < minx) minx = x;
                        if (x > maxx) maxx = x;
                        if (y < miny) miny = y;
                        if (y > maxy) maxy = y;
                    }
                }
                if (maxx < 0) { ICON_OUTLINES.put(icon, null); return null; }
                double ccx = (minx + maxx) / 2.0, ccy = (miny + maxy) / 2.0;
                double cr = ((maxx - minx + 1) + (maxy - miny + 1)) / 4.0;
                int nc = 192;
                float[][] oc = new float[nc][2];
                for (int k = 0; k < nc; k++) {
                    double th = -Math.PI * 2 * k / nc;   // 像素坐标 y 向下：取负角度，转成世界坐标(y 向上)后为逆时针(CCW)，与三角/八角/正面三角绕序一致，避免光影把圆形正面当背面翻法线变暗
                    double px = ccx + cr * Math.cos(th), py = ccy + cr * Math.sin(th);
                    oc[k][0] = (float) ((px + 0.5) / W - 0.5);
                    oc[k][1] = (float) (0.5 - (py + 0.5) / H);
                }
                // 不重绘贴图：算出原图红环带（取最宽的连续红色半径带）的中线；模型边界落在中线 → 红环只显示内半、外侧白圈被裁掉
                int nb = 25;
                int[] rc = new int[nb], tc = new int[nb];
                for (int yy = 0; yy < H; yy++) {
                    for (int xx = 0; xx < W; xx++) {
                        if (ar[yy * W + xx] <= 128) continue;
                        double rr = Math.hypot(xx - ccx, yy - ccy) / cr;
                        int bin = (int) ((rr - 0.55) / 0.02);
                        if (bin < 0 || bin >= nb) continue;
                        tc[bin]++;
                        int pix = img.getRGB(xx, yy);
                        int r0 = (pix >> 16) & 255, g0 = (pix >> 8) & 255, b0 = pix & 255;
                        if (r0 > 180 && g0 < 120 && b0 < 120) rc[bin]++;
                    }
                }
                int bestLen = 0, bestLo = -1;
                for (int b = 0; b < nb; ) {
                    if (tc[b] >= 15 && rc[b] > 0.5 * tc[b]) {
                        int j = b;
                        while (j < nb && tc[j] >= 15 && rc[j] > 0.5 * tc[j]) j++;
                        if (j - b > bestLen) { bestLen = j - b; bestLo = b; }
                        b = j;
                    } else {
                        b++;
                    }
                }
                float zoom = 1f;
                String fname0 = SignFlagLibrary.at(icon).name;
                boolean ownSign = fname0 != null && (fname0.startsWith("limit_") || fname0.startsWith("daobiao_") || fname0.startsWith("g_"));
                if (bestLen >= 3 && !ownSign) {
                    double inner = 0.55 + bestLo * 0.02, outer = 0.55 + (bestLo + bestLen) * 0.02;
                    double mid = (inner + outer) / 2.0;
                    if (mid > 0.62 && mid < 0.985) zoom = (float) Math.max(1.0, Math.min(1.35, 1.015 / mid));
                }
                ICON_ZOOM.put(icon, zoom);
                ICON_OUTLINES.put(icon, oc);
                return oc;
            }
            List<double[]> left = new ArrayList<>(), right = new ArrayList<>();
            for (int y = 0; y < H; y++) {
                int l = -1, r = -1;
                for (int x = 0; x < W; x++) if (ar[y * W + x] > 24) { l = x; break; }
                for (int x = W - 1; x >= 0; x--) if (ar[y * W + x] > 24) { r = x; break; }
                if (l >= 0) { left.add(new double[]{l, y}); right.add(new double[]{r, y}); }
            }
            if (left.size() < 4) { ICON_OUTLINES.put(icon, null); return null; }
            // 左链：上→下；右链：下→上（与左链反向，形成闭合多边形）
            List<double[]> chain = new ArrayList<>();
            // 顶部如果有连续相同行先合并为一个顶点（简化后自然会保留端点）
            chain.addAll(simplify(left, 0.9));
            List<double[]> rr = new ArrayList<>(right);
            java.util.Collections.reverse(rr);
            chain.addAll(simplify(rr, 0.9));
            // 去掉相邻重复点
            List<double[]> clean = new ArrayList<>();
            for (double[] p : chain) {
                if (clean.isEmpty() || Math.hypot(p[0] - clean.get(clean.size() - 1)[0], p[1] - clean.get(clean.size() - 1)[1]) > 1e-6)
                    clean.add(p);
            }
            // 去重后再 DP 一次（消掉左右链首尾相接处的共线点）
            List<double[]> fin = simplify(clean, 0.9);
            if (fin.size() < 3) { ICON_OUTLINES.put(icon, null); return null; }
            float[][] o = new float[fin.size()][2];
            for (int i = 0; i < fin.size(); i++) {
                double px = fin.get(i)[0], py = fin.get(i)[1];
                o[i][0] = (float) ((px + 0.5) / W - 0.5);
                o[i][1] = (float) (0.5 - (py + 0.5) / H);
            }
            ICON_OUTLINES.put(icon, o);
            return o;
        } catch (Throwable t) {
            ICON_OUTLINES.put(icon, null);
            return null;
        }
    }

    // 空白底板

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
        vc.vertex(m, x, y, z).color(255, 255, 255, 255).uv(u, v).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(light).normal(nm, nx, ny, nz).endVertex();
    }

    /** 该标志轮廓相对中心的 y 范围 [minY, maxY]（单位同 outline：±0.5 为整幅贴图）；取不到返回 null */
    public static float[] iconYRange(int icon) {
        if (icon < 0 || SignFlagLibrary.at(icon) == null) return null;
        float[][] o = iconOutline(icon);
        if (o == null) return null;
        float mn = Float.MAX_VALUE, mx = -Float.MAX_VALUE;
        for (float[] p : o) { if (p[1] < mn) mn = p[1]; if (p[1] > mx) mx = p[1]; }
        return new float[]{mn, mx};
    }

    /** 该标志轮廓在相对高度 yn（-0.5..0.5，相对牌位中心）处的半宽（单位：牌位宽，0..0.5）；横杆按它缩短 */
    public static float halfWidthAt(int shape, int icon, float yn) {
        float[][] o = null;
        if (icon >= 0 && SignFlagLibrary.at(icon) != null) o = iconOutline(icon);
        if (o == null) o = defaultOutline(shape);
        if (o == null) return 0f;
        float max = 0f;
        int n = o.length;
        for (int i = 0; i < n; i++) {
            float[] a = o[i], b = o[(i + 1) % n];
            if ((a[1] - yn) * (b[1] - yn) > 0) continue;
            float dy = b[1] - a[1];
            if (Math.abs(dy) < 1e-9f) {
                max = Math.max(max, Math.max(Math.abs(a[0]), Math.abs(b[0])));
                continue;
            }
            float t = (yn - a[1]) / dy;
            if (t < 0f || t > 1f) continue;
            max = Math.max(max, Math.abs(a[0] + (b[0] - a[0]) * t));
        }
        return max;
    }

    public static void renderPlate(PoseStack pose, MultiBufferSource buf, int light, int shape, int icon,
                                   float cy, float zFront, float half) {
        renderPlate(pose, buf, light, shape, icon, cy, zFront, half, null, 0);
    }

    public static void renderPlate(PoseStack pose, MultiBufferSource buf, int light, int shape, int icon,
                                   float cy, float zFront, float half,
                                   net.minecraft.world.level.block.entity.BlockEntity be, int slot) {
        ResourceLocation rl;
        float[][] o;
        boolean useIcon = icon >= 0 && SignFlagLibrary.at(icon) != null && iconOutline(icon) != null;
        if (useIcon) {
            rl = SignFlagLibrary.rl(icon);
            o = iconOutline(icon);
        } else {
            rl = blank(shape);
            o = defaultOutline(shape);
        }
        if (rl == null || o == null) return;
        if (be != null) rl = PlateFinish.face(be, slot, rl);
        int n = o.length;
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(rl));
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        float zf = zFront + THICK, zb = zFront;
        float[] w = new float[n*2];
        float[] uv = new float[n*2];
        final float EXP = 1.015f;
        float uz = EXP;
        if (useIcon && SignFlagLibrary.at(icon) != null && SignFlagLibrary.at(icon).shape == 0) {
            Float zz = ICON_ZOOM.get(icon);
            if (zz != null && zz > 0f) uz = EXP / zz;
        }
        for (int i = 0; i < n; i++) {
            w[2*i] = o[i][0] * 2f * half * EXP;
            w[2*i+1] = cy + o[i][1] * 2f * half * EXP;
            uv[2*i] = Math.max(0.002f, Math.min(0.998f, 0.5f + o[i][0] * uz));
            uv[2*i+1] = Math.max(0.002f, Math.min(0.998f, 0.5f - o[i][1] * uz));
        }
        // 正面（+Z）：凸多边形 → 中心扇形三角
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            vert(vc, m, nm, 0f, cy, zf, 0.5f, 0.5f, 0f, 0f, 1f, light);
            vert(vc, m, nm, w[2*i], w[2*i+1], zf, uv[2*i], uv[2*i+1], 0f, 0f, 1f, light);
            vert(vc, m, nm, w[2*j], w[2*j+1], zf, uv[2*j], uv[2*j+1], 0f, 0f, 1f, light);
            vert(vc, m, nm, w[2*j], w[2*j+1], zf, uv[2*j], uv[2*j+1], 0f, 0f, 1f, light);
        }
        // 背面（-Z）+ 侧边：用之前的牌体金属材质（metal.png 自带 metal_n / metal_s）
        VertexConsumer vm = buf.getBuffer(RenderType.entityCutoutNoCull(METAL));
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            vert(vm, m, nm, 0f, cy, zb, 0.5f, 0.5f, 0f, 0f, -1f, light);
            vert(vm, m, nm, w[2*j], w[2*j+1], zb, uv[2*j], uv[2*j+1], 0f, 0f, -1f, light);
            vert(vm, m, nm, w[2*i], w[2*i+1], zb, uv[2*i], uv[2*i+1], 0f, 0f, -1f, light);
            vert(vm, m, nm, w[2*i], w[2*i+1], zb, uv[2*i], uv[2*i+1], 0f, 0f, -1f, light);
        }
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ex = w[2*j] - w[2*i], ey = w[2*j+1] - w[2*i+1];
            float l = (float) Math.hypot(ex, ey);
            if (l < 1e-6f) continue;
            float nx = ey / l, ny = -ex / l;
            float uu = uv[2*i], vv = uv[2*i+1];
            vert(vm, m, nm, w[2*i], w[2*i+1], zf, uu, vv, nx, ny, 0f, light);
            vert(vm, m, nm, w[2*i], w[2*i+1], zb, uu, vv, nx, ny, 0f, light);
            vert(vm, m, nm, w[2*j], w[2*j+1], zb, uu, vv, nx, ny, 0f, light);
            vert(vm, m, nm, w[2*j], w[2*j+1], zf, uu, vv, nx, ny, 0f, light);
        }
    }

    private static synchronized ResourceLocation blankRect() {
        if (RECT_BLANK != null) return RECT_BLANK;
        try {
            BufferedImage img = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(0xFFF2F2EE, true));
            g.fillRoundRect(3, 3, 250, 250, 18, 18);
            g.setColor(new Color(0xFF3A3F46, true));
            g.setStroke(new BasicStroke(8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawRoundRect(8, 8, 240, 240, 16, 16);
            g.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", bo);
            NativeImage ni = NativeImage.read(new ByteArrayInputStream(bo.toByteArray()));
            RECT_BLANK = Minecraft.getInstance().getTextureManager().register("roadsign_blank_rect",
                    new net.minecraft.client.renderer.texture.DynamicTexture(ni));
        } catch (Throwable t) {
            return null;
        }
        return RECT_BLANK;
    }

    /**
     * 任意宽高矩形牌体：正面为编辑图片（缺图时空白底板并可叠放图标），背面与薄侧边沿用金属材质。
     * 若 face 为空则画空白矩形。
     */
    public static void renderRectPlate(PoseStack pose, MultiBufferSource buf, int light, ResourceLocation face,
                                       int icon, float cy, float halfW, float halfH, float zFront) {
        renderRectPlate(pose, buf, light, face, icon, cy, halfW, halfH, zFront, null, 0);
    }

    public static void renderRectPlate(PoseStack pose, MultiBufferSource buf, int light, ResourceLocation face,
                                       int icon, float cy, float halfW, float halfH, float zFront,
                                   net.minecraft.world.level.block.entity.BlockEntity be, int slot) {
        float x0 = -halfW, x1 = halfW, y0 = cy - halfH, y1 = cy + halfH;
        float zf = zFront + THICK, zb = zFront;
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        ResourceLocation frontTex = face != null ? face : blankRect();
        if (frontTex != null) {
            if (be != null) frontTex = PlateFinish.face(be, slot, frontTex);
            VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(frontTex));
            vert(vc, m, nm, x0, y0, zf, 0f, 1f, 0f, 0f, 1f, light);
            vert(vc, m, nm, x1, y0, zf, 1f, 1f, 0f, 0f, 1f, light);
            vert(vc, m, nm, x1, y1, zf, 1f, 0f, 0f, 0f, 1f, light);
            vert(vc, m, nm, x0, y1, zf, 0f, 0f, 0f, 0f, 1f, light);
            if (face == null && icon >= 0 && GantryIconLibrary.at(icon) != null) {
                ResourceLocation overlay = RoadSignTextures.getIcon(icon);
                if (overlay != null) {
                    if (be != null) overlay = PlateFinish.face(be, slot + 100, overlay);
                    float side = Math.min(halfW * 2f, halfH * 2f) * 0.94f;
                    float sideHalf = side * 0.5f, zi = zf + 0.0004f;
                    VertexConsumer vo = buf.getBuffer(RenderType.entityCutoutNoCull(overlay));
                    vert(vo, m, nm, -sideHalf, cy - sideHalf, zi, 0f, 1f, 0f, 0f, 1f, light);
                    vert(vo, m, nm, sideHalf, cy - sideHalf, zi, 1f, 1f, 0f, 0f, 1f, light);
                    vert(vo, m, nm, sideHalf, cy + sideHalf, zi, 1f, 0f, 0f, 0f, 1f, light);
                    vert(vo, m, nm, -sideHalf, cy + sideHalf, zi, 0f, 0f, 0f, 0f, 1f, light);
                }
            }
        }
        VertexConsumer vm = buf.getBuffer(RenderType.entityCutoutNoCull(METAL));
        vert(vm, m, nm, x1, y0, zb, 1f, 1f, 0f, 0f, -1f, light);
        vert(vm, m, nm, x0, y0, zb, 0f, 1f, 0f, 0f, -1f, light);
        vert(vm, m, nm, x0, y1, zb, 0f, 0f, 0f, 0f, -1f, light);
        vert(vm, m, nm, x1, y1, zb, 1f, 0f, 0f, 0f, -1f, light);
        // 四条薄侧边：让牌体在斜视时不只是一张纸。
        vert(vm, m, nm, x1, y0, zf, 1f, 1f, 1f, 0f, 0f, light);
        vert(vm, m, nm, x1, y0, zb, 1f, 1f, 1f, 0f, 0f, light);
        vert(vm, m, nm, x1, y1, zb, 1f, 0f, 1f, 0f, 0f, light);
        vert(vm, m, nm, x1, y1, zf, 1f, 0f, 1f, 0f, 0f, light);
        vert(vm, m, nm, x0, y1, zf, 0f, 0f, -1f, 0f, 0f, light);
        vert(vm, m, nm, x0, y1, zb, 0f, 0f, -1f, 0f, 0f, light);
        vert(vm, m, nm, x0, y0, zb, 0f, 1f, -1f, 0f, 0f, light);
        vert(vm, m, nm, x0, y0, zf, 0f, 1f, -1f, 0f, 0f, light);
        vert(vm, m, nm, x0, y1, zf, 0f, 0f, 0f, 1f, 0f, light);
        vert(vm, m, nm, x0, y1, zb, 0f, 0f, 0f, 1f, 0f, light);
        vert(vm, m, nm, x1, y1, zb, 1f, 0f, 0f, 1f, 0f, light);
        vert(vm, m, nm, x1, y1, zf, 1f, 0f, 0f, 1f, 0f, light);
        vert(vm, m, nm, x1, y0, zf, 1f, 1f, 0f, -1f, 0f, light);
        vert(vm, m, nm, x1, y0, zb, 1f, 1f, 0f, -1f, 0f, light);
        vert(vm, m, nm, x0, y0, zb, 0f, 1f, 0f, -1f, 0f, light);
        vert(vm, m, nm, x0, y0, zf, 0f, 1f, 0f, -1f, 0f, light);
    }
}
