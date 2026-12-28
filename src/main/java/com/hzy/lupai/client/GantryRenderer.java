package com.hzy.lupai.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.GantryBlockEntity;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.BlockPos;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
  * 龙门架渲染器：几何来自桌面 龙门架.bbmodel 转换的 gantry.json（metal.png）。
  *
  * 横梁上的标牌全部照现有路牌设计：
  * - 违法抓拍牌：完全照 TrafficLightRenderer.drawSignPlate（灯箱一半高度 1.127 格、宽 0.898、竖杆 + 圆形套箍 + 贴图面）
  * - 海报牌：独立 OBJ 牌体（tools/gen_gantry_plate_models.py 从 big.obj 的牌板 6 面按 6×4 / 5×4 / 4×4 / 3.5×3.5 / 7×4 生成，
  * 牌面高 4 格、挂高中心 8.5 与横杆同轴），贴图走 SignDataProvider.posterTextureFor（同一套画布与图库）
  * - 出口编号小牌：SignRenderer.renderExitSide 同款（exit_badge.obj + exit_rib.obj + exitBadgeTextureFor 的 B 型字体贴图，
  * 宽 = 牌宽 × 0.378，高 = 宽 ÷ 2，立在牌顶，右上 / 左上）
  * 挂法同灯杆：竖杆贴在横杆 +Z 面 → 圆形扣件套在横杆上 → 牌贴在竖杆外侧（背面让开扣件）。
 */
public class GantryRenderer implements BlockEntityRenderer<GantryBlockEntity> {

    private static final ResourceLocation METAL = new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal.png");
    /** 牌面类（抓拍牌、牌体金属边、出口小牌/竖杆延伸）：带回 metal_n/metal_s 的金属贴图（法线细节恢复） */
    private static final ResourceLocation METAL_PLATE = new ResourceLocation(Lupai.MOD_ID, "textures/sign/metal.png");
    private static final ResourceLocation CAPTURE = new ResourceLocation(Lupai.MOD_ID, "textures/sign/violation_capture.png");
    private static final Map<ResourceLocation, RenderType> CUT = new HashMap<>();
    private static final Map<String, ResourceLocation> TEXC = new HashMap<>();
    private record LiveKey(ResourceLocation dimension, long pos, int slot) { }

    private static final class LiveTex {
        final ResourceLocation location;
        final int width, height;

        LiveTex(ResourceLocation location, int width, int height) {
            this.location = location;
            this.width = width;
            this.height = height;
        }
    }

    private static final Map<LiveKey, LiveTex> LIVE_POSTERS = new HashMap<>();
    private static final ArrayDeque<ResourceLocation> LIVE_RELEASES = new ArrayDeque<>();
    private static long livePosterSeq;
    private static ResourceLocation liveDimension;

    private static boolean validSlot(int slot) {
        return slot >= 0 && slot < GantryBlockEntity.MAX_SLOTS;
    }

    /**
     * 实时预览牌面：同尺寸复用纹理对象并原地刷新像素（VBO 的 ResourceLocation 不变）；
     * 尺寸变化时先发布新 ResourceLocation 的动态贴图，再停用旧贴图，让 GantryVbo 重建对应层。
     * 旧贴图延迟到本帧绘制完成后的 AFTER_LEVEL 再释放，避免清队列时被仍在排队的 VBO 取用。
     */
    public static void setLivePoster(BlockPos pos, int slot, BufferedImage img) {
        if (pos == null || img == null || !validSlot(slot)) return;
        int w = img.getWidth(), h = img.getHeight();
        if (w <= 0 || h <= 0) return;
        NativeImage ni = null;
        try {
            Minecraft mc = Minecraft.getInstance();
            TextureManager tm = mc.getTextureManager();
            LiveKey key = new LiveKey(liveDimension(mc), pos.asLong(), slot);
            LiveTex cur = LIVE_POSTERS.get(key);
            if (cur != null && cur.width == w && cur.height == h
                    && tm.getTexture(cur.location, null) instanceof DynamicTexture dt && dt.getPixels() != null) {
                writePixels(dt.getPixels(), img, w, h);
                dt.upload();
                PlateFinish.changed(cur.location);
                return;
            }
            ni = toNative(img, w, h);
            DynamicTexture fresh = new DynamicTexture(ni);
            ni = null;
            ResourceLocation loc = null;
            boolean handedOver = false;
            try {
                loc = nextLiveLocation(tm);
                tm.register(loc, fresh);
                handedOver = true;
            } finally {
                if (!handedOver) {
                    try { fresh.close(); } catch (Throwable ignored) { }
                    if (loc != null) retireLive(loc);
                }
            }
            boolean published = false;
            try {
                LIVE_POSTERS.put(key, new LiveTex(loc, w, h));
                published = true;
            } finally {
                if (!published) retireLive(loc);
            }
            if (cur != null) retireLive(cur.location);
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 龙门架实时预览贴图更新失败: {}", t.toString());
        } finally {
            if (ni != null) ni.close();
        }
    }

    private static NativeImage toNative(BufferedImage img, int w, int h) {
        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        try {
            writePixels(ni, img, w, h);
            return ni;
        } catch (RuntimeException | Error t) {
            ni.close();
            throw t;
        }
    }

