package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.HighwayInfoScreenBlockEntity;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 高速公路信息屏渲染器。
 * <p>
 * 主杆为新模型 {@code sign/info_pole.obj}（只有地面固定底座复用旧 pole.obj），
 * 用和横杆完全相同的顶点路径 + {@code metal.png}（自带 metal_n / metal_s 的 PBR + 法线）。
 * 另一端的主杆随横杆长度一起移动（双主杆龙门架）。
 * 横杆沿用灯杆的锥形与离地高度 Y=8.5。
 */
public class HighwayInfoScreenRenderer implements BlockEntityRenderer<HighwayInfoScreenBlockEntity> {

    /** 大牌的杆贴图（自带 metal_n / metal_s 的 PBR + 法线） */
    private static final ResourceLocation METAL_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal.png");
    /** 杆件用平法线金属（metal_pole_n 为 128,128,255 正向） */
    private static final ResourceLocation METAL_POLE_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal_pole.png");
    /** 屏幕外壳暗色 */
    private static final ResourceLocation DARK_TEX =
            new ResourceLocation(Lupai.MOD_ID, "textures/sign/traffic_dark.png");

    /** 横杆离地高度（与灯杆一致） */
    public static final float ARM_Y = 8.5f;
    public static final float ARM_RADIUS_ROOT = 0.20f;
    public static final float ARM_RADIUS_TIP = 0.20f;   // 与根部同半径（原来 0.15 是红绿灯杆遗留的锥形）
    public static final float ARM_ROOT_X = -0.90f;
    private static final float JOINT_RIGHT_X = 0.58f;
    private static final int SIDES = 8;

    private static Font serifBase;

    /** 信息屏用的衬线字体：优先系统宋体（simsun.ttc / STSONG.TTF），没有就用 Java 逻辑 Serif */
    private static Font serifFont() {
        if (serifBase == null) {
            String[] paths = {
                    "C:\\Windows\\Fonts\\simsun.ttc",
                    "C:\\Windows\\Fonts\\STSONG.TTF",
                    "C:\\Windows\\Fonts\\simsunb.ttf"
            };
            for (String p : paths) {
                try {
                    java.io.File f = new java.io.File(p);
                    if (f.isFile()) {
                        serifBase = Font.createFont(Font.TRUETYPE_FONT, f);
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (serifBase == null) serifBase = new Font(Font.SERIF, Font.BOLD, 32);
            Lupai.LOG.info("[lupai] 信息屏 LED 字体: {}", serifBase.getFontName());
        }
        return serifBase;
    }

    /** LED 点阵贴图尺寸 / 灯珠间距 */
    private static final int TEX_H = 128;
    private static final int DOT = 3;   // 点阵间距 4 -> 3（更密、更亮）

    private static boolean modelsTried;
    private static float[] poleVerts;

    private static int texSeq = 0;
    private static final Map<String, ResourceLocation> LED_TEX = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> CUTOUT = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> EMISSIVE = new HashMap<>();

    public HighwayInfoScreenRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    public static void ensureModels() {
        if (modelsTried) return;
        modelsTried = true;
        loadPoleModel();
        loadBaked();
    }

    /** 把 info_pole.obj 解析成顶点数组（每帧直接走 vtx —— 和横杆同一条顶点路径，PBR 一致） */
    private static void loadPoleModel() {
        try (InputStream in = HighwayInfoScreenRenderer.class
                .getResourceAsStream("/assets/lupai/models/sign/info_pole.obj")) {
            if (in == null) {
                Lupai.LOG.error("信息屏主杆模型缺失 info_pole.obj");
                return;
            }
            List<float[]> vs = new ArrayList<>();
            List<float[]> vts = new ArrayList<>();
            List<float[]> vns = new ArrayList<>();
            List<float[]> out = new ArrayList<>();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    String[] t = line.split("\\s+");
                    if (t[0].equals("v")) {
                        vs.add(new float[]{Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                    } else if (t[0].equals("vt")) {
                        vts.add(new float[]{Float.parseFloat(t[1]), Float.parseFloat(t[2])});
                    } else if (t[0].equals("vn")) {
                        vns.add(new float[]{Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                    } else if (t[0].equals("f")) {
                        int n = t.length - 1;
                        int[][] idx = new int[n][];
                        for (int i = 0; i < n; i++) {
                            String[] p = t[i + 1].split("/");
                            idx[i] = new int[]{Integer.parseInt(p[0]) - 1,
                                    p.length > 1 && !p[1].isEmpty() ? Integer.parseInt(p[1]) - 1 : -1,
                                    p.length > 2 && !p[2].isEmpty() ? Integer.parseInt(p[2]) - 1 : -1};
                        }
                        // 四边形按原样输出；三角形补一个重复顶点，凑成 QUADS 渲染器要的 4 顶点
                        if (n == 3) {
                            appendV(out, vs, vts, vns, idx[0]);
                            appendV(out, vs, vts, vns, idx[1]);
                            appendV(out, vs, vts, vns, idx[2]);
                            appendV(out, vs, vts, vns, idx[2]);
                        } else {
                            for (int i = 1; i < n - 1; i++) {
                                appendV(out, vs, vts, vns, idx[0]);
                                appendV(out, vs, vts, vns, idx[i]);
                                appendV(out, vs, vts, vns, idx[i + 1]);
                                appendV(out, vs, vts, vns, idx[i + 1]);
                            }
                        }
                    }
                }
            }
            poleVerts = new float[out.size() * 8];
            for (int i = 0; i < out.size(); i++) {
                System.arraycopy(out.get(i), 0, poleVerts, i * 8, 8);
            }
            Lupai.LOG.info("[lupai] 信息屏主杆模型顶点: {}", out.size());
        } catch (Exception e) {
            Lupai.LOG.error("信息屏主杆模型加载失败", e);
        }
    }

    private static void appendV(List<float[]> out, List<float[]> vs, List<float[]> vts, List<float[]> vns, int[] idx) {
        float[] p = vs.get(idx[0]);
        float[] t = idx[1] >= 0 ? vts.get(idx[1]) : new float[]{0f, 0f};
        float[] n = idx[2] >= 0 ? vns.get(idx[2]) : new float[]{0f, 1f, 0f};
        out.add(new float[]{p[0], p[1], p[2], t[0], t[1], n[0], n[1], n[2]});
    }

    @Override
    public int getViewDistance() {
        try {
            return (int) Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0);
        } catch (Throwable t) {
            return 512;
        }
    }

    // ------------------------------------------------------------------ 屏幕几何

    /** 屏幕矩形的模型坐标：{x0, x1, y0, y1}（横杆上方，长度随横杆变化） */
    private static float[] screenRect(int len) {
        float farPoleX = -(len + 0.9f);           // 远侧主杆位置（与渲染一致）
        float armCenter = farPoleX * 0.5f;        // 两主杆的中点（左右对称）
        float w = Math.max(2.4f, Math.min(len * 0.55f, 12f));   // 屏幕明显比横杆短，边缘离两端主杆留大空隙
        float x0 = armCenter - w / 2f;
        float x1 = armCenter + w / 2f;
        float y0 = 8.85f;
        float y1 = y0 + 1.45f;
        return new float[]{x0, x1, y0, y1};
    }

    // ------------------------------------------------------------------ 主渲染

    @Override
    public void render(HighwayInfoScreenBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buf, int light, int overlay) {
        ensureModels();
        int facing = com.hzy.lupai.block.HighwayInfoScreenBlock.facingOf(be.getBlockState());
        int len = be.getArmLength();
        // 静态部件（外壳/横杆/主杆等）交给 InfoScreenVbo：接管成功则只画 LED 动态面
        boolean vbo = InfoScreenVbo.trySubmit(be, light, pose.last().pose());

        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180f - facing * 90f));
        PoseStack.Pose p = pose.last();

        // LED 面坐标所需的屏幕变换（与静态元素缩放一致）
        final float SCR_C0 = -4.95f;
        float scrScale = 0.65f * len / 4.95f;
        float scrShift = -(len + 0.9f) * 0.5f - SCR_C0 * scrScale;
        final float SCR_Z = 0.12f;
        float[] bezel = null;
        for (BakedElem e : BAKED) {
            if ("screen_bezel".equals(e.name)) { bezel = boundsOf(e); break; }
        }

        if (!vbo) buildStatic(be, pose, light, tex -> buf.getBuffer(cutout(tex)));

        // LED 点阵面：按 screen_bezel 的包围盒内缩 0.06 得到屏幕区域
        if (bezel != null) {
            float x0 = (bezel[0] + 0.06f) * scrScale + scrShift;
            float x1 = (bezel[3] - 0.06f) * scrScale + scrShift;
            float y0 = bezel[1] + 0.06f;
            float y1 = bezel[4] - 0.06f;
            float zf = bezel[5] + 0.004f + SCR_Z;
            drawLedFace(be, pose, buf, x0, x1, y0, y1, zf, partialTick);
        }

        pose.popPose();
    }

    /**
     * 静态部件（BAKED 的全部元素：屏幕外壳/横杆/主杆/桁架/扶手等）的构建；
     * 逐顶点路径传 {@code tex -> buf.getBuffer(cutout(tex))}，VBO 烘焙路径传 BufferBuilder 包装。
     * pose 已 translate(0.5,0,0.5) 并绕 Y 旋转到牌面朝向（与 render 内一致）。
     */
    public static void buildStatic(HighwayInfoScreenBlockEntity be, PoseStack pose, int light,
                                   java.util.function.Function<ResourceLocation, VertexConsumer> vcOf) {
        int len = be.getArmLength();
        PoseStack.Pose p = pose.last();
        // 用户精修过的 bbmodel（info_screen_user.json），默认长度 9
        float f = (len + 0.9f) / 9.9f;
        float dx = Math.max(0f, len - 9f);
        boolean longer = len > 9;

        // 屏幕宽度占比 65%（原 55%）：以基准屏幕中心 -4.95 为轴缩放，并移到当前两主杆中点
        final float SCR_C0 = -4.95f;
        float scrScale = 0.65f * len / 4.95f;
        float scrShift = -(len + 0.9f) * 0.5f - SCR_C0 * scrScale;
        // 屏幕整体往前（+Z）移一点，避开正面的细扶手（原来 z 范围与扶手重合）
        final float SCR_Z = 0.12f;

        for (BakedElem e : BAKED) {
            String nm = e.name;
            float[] b = boundsOf(e);
            float cx = (b[0] + b[3]) * 0.5f;

            if (nm.startsWith("screen_")) {                 // 屏幕组合：65% 占比，居中，整体前移 SCR_Z
                pose.pushPose();
                pose.translate(0f, 0f, SCR_Z);
                drawElem(pose.last(), vcOf, e, scrShift, scrScale, light);
                pose.popPose();
                continue;
            }

            if (longer) {
                // ---- 加长：不拉伸，中间复制增加一截 ----
                if (nm.startsWith("pole_far") || nm.equals("brace_far")
                        || (nm.startsWith("collar_near") && cx < -5f)) {  // 远端主杆一组：跟着往外走
                    drawElem(p, vcOf, e, -dx, 1f, light);
                    continue;
                }
                if (nm.equals("arm") || nm.equals("chord_lower")) {
                    // 长杆：以右端 0.24 为锚点缩放，左端正好落在远杆外侧 0.24（与默认一致，不穿出）
                    float kk = (10.38f + dx) / 10.38f;
                    drawElem(p, vcOf, e, 0.24f * (1f - kk), kk, light);
                    continue;
                }
                if (nm.startsWith("railing_")) {                // 扶手：跟屏幕一起按 f 缩放（覆盖范围对齐）
                    drawElem(p, vcOf, e, 0f, f, light);
                    continue;
                }
                if (nm.startsWith("truss_vertical")) {          // 竖腹杆：每 1.6 复制一节，限制不越过远杆
                    drawElem(p, vcOf, e, 0f, 1f, light);
                    int k = (int) Math.floor((1.56f + dx) / 1.6f);
                    for (int j = 1; j <= k; j++) drawElem(p, vcOf, e, -1.6f * j, 1f, light);
                    continue;
                }
                if (nm.startsWith("truss_diagonal")) {          // 斜腹杆：每 3.2 复制一节，限制不越过远杆
                    drawElem(p, vcOf, e, 0f, 1f, light);
                    int k = (int) Math.floor((1.58f + dx) / 3.2f);
                    for (int j = 1; j <= k; j++) drawElem(p, vcOf, e, -3.2f * j, 1f, light);
                    continue;
                }
                // 其余（近侧主杆 / 近侧抱箍）：不动
                drawElem(p, vcOf, e, 0f, 1f, light);
                continue;
            }

            // ---- 长度 <= 9：保持原样（等比收缩） ----
            boolean far = nm.startsWith("pole_far");
            boolean nearStatic = nm.startsWith("pole_near") || nm.startsWith("collar_near")
                    || nm.startsWith("brace_far");
            if (far) drawElem(p, vcOf, e, -(len - 9f), 1f, light);
            else if (nearStatic) drawElem(p, vcOf, e, 0f, 1f, light);
            else drawElem(p, vcOf, e, 0f, f, light);
        }

    }

    // ------------------------------------------------------------------ 用户 bbmodel 资源

    private static final class BakedElem {
        String name;
        /** 每顶点 8 float：x,y,z,u,v,nx,ny,nz（每 4 个顶点一个面） */
        float[] verts;
    }

    private static BakedElem[] BAKED = new BakedElem[0];

    private static ResourceLocation texFor(String name) {
        // 信息屏正面（screen_*）与边框/背面/肋条用纯色贴图，不带法线贴图与 PBR；仅其余金属外壳走 metal.png
        if (name.startsWith("screen_") || name.contains("bezel") || name.contains("back") || name.contains("ribs")) return DARK_TEX;
        return METAL_TEX;
    }

    private static boolean inShadowPass() {
        try {
            return TrafficLightRenderer.shadowPassNow();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 画一个元素：shiftX 平移；sx 为 X 缩放（仅长杆用） */
    private static void drawElem(PoseStack.Pose p, java.util.function.Function<ResourceLocation, VertexConsumer> vcOf,
                                 BakedElem e, float shiftX, float sx, int light) {
        VertexConsumer vc = vcOf.apply(texFor(e.name));
        float[] a = e.verts;
        if (!inShadowPass()) {
            for (int i = 0; i + 7 < a.length; i += 8) {
                float x = a[i] * sx + shiftX;
                float nx = a[i + 5], ny = a[i + 6], nz = a[i + 7];
                if (sx != 1f) {
                    nx /= sx;
                    float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (nl > 1e-6f) { nx /= nl; ny /= nl; nz /= nl; }
                }
                vtx(p, vc, x, a[i + 1], a[i + 2], a[i + 3], a[i + 4], nx, ny, nz, light);
            }
            return;
        }
        // shadow pass：长杆（主杆/横杆/扶手/桁架）沿长边细分成 ≤0.45 格的小段，
        // 否则阴影坐标的逐顶点畸变会把直杆影子拉弯（弯度还会跟玩家位置变化）。
        for (int o = 0; o + 31 < a.length; o += 32) {
            float minX = Math.min(Math.min(a[o], a[o + 8]), Math.min(a[o + 16], a[o + 24]));
            float maxX = Math.max(Math.max(a[o], a[o + 8]), Math.max(a[o + 16], a[o + 24]));
            float minY = Math.min(Math.min(a[o + 1], a[o + 9]), Math.min(a[o + 17], a[o + 25]));
            float maxY = Math.max(Math.max(a[o + 1], a[o + 9]), Math.max(a[o + 17], a[o + 25]));
            float span = Math.max(maxX - minX, maxY - minY);
            int segs = Math.max(1, Math.min(48, (int) Math.ceil(span / 0.45f)));
            double lenU = Math.max(len3(a, o, o + 8), len3(a, o + 24, o + 16));
            double lenV = Math.max(len3(a, o, o + 24), len3(a, o + 8, o + 16));
            boolean cutU = lenU >= lenV;
            for (int sg = 0; sg < segs; sg++) {
                float t0 = sg / (float) segs, t1 = (sg + 1) / (float) segs;
                float[][] cs = new float[4][];
                if (cutU) {
                    cs[0] = bilerp8(a, o, t0, 0f); cs[1] = bilerp8(a, o, t1, 0f);
                    cs[2] = bilerp8(a, o, t1, 1f); cs[3] = bilerp8(a, o, t0, 1f);
                } else {
                    cs[0] = bilerp8(a, o, 0f, t0); cs[1] = bilerp8(a, o, 1f, t0);
                    cs[2] = bilerp8(a, o, 1f, t1); cs[3] = bilerp8(a, o, 0f, t1);
                }
                for (float[] v : cs) {
                    float x = v[0] * sx + shiftX;
                    float nx = v[5], ny = v[6], nz = v[7];
                    if (sx != 1f) {
                        nx /= sx;
                        float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (nl > 1e-6f) { nx /= nl; ny /= nl; nz /= nl; }
                    }
                    vtx(p, vc, x, v[1], v[2], v[3], v[4], nx, ny, nz, light);
                }
            }
        }
    }

    private static double len3(float[] a, int p, int q) {
        double dx = a[p] - a[q], dy = a[p + 1] - a[q + 1], dz = a[p + 2] - a[q + 2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float[] bilerp8(float[] a, int o, float u, float v) {
        float[] r = new float[8];
        for (int k = 0; k < 8; k++) {
            float e0 = a[o + k] * (1f - u) + a[o + 8 + k] * u;
            float e1 = a[o + 24 + k] * (1f - u) + a[o + 16 + k] * u;
            r[k] = e0 * (1f - v) + e1 * v;
        }
        return r;
    }

    /** [minX, minY, minZ, maxX, maxY, maxZ] */
    private static float[] boundsOf(BakedElem e) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        float[] a = e.verts;
        for (int i = 0; i + 7 < a.length; i += 8) {
            b[0] = Math.min(b[0], a[i]); b[1] = Math.min(b[1], a[i + 1]); b[2] = Math.min(b[2], a[i + 2]);
            b[3] = Math.max(b[3], a[i]); b[4] = Math.max(b[4], a[i + 1]); b[5] = Math.max(b[5], a[i + 2]);
        }
        return b;
    }

    private static void loadBaked() {
        try (InputStream in = HighwayInfoScreenRenderer.class
                .getResourceAsStream("/assets/lupai/models/sign/info_screen_user.json")) {
            if (in == null) {
                Lupai.LOG.error("信息屏模型资源缺失 info_screen_user.json");
                return;
            }
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            com.google.gson.JsonArray arr = root.getAsJsonArray("elements");
            java.util.List<BakedElem> list = new java.util.ArrayList<>();
            for (com.google.gson.JsonElement el : arr) {
                com.google.gson.JsonObject o = el.getAsJsonObject();
                String name = o.get("name").getAsString();
                com.google.gson.JsonArray vj = o.getAsJsonArray("v");
                com.google.gson.JsonArray fj = o.getAsJsonArray("f");
                int n = vj.size() / 3;
                float[] vp = new float[n * 3];
                for (int i = 0; i < n * 3; i++) vp[i] = vj.get(i).getAsFloat();
                float cx = 0, cy = 0, cz = 0;
                for (int i = 0; i < n; i++) {
                    cx += vp[i * 3]; cy += vp[i * 3 + 1]; cz += vp[i * 3 + 2];
                }
                cx /= n; cy /= n; cz /= n;

                java.util.List<float[]> out = new java.util.ArrayList<>();
                for (com.google.gson.JsonElement fe : fj) {
                    com.google.gson.JsonArray fa = fe.getAsJsonArray();
                    int i0 = fa.get(0).getAsInt(), i1 = fa.get(1).getAsInt();
                    int i2 = fa.get(2).getAsInt(), i3 = fa.get(3).getAsInt();
                    float[][] ps = new float[4][3];
                    int[] ii = {i0, i1, i2, i3};
                    for (int k = 0; k < 4; k++) {
                        ps[k][0] = vp[ii[k] * 3]; ps[k][1] = vp[ii[k] * 3 + 1]; ps[k][2] = vp[ii[k] * 3 + 2];
                    }
                    float ax = ps[1][0] - ps[0][0], ay = ps[1][1] - ps[0][1], az = ps[1][2] - ps[0][2];
                    float bx = ps[2][0] - ps[0][0], by = ps[2][1] - ps[0][1], bz = ps[2][2] - ps[0][2];
                    float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                    float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (nl < 1e-9f) { nx = 0; ny = 0; nz = 1; } else { nx /= nl; ny /= nl; nz /= nl; }
                    float fx = (ps[0][0] + ps[1][0] + ps[2][0] + ps[3][0]) / 4f - cx;
                    float fy = (ps[0][1] + ps[1][1] + ps[2][1] + ps[3][1]) / 4f - cy;
                    float fz = (ps[0][2] + ps[1][2] + ps[2][2] + ps[3][2]) / 4f - cz;
                    float dot = nx * fx + ny * fy + nz * fz;
                    if (dot < 0) { nx = -nx; ny = -ny; nz = -nz; }
                    if (Math.abs(dot) < 1e-6f && name.contains("screen_back")) { nx = 0; ny = 0; nz = -1; }
                    float[][] uvs = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
                    for (int k = 0; k < 4; k++) {
                        out.add(new float[]{ps[k][0], ps[k][1], ps[k][2], uvs[k][0], uvs[k][1], nx, ny, nz});
                    }
                }
                float[] flat = new float[out.size() * 8];
                for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, flat, i * 8, 8);
                BakedElem b = new BakedElem();
                b.name = name;
                b.verts = flat;
                list.add(b);
            }
            BAKED = list.toArray(new BakedElem[0]);
            Lupai.LOG.info("[lupai] 信息屏用户模型元素: {}", BAKED.length);
        } catch (Exception e) {
            Lupai.LOG.error("信息屏用户模型加载失败", e);
        }
    }

    /** 用和横杆相同的顶点路径画一根主杆（dx = 沿横杆方向的位移） */
    private static void drawPole(PoseStack pose, MultiBufferSource buf, int light, float dx) {
        if (poleVerts == null) return;
        PoseStack.Pose p = pose.last();
        VertexConsumer vc = buf.getBuffer(cutout(METAL_POLE_TEX));
        // 主杆光照采样一直是最低的（在桁架/屏幕阴影里 + 方块自身 lightLevel 低），看起来发黑。
        // 给一个最低天空光 13 兜底 —— 不会夜间发亮，但不会被压到全黑。
        int lit = light;   // 绕序已修正（见 gen_info_pole_obj.py），无需再兜底光照
        for (int i = 0; i + 7 < poleVerts.length; i += 8) {
            vtx(p, vc, poleVerts[i] + dx, poleVerts[i + 1], poleVerts[i + 2],
                    poleVerts[i + 3], poleVerts[i + 4], poleVerts[i + 5], poleVerts[i + 6], poleVerts[i + 7],
                    lit);
        }
    }

    // ------------------------------------------------------------------ LED 点阵绘制 + 动画

    private static void drawLedFace(HighwayInfoScreenBlockEntity be, PoseStack pose, MultiBufferSource buf,
                                    float x0, float x1, float y0, float y1, float zf, float partialTick) {
        long gt = be.getLevel() != null ? be.getLevel().getGameTime() : 0L;
        int np = Math.max(1, be.getPages().size());
        int PERIOD = HighwayInfoScreenBlockEntity.PAGE_TICKS;
        int pageIdx = (int) ((gt / PERIOD) % np);
        int phase = (int) (gt % PERIOD);
        int an = be.getAnim();
        float w = x1 - x0, h = y1 - y0;
        float aspect = w / h;

        int DUR = 16;
        float prog = Math.min(1f, (phase + partialTick) / DUR);
        float easeOut = 1f - (float) Math.pow(1f - prog, 3);
        float easeInOut = prog < 0.5f ? 4f * prog * prog * prog : 1f - (float) Math.pow(-2f * prog + 2f, 3) / 2f;

        String cur = be.pageText(pageIdx);
        String prev = be.pageText(pageIdx - 1);
        ResourceLocation texCur = ledTexture(cur, be.getColor(), aspect);
        if (texCur == null) return;
        ResourceLocation texPrev = ledTexture(prev, be.getColor(), aspect);

        pose.pushPose();
        pose.translate(0f, 0f, zf);
        boolean transitioning = phase < DUR;
        float cx = (x0 + x1) * 0.5f, cy = (y0 + y1) * 0.5f;

        switch (an) {
            case HighwayInfoScreenBlockEntity.ANIM_SLIDE -> { // 上滑：旧页往上出、新页从下进，裁在屏幕内
                if (transitioning && texPrev != null) {
                    float off = easeOut * h;
                    ledQuad(pose, buf, texPrev, x0, x1, y0 + off, y1, 0f, off / h, 1f, 1f, 1f);
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1 - (h - off), 0f, 0f, 1f, off / h, 1f);
                } else {
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
                }
            }
            case HighwayInfoScreenBlockEntity.ANIM_SLIDE_LEFT -> { // 左滑
                if (transitioning && texPrev != null) {
                    float off = easeOut * w;
                    ledQuad(pose, buf, texPrev, x0, x1 - off, y0, y1, off / w, 0f, 1f, 1f, 1f);
                    ledQuad(pose, buf, texCur, x1 - off, x1, y0, y1, 0f, 0f, off / w, 1f, 1f);
                } else {
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
                }
            }
            case HighwayInfoScreenBlockEntity.ANIM_FADE -> {   // PPT 淡入：亮度 0 -> 1
                float b = transitioning ? easeOut : 1f;
                ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, b);
            }
            case HighwayInfoScreenBlockEntity.ANIM_FLOAT -> {  // PPT 浮入：由下略升 + 淡入
                float p = transitioning ? easeOut : 1f;
                float off = (1f - p) * h * 0.18f;
                ledQuad(pose, buf, texCur, x0, x1, y0 - off, y1 - off, 0f, 0f, 1f, 1f, 0.15f + 0.85f * p);
            }
            case HighwayInfoScreenBlockEntity.ANIM_WIPE -> {   // PPT 擦除：自左侧展开
                float uMax = transitioning ? Math.max(0.02f, easeInOut) : 1f;
                ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, uMax, 1f, 1f);
            }
            case HighwayInfoScreenBlockEntity.ANIM_ZOOM -> {   // PPT 缩放：由小放大
                float sc = transitioning ? (0.2f + 0.8f * easeOut) : 1f;
                float hw = w * 0.5f * sc, hh = h * 0.5f * sc;
                ledQuad(pose, buf, texCur, cx - hw, cx + hw, cy - hh, cy + hh, 0f, 0f, 1f, 1f, 1f);
            }
            case HighwayInfoScreenBlockEntity.ANIM_FLY -> {    // PPT 飞入：自右侧飞入 + 淡入
                if (transitioning) {
                    float off = (1f - easeOut) * w;
                    ledQuad(pose, buf, texCur, x0 + off, x1 + off, y0, y1, 0f, 0f, 1f, 1f,
                            Math.max(0.15f, easeOut));
                } else {
                    ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
                }
            }
            case HighwayInfoScreenBlockEntity.ANIM_PULSE -> {  // 脉冲：轻微呼吸缩放
                float s = 1f + 0.045f * (float) Math.sin((gt + partialTick) * Math.PI * 2 / 20.0);
                float hw = w * 0.5f * s, hh = h * 0.5f * s;
                ledQuad(pose, buf, texCur, cx - hw, cx + hw, cy - hh, cy + hh, 0f, 0f, 1f, 1f, 1f);
            }
            default -> ledQuad(pose, buf, texCur, x0, x1, y0, y1, 0f, 0f, 1f, 1f, 1f);
        }
        pose.popPose();
    }

    /** 画一个 LED 面片（u0..u1 / v0..v1 是贴图子区域，bright 是亮度系数） */
    private static void ledQuad(PoseStack pose, MultiBufferSource buf, ResourceLocation tex,
                                float x0, float x1, float y0, float y1,
                                float u0, float v0, float u1, float v1, float bright) {
        if (x1 <= x0 || y1 <= y0) return;
        PoseStack.Pose p = pose.last();
        VertexConsumer vc = buf.getBuffer(emissive(tex));
        float r = bright, g = bright, b = bright;
        vtxC(p, vc, x0, y0, 0f, u0, v1, r, g, b, 1f, 0f, 0f, 1f, LightTexture.FULL_BRIGHT);
        vtxC(p, vc, x1, y0, 0f, u1, v1, r, g, b, 1f, 0f, 0f, 1f, LightTexture.FULL_BRIGHT);
        vtxC(p, vc, x1, y1, 0f, u1, v0, r, g, b, 1f, 0f, 0f, 1f, LightTexture.FULL_BRIGHT);
        vtxC(p, vc, x0, y1, 0f, u0, v0, r, g, b, 1f, 0f, 0f, 1f, LightTexture.FULL_BRIGHT);
    }

    // ------------------------------------------------------------------ LED 点阵贴图

    private static ResourceLocation ledTexture(String text, int colorCode, float aspect) {
        if (text == null) text = "";
        int tw = Math.max(64, Math.min(2048, Math.round(TEX_H * aspect)));
        String key = text + "|" + colorCode + "|" + tw;
        ResourceLocation loc = LED_TEX.get(key);
        if (loc != null) return loc;
        BufferedImage img = buildLedImage(text, colorCode, tw, TEX_H);
        loc = register("infoscreen_led_" + (texSeq++), img);
        LED_TEX.put(key, loc);
        return loc;
    }

    private static BufferedImage buildLedImage(String text, int colorCode, int w, int h) {
        // 1) 文字光栅化成蒙版
        BufferedImage mask = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D mg = mask.createGraphics();
        mg.setColor(Color.BLACK);
        mg.fillRect(0, 0, w, h);
        mg.setColor(Color.WHITE);
        mg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        // 字体：衬线（宋体），不是之前的交通 A 型无衬线字体
        Font base = serifFont();
        int size = Math.round(h * 0.72f);
        Font font = base.deriveFont((float) size);
        mg.setFont(font);
        if (!text.isEmpty()) {
            int sw = mg.getFontMetrics().stringWidth(text);
            while (sw > w * 0.90 && size > 8) {
                size = (int) (size * 0.92);
                font = base.deriveFont((float) size);
                mg.setFont(font);
                sw = mg.getFontMetrics().stringWidth(text);
            }
            FontMetrics fm = mg.getFontMetrics();
            int tx = Math.max(0, (w - sw) / 2);
            int ty = (h - fm.getHeight()) / 2 + fm.getAscent();
            mg.drawString(text, tx, ty);
        }
        mg.dispose();

        // 2) 点阵化：每个 DOT×DOT 格 → 一颗灯珠（阈值调高 = 笔画更细）
        int[] on = switch (colorCode) {
            case 1 -> new int[]{255, 220, 40};
            case 2 -> new int[]{60, 255, 100};
            default -> new int[]{255, 60, 48};
        };
        int[] off = {22, 24, 26};
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(8, 10, 9));
        g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int cols = w / DOT, rows = h / DOT;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                long sum = 0;
                for (int dy = 0; dy < DOT; dy++) {
                    for (int dx = 0; dx < DOT; dx++) {
                        int px = c * DOT + dx, py = r * DOT + dy;
                        sum += mask.getRGB(px, py) & 0xFF;
                    }
                }
                boolean lit = sum > (long) (DOT * DOT) * 140;   // 阈值：数值越大笔画越细（140 适中）
                g.setColor(lit ? new Color(on[0], on[1], on[2]) : new Color(off[0], off[1], off[2]));
                g.fillOval(c * DOT, r * DOT, DOT, DOT);   // 灯珠直径 = 间距 = 3px
            }
        }
        g.dispose();
        return img;
    }

    private static ResourceLocation register(String name, BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >> 16) & 0xFF, gg = (argb >> 8) & 0xFF, b = argb & 0xFF;
                ni.setPixelRGBA(x, y, (a << 24) | (b << 16) | (gg << 8) | r);
            }
        }
        ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, name);
        Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(ni));
        return loc;
    }

    // ------------------------------------------------------------------ 几何辅助

    private static RenderType cutout(ResourceLocation tex) {
        return CUTOUT.computeIfAbsent(tex, RenderType::entityCutoutNoCull);
    }

    private static RenderType emissive(ResourceLocation tex) {
        RenderType t = EMISSIVE.get(tex);
        if (t == null) {
            t = RenderType.entityTranslucentEmissive(tex);
            EMISSIVE.put(tex, t);
        }
        return t;
    }

    private static void vtx(PoseStack.Pose p, VertexConsumer vc, float x, float y, float z,
                            float u, float v, float nx, float ny, float nz, int light) {
        vc.vertex(p.pose(), x, y, z)
                .color(1f, 1f, 1f, 1f)
                .uv(u, v)
                .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(p.normal(), nx, ny, nz)
                .endVertex();
    }

    private static void vtxC(PoseStack.Pose p, VertexConsumer vc, float x, float y, float z,
                             float u, float v, float r, float g, float b, float a,
                             float nx, float ny, float nz, int light) {
        vc.vertex(p.pose(), x, y, z)
                .color(r, g, b, a)
                .uv(u, v)
                .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(p.normal(), nx, ny, nz)
                .endVertex();
    }

    /** 沿 X 轴的圆锥台 */
    private static void coneX(PoseStack.Pose p, VertexConsumer vc,
                              float x0, float x1, float yc, float r0, float r1, int light) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES;
            double a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = i / (float) SIDES, u1 = (i + 1) / (float) SIDES;
            vtx(p, vc, x0, yc + r0 * c0, r0 * s0, u0, 0f, 0f, c0, s0, light);
            vtx(p, vc, x1, yc + r1 * c0, r1 * s0, u0, 1f, 0f, c0, s0, light);
            vtx(p, vc, x1, yc + r1 * c1, r1 * s1, u1, 1f, 0f, c1, s1, light);
            vtx(p, vc, x0, yc + r0 * c1, r0 * s1, u1, 0f, 0f, c1, s1, light);
        }
    }

    /** 沿 Y 轴的圆柱（抱箍） */
    private static void coneY(PoseStack.Pose p, VertexConsumer vc, float y0, float y1,
                              float xc, float zc, float r, int light) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES;
            double a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = i / (float) SIDES, u1 = (i + 1) / (float) SIDES;
            vtx(p, vc, xc + r * c0, y0, zc + r * s0, u0, 1f, c0, 0f, s0, light);
            vtx(p, vc, xc + r * c0, y1, zc + r * s0, u0, 0f, c0, 0f, s0, light);
            vtx(p, vc, xc + r * c1, y1, zc + r * s1, u1, 0f, c1, 0f, s1, light);
            vtx(p, vc, xc + r * c1, y0, zc + r * s1, u1, 1f, c1, 0f, s1, light);
        }
        // 上下封口（否则柱顶看到环形的空洞）
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES, a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            // 顶盖（法线 +Y）
            vtx(p, vc, xc, y1, zc, 0.5f, 0.5f, 0f, 1f, 0f, light);
            vtx(p, vc, xc + r * c0, y1, zc + r * s0, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, 1f, 0f, light);
            vtx(p, vc, xc + r * c1, y1, zc + r * s1, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, 1f, 0f, light);
            vtx(p, vc, xc + r * c1, y1, zc + r * s1, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, 1f, 0f, light);
            // 底盖（法线 -Y）
            vtx(p, vc, xc, y0, zc, 0.5f, 0.5f, 0f, -1f, 0f, light);
            vtx(p, vc, xc + r * c1, y0, zc + r * s1, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, -1f, 0f, light);
            vtx(p, vc, xc + r * c0, y0, zc + r * s0, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, -1f, 0f, light);
            vtx(p, vc, xc + r * c0, y0, zc + r * s0, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, -1f, 0f, light);
        }
    }

    private static void faceZ(PoseStack.Pose p, VertexConsumer vc, float z,
                              float x0, float y0, float x1, float y1,
                              float u0, float v0, float u1, float v1,
                              float cr, float cg, float cb, float ca, int light, boolean front) {
        float nz = front ? 1f : -1f;
        if (front) {
            vtxC(p, vc, x0, y0, z, u0, v1, cr, cg, cb, ca, 0f, 0f, nz, light);
            vtxC(p, vc, x1, y0, z, u1, v1, cr, cg, cb, ca, 0f, 0f, nz, light);
            vtxC(p, vc, x1, y1, z, u1, v0, cr, cg, cb, ca, 0f, 0f, nz, light);
            vtxC(p, vc, x0, y1, z, u0, v0, cr, cg, cb, ca, 0f, 0f, nz, light);
        } else {
            vtxC(p, vc, x1, y0, z, u1, v1, cr, cg, cb, ca, 0f, 0f, nz, light);
            vtxC(p, vc, x0, y0, z, u0, v1, cr, cg, cb, ca, 0f, 0f, nz, light);
            vtxC(p, vc, x0, y1, z, u0, v0, cr, cg, cb, ca, 0f, 0f, nz, light);
            vtxC(p, vc, x1, y1, z, u1, v0, cr, cg, cb, ca, 0f, 0f, nz, light);
        }
    }

    private static void faceX(PoseStack.Pose p, VertexConsumer vc, float x,
                              float y0, float y1, float z0, float z1,
                              float cr, int light, boolean positive) {
        float nx = positive ? 1f : -1f;
        if (positive) {
            vtx(p, vc, x, y0, z0, 0f, 1f, nx, 0f, 0f, light);
            vtx(p, vc, x, y0, z1, 1f, 1f, nx, 0f, 0f, light);
            vtx(p, vc, x, y1, z1, 1f, 0f, nx, 0f, 0f, light);
            vtx(p, vc, x, y1, z0, 0f, 0f, nx, 0f, 0f, light);
        } else {
            vtx(p, vc, x, y0, z1, 1f, 1f, nx, 0f, 0f, light);
            vtx(p, vc, x, y0, z0, 0f, 1f, nx, 0f, 0f, light);
            vtx(p, vc, x, y1, z0, 0f, 0f, nx, 0f, 0f, light);
            vtx(p, vc, x, y1, z1, 1f, 0f, nx, 0f, 0f, light);
        }
    }

    private static void faceY(PoseStack.Pose p, VertexConsumer vc, float y,
                              float x0, float x1, float z0, float z1,
                              float cr, int light, boolean top) {
        float ny = top ? 1f : -1f;
        if (top) {
            vtx(p, vc, x0, y, z1, 0f, 1f, 0f, ny, 0f, light);
            vtx(p, vc, x1, y, z1, 1f, 1f, 0f, ny, 0f, light);
            vtx(p, vc, x1, y, z0, 1f, 0f, 0f, ny, 0f, light);
            vtx(p, vc, x0, y, z0, 0f, 0f, 0f, ny, 0f, light);
        } else {
            vtx(p, vc, x0, y, z0, 0f, 0f, 0f, ny, 0f, light);
            vtx(p, vc, x1, y, z0, 1f, 0f, 0f, ny, 0f, light);
            vtx(p, vc, x1, y, z1, 1f, 1f, 0f, ny, 0f, light);
            vtx(p, vc, x0, y, z1, 0f, 1f, 0f, ny, 0f, light);
        }
    }

    private static void box(PoseStack.Pose p, VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1, int light) {
        faceZ(p, vc, z1, x0, y0, x1, y1, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f, light, true);
        faceZ(p, vc, z0, x0, y0, x1, y1, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f, light, false);
        faceX(p, vc, x0, y0, y1, z0, z1, 1f, light, false);
        faceX(p, vc, x1, y0, y1, z0, z1, 1f, light, true);
        faceY(p, vc, y1, x0, x1, z0, z1, 1f, light, true);
        faceY(p, vc, y0, x0, x1, z0, z1, 1f, light, false);
    }

    /** 屏幕两侧的细扶手：两根横管 + 一排立柱 */
    private static void railing(PoseStack.Pose p, VertexConsumer vc, float xa, float xb, int light) {
        if (xb - xa < 0.25f) return;
        float top = 9.55f, mid = 9.10f, bot = 8.72f;
        beam(p, vc, xa, top, 0f, xb, top, 0f, 0.025f, light);
        beam(p, vc, xa, mid, 0f, xb, mid, 0f, 0.02f, light);
        int n = Math.max(1, Math.round((xb - xa) / 0.8f));
        for (int i = 0; i <= n; i++) {
            float x = xa + (xb - xa) * i / n;
            box(p, vc, x - 0.02f, bot, -0.02f, x + 0.02f, top, 0.02f, light);
        }
    }

    /** 方截面斜杆：从 A 到 B，半宽 r */
    private static void beam(PoseStack.Pose p, VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float r, int light) {
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) return;
        dx /= len; dy /= len; dz /= len;
        float rx = 0f, ry = 0f, rz = 1f;
        if (Math.abs(dz) > 0.9f) { ry = 1f; rz = 0f; }
        float sx = dy * rz - dz * ry;
        float sy = dz * rx - dx * rz;
        float sz = dx * ry - dy * rx;
        float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl < 1e-5f) return;
        sx /= sl; sy /= sl; sz /= sl;
        float tx = dy * sz - dz * sy;
        float ty = dz * sx - dx * sz;
        float tz = dx * sy - dy * sx;
        float[][] a = new float[4][3];
        float[][] b = new float[4][3];
        for (int i = 0; i < 4; i++) {
            float sgS = (i == 0 || i == 3) ? 1f : -1f;
            float sgT = (i < 2) ? 1f : -1f;
            a[i][0] = ax + sx * r * sgS + tx * r * sgT;
            a[i][1] = ay + sy * r * sgS + ty * r * sgT;
            a[i][2] = az + sz * r * sgS + tz * r * sgT;
            b[i][0] = bx + sx * r * sgS + tx * r * sgT;
            b[i][1] = by + sy * r * sgS + ty * r * sgT;
            b[i][2] = bz + sz * r * sgS + tz * r * sgT;
        }
        float mx = (ax + bx) * 0.5f, my = (ay + by) * 0.5f, mz = (az + bz) * 0.5f;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            float nx = (a[i][0] + a[j][0]) * 0.5f - mx;
            float ny = (a[i][1] + a[j][1]) * 0.5f - my;
            float nz = (a[i][2] + a[j][2]) * 0.5f - mz;
            float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl > 1e-6f) { nx /= nl; ny /= nl; nz /= nl; }
            vtx(p, vc, a[i][0], a[i][1], a[i][2], 0f, 1f, nx, ny, nz, light);
            vtx(p, vc, b[i][0], b[i][1], b[i][2], 0f, 0f, nx, ny, nz, light);
            vtx(p, vc, b[j][0], b[j][1], b[j][2], 1f, 0f, nx, ny, nz, light);
            vtx(p, vc, a[j][0], a[j][1], a[j][2], 1f, 1f, nx, ny, nz, light);
        }
    }
}