    /** BufferedImage 的 ARGB 转 NativeImage.setPixelRGBA 的 ABGR 布局；整行取像素，避免逐像素 getRGB。 */
    private static void writePixels(NativeImage ni, BufferedImage img, int w, int h) {
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            img.getRGB(0, y, w, 1, row, 0, w);
            for (int x = 0; x < w; x++) {
                int argb = row[x];
                ni.setPixelRGBA(x, y, (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF));
            }
        }
    }

    public static void clearLivePoster(BlockPos pos, int slot) {
        if (pos == null || !validSlot(slot)) return;
        Minecraft mc = Minecraft.getInstance();
        LiveTex old = LIVE_POSTERS.remove(new LiveKey(liveDimension(mc), pos.asLong(), slot));
        if (old != null) retireLive(old.location);
    }

    public static ResourceLocation livePoster(BlockPos pos, int slot) {
        if (pos == null || !validSlot(slot)) return null;
        Minecraft mc = Minecraft.getInstance();
        LiveKey key = new LiveKey(liveDimension(mc), pos.asLong(), slot);
        LiveTex e = LIVE_POSTERS.get(key);
        if (e == null) return null;
        if (!(mc.getTextureManager().getTexture(e.location, null) instanceof DynamicTexture)) {
            LIVE_POSTERS.remove(key);
            retireLive(e.location);
            return null;
        }
        return e.location;
    }

    private static ResourceLocation nextLiveLocation(TextureManager tm) {
        ResourceLocation loc;
        do {
            loc = new ResourceLocation(Lupai.MOD_ID, "gantry_live_" + Long.toUnsignedString(livePosterSeq++));
        } while (tm.getTexture(loc, null) != null);
        return loc;
    }

    private static ResourceLocation liveDimension(Minecraft mc) {
        ResourceLocation dim = mc.level == null ? null : mc.level.dimension().location();
        if (!Objects.equals(dim, liveDimension)) {
            if (!LIVE_POSTERS.isEmpty()) {
                var it = LIVE_POSTERS.entrySet().iterator();
                while (it.hasNext()) {
                    var e = it.next();
                    if (!Objects.equals(e.getKey().dimension(), dim)) {
                        retireLive(e.getValue().location);
                        it.remove();
                    }
                }
            }
            liveDimension = dim;
        }
        return dim;
    }

    private static void retireLive(ResourceLocation loc) {
        if (loc != null) LIVE_RELEASES.addLast(loc);
    }

    private static void clearAllLivePosters() {
        for (LiveTex e : LIVE_POSTERS.values()) retireLive(e.location);
        LIVE_POSTERS.clear();
        liveDimension = null;
    }

    private static void flushLiveReleases() {
        if (LIVE_RELEASES.isEmpty()) return;
        TextureManager tm = Minecraft.getInstance().getTextureManager();
        ResourceLocation loc;
        while ((loc = LIVE_RELEASES.pollFirst()) != null) {
            try {
                tm.release(loc);
            } catch (Throwable t) {
                Lupai.LOG.warn("[lupai] 释放龙门架实时预览贴图失败: {}", t.toString());
            }
        }
    }

    @Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class LiveEvents {
        private LiveEvents() {
        }

        @SubscribeEvent
        public static void onStage(RenderLevelStageEvent event) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL
                    && !TrafficLightRenderer.shadowPassNow()) {
                GantryRenderer.flushLiveReleases();
            }
        }

        @SubscribeEvent
        public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            GantryRenderer.clearAllLivePosters();
            GantryRenderer.flushLiveReleases();
        }
    }
    private static int texSeq = 0;

    private static final int SIDES = 8;
    /** 龙门架横杆（gantry.json arm）：Y[8.36,8.64] Z[-0.14,0.14] → 半高/半厚 0.14，中心 8.5 */
    static final float ARM_Y = 8.5f;
    private static final float ARM_RADIUS = 0.14f;
    private static final float COLLAR_R = ARM_RADIUS * 1.35f;      // 照 drawSignPlate
    /** 龙门架下横杆 chord_lower：Y[7.03,7.27] Z[-0.12,0.12] → 中心 7.15，半径 0.12 */
    private static final float CHORD_Y = 7.15f;
    private static final float CHORD_RADIUS = 0.12f;
    private static final float BAR_HALF_W = 0.05f;
    private static final float BAR_HALF_T = 0.0125f;
    /** 抓拍牌：灯箱高度 × 0.5（同 TrafficLightBlockEntity.LAMP_HEIGHT * LAMP_SCALE * 0.5） */
    static final float CAPTURE_H = 0.98f * 2.3f * 0.5f;    // 1.127
    static final float CAPTURE_W = CAPTURE_H * (196f / 246f); // 0.898
    private static final float CAPTURE_HALF_T = 0.015f;
    /** 海报牌板厚 0.08、原 OBJ 背面 z=0.12；整体前移让它离开扣件外径 */
    private static final float POSTER_Z0 = 0.12f;
    private static final float POSTER_HALF_T = 0.04f;
    /** gantry_plate_*.obj 牌面（m_panel）的局部 z；正面即贴图面 */
    static final float POSTER_FACE_Z = 0.20f;
    static final float POSTER_Z_SHIFT = COLLAR_R + 0.008f - POSTER_Z0; // 0.077
    private static final float EXIT_BADGE_W_RATIO = 0.378f;
    private static final String[] PLATE_TAGS = {"64", "54", "44", "35", "74"};
    static final float[] PLATE_W = {6f, 5f, 4f, 3.5f, 7f};
    static final float[] PLATE_H = {4f, 4f, 4f, 3.5f, 4f};

    static int slotCount(int armLength) {
        return Math.max(1, Math.min(GantryBlockEntity.MAX_SLOTS, armLength));
    }

    static float slotSpacing(int armLength) {
        return (armLength - 0.3f) / slotCount(armLength);
    }

    static float slotCenterX(int armLength, int slot) {
        return -(1.0f + (slot + 0.5f) * slotSpacing(armLength));
    }

    private static final class Elem {
        String name;
        float[] v;   // 8 floats per vertex: x,y,z,u,v,nx,ny,nz
    }

    private static Elem[] ELEMS;
    private static boolean tried;
    private static ObjModel[] PLATES;
    private static ObjModel exitBadgeModel, exitRibModel;

    public GantryRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static ObjModel loadObj(String name) {
        try (InputStream in = GantryRenderer.class.getResourceAsStream("/assets/lupai/models/sign/" + name)) {
            if (in == null) { Lupai.LOG.error("[lupai] 龙门架 OBJ 缺失: {}", name); return null; }
            return ObjModel.load(in);
        } catch (Exception e) {
            Lupai.LOG.error("[lupai] 龙门架 OBJ 载入失败: {}", name, e);
            return null;
        }
    }

    /** shadow pass 专用细分模型缓存（牌面/出口牌大三角形在 shadow map 扭曲下会自阴影，细分后消失） */
    private static final Map<ObjModel, ObjModel> SHADOW_SUB = new java.util.IdentityHashMap<>();

    static ObjModel shadowSub(ObjModel m) {
        if (m == null) return null;
        ObjModel s = SHADOW_SUB.get(m);
        if (s == null) {
            s = m.subdivided(0.55f);
            SHADOW_SUB.put(m, s);
        }
        return s;
    }

    static void ensure() {
        if (tried) return;
        tried = true;
        try (InputStream in = GantryRenderer.class.getResourceAsStream("/assets/lupai/models/sign/gantry.json")) {
            if (in == null) { Lupai.LOG.error("gantry.json 缺失"); return; }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray arr = root.getAsJsonArray("elements");
            List<Elem> list = new ArrayList<>();
            for (var el : arr) {
                JsonObject o = el.getAsJsonObject();
                String name = o.get("name").getAsString();
                JsonArray vj = o.getAsJsonArray("v");
                JsonArray fj = o.getAsJsonArray("f");
                int n = vj.size() / 3;
                float[] p = new float[n * 3];
                for (int i = 0; i < n * 3; i++) p[i] = vj.get(i).getAsFloat();
                // bbmodel 的 mesh 面绕序不统一（实测 collar/斜撑多数面反向），而且 truss_vertical /
                // truss_diagonal / collar 这些元素其实是「多根杆/环合并成的同一个 mesh」（按 bbox 质心翻面
                // 会把靠内的杆翻错 → 亮度一条亮一条暗的横线）。这里先按共享顶点把面分成连通分量
                // （每根杆 / 每个环各自一份），再对每个分量用自己的质心判「朝外」。
                int nf = fj.size();
                int[][] fidx = new int[nf][4];
                for (int fi = 0; fi < nf; fi++) {
                    JsonArray fa = fj.get(fi).getAsJsonArray();
                    for (int k = 0; k < 4; k++) fidx[fi][k] = fa.get(k).getAsInt();
                }
                int[] uf = new int[nf];
                for (int i = 0; i < nf; i++) uf[i] = i;
                java.util.Map<Integer, Integer> firstFace = new HashMap<>();
                for (int fi = 0; fi < nf; fi++) {
                    for (int k = 0; k < 4; k++) {
                        Integer prev = firstFace.putIfAbsent(fidx[fi][k], fi);
                        if (prev != null) {
                            int a = find(uf, fi), b = find(uf, prev);
                            if (a != b) uf[a] = b;
                        }
                    }
                }
                java.util.Map<Integer, double[]> ctr = new HashMap<>();
                for (int fi = 0; fi < nf; fi++) {
                    int r = find(uf, fi);
                    double[] c = ctr.computeIfAbsent(r, z -> new double[3]);
                    for (int k = 0; k < 4; k++) {
                        int id = fidx[fi][k];
                        c[0] += p[id * 3]; c[1] += p[id * 3 + 1]; c[2] += p[id * 3 + 2];
                    }
                }
                // 按顶点（面×4）累计求每个分量的平均顶点位置（后面 c/cc 用）
                java.util.Map<Integer, int[]> cnt = new HashMap<>();
                for (int fi = 0; fi < nf; fi++) cnt.computeIfAbsent(find(uf, fi), z -> new int[1])[0] += 4;
                List<float[]> out = new ArrayList<>();
                for (int fi = 0; fi < nf; fi++) {
                    int r = find(uf, fi);
                    float[][] ps = new float[4][3];
                    for (int k = 0; k < 4; k++) {
                        int id = fidx[fi][k];
                        ps[k][0] = p[id * 3]; ps[k][1] = p[id * 3 + 1]; ps[k][2] = p[id * 3 + 2];
                    }
                    // 法线 = 四边形两条对角线的叉积（对非平面四边形比前三点更稳），再按连通分量质心朝外
                    float ax = ps[2][0] - ps[0][0], ay = ps[2][1] - ps[0][1], az = ps[2][2] - ps[0][2];
                    float bx = ps[3][0] - ps[1][0], by = ps[3][1] - ps[1][1], bz = ps[3][2] - ps[1][2];
                    float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                    float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (nl < 1e-9f) { nx = 0; ny = 0; nz = 1; } else { nx /= nl; ny /= nl; nz /= nl; }
                    double[] c = ctr.get(r);
                    int cc = cnt.get(r)[0];
                    float fx = (ps[0][0] + ps[1][0] + ps[2][0] + ps[3][0]) / 4f - (float) (c[0] / cc);
                    float fy = (ps[0][1] + ps[1][1] + ps[2][1] + ps[3][1]) / 4f - (float) (c[1] / cc);
                    float fz = (ps[0][2] + ps[1][2] + ps[2][2] + ps[3][2]) / 4f - (float) (c[2] / cc);
                    if (nx * fx + ny * fy + nz * fz < 0) { nx = -nx; ny = -ny; nz = -nz; }
                    // UV：原 bbmodel 的 UV 全是 (0,0)（转换时丢了）。不能每个面都铺满 0..1——
                    // 细长的杆件（桁架竖杆/斜杆/弦杆）会把 16×16 的 metal.png 沿长度方向拉成
                    // 一条亮一条暗的「横线」。这里按真实尺寸给密度：1 格 = 1 张贴图（16 texel/格，
                    // 与方块贴图一致），长杆 UV 超过 1 由纹理 REPEAT 平铺，色块碎到不可见。
                    float e1x = ps[1][0] - ps[0][0], e1y = ps[1][1] - ps[0][1], e1z = ps[1][2] - ps[0][2];
                    float e2x = ps[3][0] - ps[0][0], e2y = ps[3][1] - ps[0][1], e2z = ps[3][2] - ps[0][2];
                    float ul = (float) Math.sqrt(e1x * e1x + e1y * e1y + e1z * e1z);
                    float vl = (float) Math.sqrt(e2x * e2x + e2y * e2y + e2z * e2z);
                    if (ul < 1e-6f) ul = 1f;
                    if (vl < 1e-6f) vl = 1f;
                    for (int k = 0; k < 4; k++) {
                        float ku = (k == 1 || k == 2) ? ul : 0f;
                        float kv = (k >= 2) ? 0f : vl;
                        out.add(new float[]{ps[k][0], ps[k][1], ps[k][2], ku, kv, nx, ny, nz});
                    }
                }
                float[] flat = new float[out.size() * 8];
                for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, flat, i * 8, 8);
                Elem e = new Elem(); e.name = name; e.v = flat;
                list.add(e);
            }
            ELEMS = list.toArray(new Elem[0]);
            Lupai.LOG.info("[lupai] 龙门架模型元素: {}", ELEMS.length);
        } catch (Exception e) {
            Lupai.LOG.error("龙门架模型加载失败", e);
        }
        PLATES = new ObjModel[PLATE_TAGS.length];
        for (int i = 0; i < PLATE_TAGS.length; i++) PLATES[i] = loadObj("gantry_plate_" + PLATE_TAGS[i] + ".obj");
        exitBadgeModel = loadObj("exit_badge.obj");
        exitRibModel = loadObj("exit_rib.obj");
    }

    private static int find(int[] uf, int x) {
        while (uf[x] != x) { uf[x] = uf[uf[x]]; x = uf[x]; }
        return x;
    }

    /** 长条面细分步长（格）：光影的阴影畸变会随玩家位置把长三角形拉弯，细分后影子近似直 */
    private static final float GANTRY_SUBDIV = 0.45f;

    private static void drawElem(PoseStack.Pose p, VertexConsumer vc, float[] a, float shiftX, float sx, int light) {
        // 每个 quad = 4 顶点 × 8 floats。X 跨度大的面（横杆 arm / 下弦杆 chord_lower）沿长度方向
        // 细分成 ≤0.45 格的小段：光影 shadow pass 的阴影坐标畸变对长边是非线性的（弯度还跟玩家位置走），
        // 每段独立顶点后影子就近似直线；VBO 顶点略增（横杆 24 段左右），主画面形状不变。
        for (int o = 0; o + 31 < a.length; o += 32) {
            float minX = Math.min(Math.min(a[o], a[o + 8]), Math.min(a[o + 16], a[o + 24]));
            float maxX = Math.max(Math.max(a[o], a[o + 8]), Math.max(a[o + 16], a[o + 24]));
            int segs = Math.max(1, Math.min(64, (int) Math.ceil((maxX - minX) / GANTRY_SUBDIV)));
            float dxU = Math.max(Math.abs(a[o + 8] - a[o]), Math.abs(a[o + 24] - a[o + 16]));
            float dxV = Math.max(Math.abs(a[o + 24] - a[o]), Math.abs(a[o + 16] - a[o + 8]));
            boolean cutU = dxU >= dxV;
            for (int sg = 0; sg < segs; sg++) {
                float t0 = sg / (float) segs, t1 = (sg + 1) / (float) segs;
                float[][] cs = new float[4][];
                if (cutU) {
                    cs[0] = quadAt(a, o, t0, 0f); cs[1] = quadAt(a, o, t1, 0f);
                    cs[2] = quadAt(a, o, t1, 1f); cs[3] = quadAt(a, o, t0, 1f);
                } else {
                    cs[0] = quadAt(a, o, 0f, t0); cs[1] = quadAt(a, o, 1f, t0);
                    cs[2] = quadAt(a, o, 1f, t1); cs[3] = quadAt(a, o, 0f, t1);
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

    /** 四边面双线性插值：V0→V1 为 u，V0→V3 为 v；对 8 个分量（xyz/uv/normal）一起插值 */
    private static float[] quadAt(float[] a, int o, float u, float v) {
        float[] out = new float[8];
        for (int k = 0; k < 8; k++) {
            float e0 = a[o + k] * (1f - u) + a[o + 8 + k] * u;        // v=0 边：V0 → V1
            float e1 = a[o + 24 + k] * (1f - u) + a[o + 16 + k] * u;  // v=1 边：V3 → V2
            out[k] = e0 * (1f - v) + e1 * v;
        }
        return out;
    }

    private static RenderType cut(ResourceLocation tex) {
        return CUT.computeIfAbsent(tex, RenderType::entityCutoutNoCull);
    }

    private static void vtx(PoseStack.Pose p, VertexConsumer vc, float x, float y, float z, float u, float v,
                            float nx, float ny, float nz, int light) {
        vc.vertex(p.pose(), x, y, z).color(1f, 1f, 1f, 1f).uv(u, v)
                .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
    }

    // 抓拍牌盒体/竖杆/扣件辅助（照 TrafficLightRenderer）

    private static void quadLit(PoseStack.Pose p, VertexConsumer vc,
                                float ax, float ay, float az, float bx, float by, float bz,
                                float cx, float cy, float cz, float dx, float dy, float dz,
                                float nx, float ny, float nz, int light) {
        vtx(p, vc, ax, ay, az, 0f, 0f, nx, ny, nz, light);
        vtx(p, vc, bx, by, bz, 1f, 0f, nx, ny, nz, light);
        vtx(p, vc, cx, cy, cz, 1f, 1f, nx, ny, nz, light);
        vtx(p, vc, dx, dy, dz, 0f, 1f, nx, ny, nz, light);
    }

    private static void boxLit(PoseStack.Pose p, VertexConsumer vc,
                               float x0, float y0, float z0, float x1, float y1, float z1, int light) {
        quadLit(p, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, light);
        quadLit(p, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, light);
        quadLit(p, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, light);
        quadLit(p, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, light);
        quadLit(p, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, light);
        quadLit(p, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, light);
    }

    private static void boxLitNoFront(PoseStack.Pose p, VertexConsumer vc,
                                      float x0, float y0, float z0, float x1, float y1, float z1, int light) {
        quadLit(p, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, light);
        quadLit(p, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, light);
        quadLit(p, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, light);
        quadLit(p, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, light);
        quadLit(p, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, light);
    }

    /** 沿 X 的圆台（中心轴在本地 Y=yc / Z=0），x0 → x1 */
    private static void coneX(PoseStack.Pose p, VertexConsumer vc, float x0, float x1, float yc,
                              float r0, float r1, int light) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES, a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float u0 = i / (float) SIDES, u1 = (i + 1) / (float) SIDES;
            vtx(p, vc, x0, yc + r0 * c0, r0 * s0, u0, 0f, 0f, c0, s0, light);
            vtx(p, vc, x1, yc + r1 * c0, r1 * s0, u0, 1f, 0f, c0, s0, light);
            vtx(p, vc, x1, yc + r1 * c1, r1 * s1, u1, 1f, 0f, c1, s1, light);
            vtx(p, vc, x0, yc + r0 * c1, r0 * s1, u1, 0f, 0f, c1, s1, light);
        }
    }

    /** 沿 X 的环形端面（外径 rOut、内径 rIn） */
    private static void ringX(PoseStack.Pose p, VertexConsumer vc, float x, float yc,
                              float rIn, float rOut, float dirSign, int light) {
        float nx = dirSign;
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES, a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float iy0 = yc + rIn * c0, iz0 = rIn * s0, iy1 = yc + rIn * c1, iz1 = rIn * s1;
            float oy0 = yc + rOut * c0, oz0 = rOut * s0, oy1 = yc + rOut * c1, oz1 = rOut * s1;
            if (dirSign > 0) {
                vtx(p, vc, x, iy0, iz0, 0f, 0f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy0, oz0, 1f, 0f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy1, oz1, 1f, 1f, nx, 0f, 0f, light);
                vtx(p, vc, x, iy1, iz1, 0f, 1f, nx, 0f, 0f, light);
            } else {
                vtx(p, vc, x, iy0, iz0, 0f, 0f, nx, 0f, 0f, light);
                vtx(p, vc, x, iy1, iz1, 0f, 1f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy1, oz1, 1f, 1f, nx, 0f, 0f, light);
                vtx(p, vc, x, oy0, oz0, 1f, 0f, nx, 0f, 0f, light);
            }
        }
    }

    /** 贴图 → 顶点消费者：逐顶点回退走 RenderType，VBO 烘焙走按贴图分层的 BufferBuilder */
    interface Sink { VertexConsumer vc(ResourceLocation tex); }

    /** 单个扣件：套在横杆上的圆环（中心 x=xc、y=yc，套住半径 radius 的横杆；外径 radius×1.35 同灯杆） */
    private static void drawClamp(PoseStack pose, VertexConsumer vc, int light, float xc, float yc, float radius) {
        float collarR = radius * 1.35f;
        pose.pushPose();
        pose.translate(xc, yc, 0f);
        coneX(pose.last(), vc, -0.085f, 0.085f, 0f, collarR, collarR, light);
        ringX(pose.last(), vc, -0.085f, 0f, radius, collarR, -1f, light);
        ringX(pose.last(), vc, 0.085f, 0f, radius, collarR, 1f, light);
        pose.popPose();
    }

    /**
      * 海报牌挂件：竖杆数量照原海报牌（gen_sign_models 的 N=max(2,round(W))，从左沿+0.5 到右沿-0.5 等距），
      * 每根竖杆在上横杆（8.5）和下横杆（7.15）处各有一个扣件。
     */
    private static void drawPosterHanger(PoseStack pose, Sink sink, int light, float xc, float w, float h) {
        VertexConsumer vc = sink.vc(METAL);
        int n = Math.max(2, Math.round(w));
        float top = ARM_Y + h * 0.5f, bot = ARM_Y - h * 0.5f;
        for (int i = 0; i < n; i++) {
            float cx = xc - w * 0.5f + 0.5f + i * (w - 1f) / (n - 1f);
            // 竖杆：贴在横杆 +Z 面（同 drawSignPlate 的 barZ）
            pose.pushPose();
            pose.translate(cx, 0f, ARM_RADIUS + BAR_HALF_T);
            boxLit(pose.last(), vc, -BAR_HALF_W, bot, -BAR_HALF_T, BAR_HALF_W, top, BAR_HALF_T, light);
            pose.popPose();
            drawClamp(pose, vc, light, cx, ARM_Y, ARM_RADIUS);          // 上横杆扣件
            drawClamp(pose, vc, light, cx, CHORD_Y, CHORD_RADIUS);      // 下横杆扣件
        }
    }

    /** 违法抓拍牌：照灯杆 drawSignPlate，只扣在龙门架下横杆（CHORD_Y / CHORD_RADIUS）上：一根竖杆 + 一个扣件 */
    private static void drawCaptureHanger(PoseStack pose, Sink sink, int light, float xc) {
        VertexConsumer vc = sink.vc(METAL);
        float top = CHORD_Y + CAPTURE_H * 0.5f, bot = CHORD_Y - CAPTURE_H * 0.5f;
        pose.pushPose();
        pose.translate(xc, 0f, CHORD_RADIUS + BAR_HALF_T);
        boxLit(pose.last(), vc, -BAR_HALF_W, bot, -BAR_HALF_T, BAR_HALF_W, top, BAR_HALF_T, light);
        pose.popPose();
        drawClamp(pose, vc, light, xc, CHORD_Y, CHORD_RADIUS);
    }

    @Override
    public void render(GantryBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buf, int light, int overlay) {
        SignLodIndex.remember(be, SignLodIndex.Kind.GANTRY, be.getFacing(), 0, be.getArmLength());
        if (SignLodRenderer.outside(be.getBlockPos())) return;
        NearLodTracker.mark(NearLodTracker.Kind.GANTRY, be.getBlockPos());
        ensure();
        // VBO 优化（与红绿灯灯箱同一套）：静态 VertexBuffer + 帧末 drawWithShader(pose, proj, shader)。
        // 返回 true = 本帧已登记/烘焙到 VBO；失败或不可用则走下面原来的逐顶点渲染。
        if (GantryVbo.trySubmit(be, light, pose.last().pose())) return;
        Direction dir = be.getBlockState().getValue(com.hzy.lupai.block.GantryBlock.FACING);
        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        // 龙门架应生成到玩家左边：在通用朝向上再转 180°
        pose.mulPose(Axis.YP.rotationDegrees(180f - dir.toYRot() + 180f));
        buildBody(be, pose, light, tex -> buf.getBuffer(cut(tex)));
        pose.popPose();
    }

    /** 绘制主体（pose 已 translate(0.5)+rotateY）：逐顶点回退与 VBO 烘焙共用同一份几何 */
    static void buildBody(GantryBlockEntity be, PoseStack pose, int light, Sink sink) {
        int len = be.getArmLength();
        PoseStack.Pose p = pose.last();

        // 骨架（gantry.json）
        float f = (len + 0.9f) / 9.9f;
        float dx = Math.max(0f, len - 9f);
        float dxFar = -(len - 9f);
        float kArm = (10.38f + dx) / 10.38f;
        if (ELEMS != null) {
            VertexConsumer vc = sink.vc(METAL);
            for (Elem e : ELEMS) {
                String nm = e.name;
                float[] a = e.v;
                boolean far = "pole_far_shaft".equals(nm) || "brace_far".equals(nm);
                boolean collar = "collar_near".equals(nm);
                float cxEl = 0;
                if (collar) { float mn = 1e9f; for (int i2 = 0; i2 < a.length; i2 += 8) mn = Math.min(mn, a[i2]); cxEl = mn; }
                boolean collarFar = collar && cxEl < -5f;
                if ("truss_vertical".equals(nm)) {
                    drawElem(p, vc, a, 0f, 1f, light);
                    int k = len > 9 ? (int) Math.floor((1.56f + dx) / 1.6f) : 0;
                    for (int j2 = 1; j2 <= k; j2++) drawElem(p, vc, a, -1.6f * j2, 1f, light);
                } else if ("truss_diagonal".equals(nm)) {
                    drawElem(p, vc, a, 0f, 1f, light);
                    int k = len > 9 ? (int) Math.floor((1.58f + dx) / 3.2f) : 0;
                    for (int j2 = 1; j2 <= k; j2++) drawElem(p, vc, a, -3.2f * j2, 1f, light);
                } else if ("arm".equals(nm) || "chord_lower".equals(nm)) {
                    if (len > 9) drawElem(p, vc, a, 0.24f * (1f - kArm), kArm, light);
                    else drawElem(p, vc, a, 0f, f, light);
                } else if (far || collarFar) {
                    drawElem(p, vc, a, dxFar, 1f, light);
                } else if ("pole_near_shaft".equals(nm) || collar) {
                    drawElem(p, vc, a, 0f, 1f, light);
                } else {
                    drawElem(p, vc, a, 0f, f, light);
                }
            }
        }

        // 槽位标牌：位置固定在槽位中心（与灯杆一致，不随牌宽移动）
        int nslots = slotCount(len);
        for (int i = 0; i < nslots; i++) {
            int kind = be.getKind(i);
            if (kind == GantryBlockEntity.KIND_EMPTY) continue;
            boolean cap = kind == GantryBlockEntity.KIND_CAPTURE;
            int sz = Math.min(Math.max(0, be.getSize(i)), GantryBlockEntity.SIZES.length - 1);
            float w = cap ? CAPTURE_W : PLATE_W[sz];
            float h = cap ? CAPTURE_H : PLATE_H[sz];
            float xc = slotCenterX(len, i);

            if (cap) {
                // 违法抓拍牌：照 drawSignPlate，扣在下面那根横杆（7.15）上
                drawCaptureHanger(pose, sink, light, xc);
                float halfT = CAPTURE_HALF_T;
                float zC = Math.max(CHORD_RADIUS + BAR_HALF_T * 2f + halfT, CHORD_RADIUS * 1.35f + halfT + 0.008f);
                pose.pushPose();
                pose.translate(xc, CHORD_Y, zC);
                PoseStack.Pose pp = pose.last();
                VertexConsumer vcp = sink.vc(METAL_PLATE);
                boxLitNoFront(pp, vcp, -w * 0.5f, -h * 0.5f, -halfT, w * 0.5f, h * 0.5f, halfT, light);
                VertexConsumer vct = sink.vc(CAPTURE);
                float zFace = halfT;
                vtx(pp, vct, -w * 0.5f, -h * 0.5f, zFace, 0f, 1f, 0f, 0f, 1f, light);
                vtx(pp, vct, w * 0.5f, -h * 0.5f, zFace, 1f, 1f, 0f, 0f, 1f, light);
                vtx(pp, vct, w * 0.5f, h * 0.5f, zFace, 1f, 0f, 0f, 0f, 1f, light);
                vtx(pp, vct, -w * 0.5f, h * 0.5f, zFace, 0f, 0f, 0f, 0f, 1f, light);
                pose.popPose();
            } else {
                // 多根竖杆 + 上下横杆各一个扣件
                drawPosterHanger(pose, sink, light, xc, w, h);
                // 海报牌：独立 OBJ 牌体（正面 m_panel，侧/背 m_metal）
                ObjModel model = PLATES != null ? PLATES[sz] : null;
                if (model != null && TrafficLightRenderer.shadowPassNow()) model = shadowSub(model);
                if (model != null) {
                    String name = be.getPosterName(i);
                    ResourceLocation ptex = posterFaceTex(be, i, name, w, h);
                    if (ptex == null) ptex = pendingPosterFallback();
                    final ResourceLocation tex = ptex;
                    pose.pushPose();
                    pose.translate(xc, 0f, POSTER_Z_SHIFT);
                    model.feedWorldFiltered(sink.vc(tex), pose.last().pose(), light, 1f, 1f, 1f, 1f,
                            mat -> mat == null || !mat.contains("metal"));
                    model.feedWorldFiltered(sink.vc(METAL_PLATE), pose.last().pose(), light, 1f, 1f, 1f, 1f,
                            mat -> mat != null && mat.contains("metal"));
                    pose.popPose();
                }
                // 出口编号小牌（右上 / 左上）
                if (kind == GantryBlockEntity.KIND_POSTER_EXIT) {
                    renderExit(pose, sink, light, be, i, be.getExitCode(i), be.getExitCorner(i), xc, w, h);
                }
            }
        }
    }

    /** 渲染距离随玩家视距（与灯杆同口径）：BlockEntityRenderer 默认 64 格是写死的，超过就整块不画。 */
    @Override
    public int getViewDistance() {
        try {
            return (int) Math.max(512.0, SignRenderer.viewDistanceBlocks() * 2.0);
        } catch (Throwable t) {
            return 512;
        }
    }

    /** 出口编号小牌：照 SignRenderer.renderExitSide（exit_badge.obj + exit_rib.obj + 牌宽×0.378，立牌顶） */
    private static void renderExit(PoseStack pose, Sink sink, int light, GantryBlockEntity be, int slot,
                                   String codeRaw, int corner, float xc, float w, float h) {
        if (codeRaw == null) return;
        String code = codeRaw.trim();
        if (code.isEmpty() || exitBadgeModel == null) return;
        ObjModel badgeM = TrafficLightRenderer.shadowPassNow() ? shadowSub(exitBadgeModel) : exitBadgeModel;
        ObjModel ribM = TrafficLightRenderer.shadowPassNow() ? shadowSub(exitRibModel) : exitRibModel;
        float bw = Math.max(w, h * 1.5f) * EXIT_BADGE_W_RATIO;   // 不随牌面变窄而缩小：按 6:4 宽度参考
        float bh = bw * 0.5f;
        float topY = ARM_Y + h * 0.5f;
        float x0 = corner == 1 ? (xc - w * 0.5f) : (xc + w * 0.5f - bw);
        ResourceLocation tex = exitFaceTex(be, slot, codeRaw);
        if (tex != null) {
            pose.pushPose();
            pose.translate(x0, topY, 0.20f + POSTER_Z_SHIFT);
            pose.scale(bw / 2f, bh, 1f);        // exit_badge.obj 是 2.0 × 1.0
            badgeM.feedWorldFiltered(sink.vc(tex), pose.last().pose(), light, 1f, 1f, 1f, 1f,
                    mat -> mat == null || !mat.contains("metal"));
            badgeM.feedWorldFiltered(sink.vc(METAL_PLATE), pose.last().pose(), light, 1f, 1f, 1f, 1f,
                    mat -> mat != null && mat.contains("metal"));
            pose.popPose();
        }
        // 竖杆延伸：小牌范围盖住的竖杆才延伸（照 SignRenderer.renderExitSide）
        if (ribM != null) {
            int n = Math.max(2, Math.round(w));
            float ribTop = topY - 0.05f;
            float len = topY + bh - ribTop;
            if (len > 0.01f) {
                for (int i = 0; i < n; i++) {
                    float cx = xc - w * 0.5f + 0.5f + i * (w - 1f) / (n - 1);
                    if (cx < x0 - 0.05f || cx > x0 + bw + 0.05f) continue;
                    pose.pushPose();
                    pose.translate(cx, ribTop, POSTER_Z_SHIFT);
                    pose.scale(1f, len, 1f);
                    ribM.feedWorldFiltered(sink.vc(METAL_PLATE), pose.last().pose(), light, 1f, 1f, 1f, 1f, null);
                    pose.popPose();
                }
            }
        }
    }

    /** 海报牌面贴图：按文件名 + 物理宽高生成/缓存（与路牌海报牌共用 SignDataProvider） */
    static ResourceLocation posterFaceTex(GantryBlockEntity be, int slot, String name, float w, float h) {
        ResourceLocation base = livePoster(be.getBlockPos(), slot);
        if (base == null) base = posterTex(name, w, h);
        return base == null ? null : PlateFinish.face(be, slot, base);
    }

    static ResourceLocation exitFaceTex(GantryBlockEntity be, int slot, String codeRaw) {
        if (codeRaw == null) return null;
        String code = codeRaw.trim();
        if (code.isEmpty()) return null;
        ResourceLocation base = exitTex(code);
        return base == null ? null : PlateFinish.face(be, 100 + slot, base);
    }

    static ResourceLocation posterTex(String name, float w, float h) {
        String key = "gantry|poster|" + com.hzy.lupai.poster.PosterLibrary.revision() + "|" + (name == null ? "" : name)
                + "|" + w + "x" + h;
        ResourceLocation loc = TEXC.get(key);
        if (loc != null) return loc;
        try {
            BufferedImage img = SignDataProvider.posterTextureFor(name, w / h);
            if (img == null) return null;
            loc = upload(key, img);
            if (loc != null) TEXC.put(key, loc);
            return loc;
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 龙门架海报贴图失败: {}", t.toString());
            return null;
        }
    }

    private static ResourceLocation pendingPosterFallback() {
        ResourceLocation old = TEXC.get("__pending_blank");
        if (old != null) return old;
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(new java.awt.Color(0x1B4EA9)); g.fillRect(0, 0, 64, 64);
        g.dispose();
        ResourceLocation loc = upload("__pending_blank", img);
        if (loc != null) TEXC.put("__pending_blank", loc);
        return loc;
    }

    /** 出口编号贴图：SignDataProvider.exitBadgeTextureFor（同一套底图 + B 型交通字体 + 安全区） */
    static ResourceLocation exitTex(String code) {
        String key = "gantry|exit|" + code;
        ResourceLocation loc = TEXC.get(key);
        if (loc != null) return loc;
        try {
            BufferedImage img = SignDataProvider.exitBadgeTextureFor(code);
            if (img == null) return null;
            loc = upload(key, img);
            if (loc != null) TEXC.put(key, loc);
            return loc;
        } catch (Throwable t) {
            return null;
        }
    }

    static ResourceLocation upload(String key, BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int argb = img.getRGB(x, y);
            int a = (argb >>> 24) & 0xFF, r = (argb >> 16) & 0xFF, gg = (argb >> 8) & 0xFF, b = argb & 0xFF;
            ni.setPixelRGBA(x, y, (a << 24) | (b << 16) | (gg << 8) | r);
        }
        ResourceLocation loc = new ResourceLocation(Lupai.MOD_ID, "gantry_dyn_" + (texSeq++));
        Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(ni));
        return loc;
    }
}
