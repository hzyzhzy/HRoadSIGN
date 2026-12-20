package com.hzy.lupai.client;

import net.minecraft.core.BlockPos;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
  * 路牌（small / big / poster / poster2）的静态 VBO 优化 —— 与红绿灯灯箱 VBO、装饰 VBO 同一套：
  * <ul>
  * <li>整块牌（主模型 + 出口编号小牌 exit_badge + 竖杆延伸 exit_rib）按方块本地空间烘成若干层
  * （每张贴图一个 {@link VertexBuffer}，Usage.STATIC）：面板、右面板、金属件、出口编号牌；</li>
  * <li>BER 里只登记本帧 BER 的 pose 矩阵（view × 方块）；帧末 AFTER_BLOCK_ENTITIES 由
  * {@link #drawPending()} 统一 drawWithShader(pose, proj, shader)（与红绿灯 drawPendingBodies 同路）；</li>
  * <li>签名 = 模型对象 + 朝向 + 光照 + 面板贴图 RL + 比例 + 出口编号/位置/出口贴图 RL；换了图/改了字/改了比例
  * 只重建这一块牌；换世界或开关光影全部作废；每帧清队列防重影；</li>
  * <li>异常把 disabled 置 true，{@link SignRenderer} 自动回退原来的逐顶点渲染。</li>
  * </ul>
 */
public final class SignVbo {

    private static final class Layer {
        VertexBuffer vbo;
        int verts;
        ResourceLocation tex;
    }

    private static final class Inst {
        long sig;
        Layer[] layers = new Layer[0];
        long lastSeen;
        // 组 VBO 重建需要重新按世界坐标烘焙同一块牌，参数在登记时留存
        SignBlockEntity be;
        ObjModel model;
        ResourceLocation panelLoc, panelLocR, tex0, tex1;
        boolean poster2Kind, posterKind;
        int light, facing, ratioL, ratioR;
    }

    private static final Map<Long, Inst> CACHE = new HashMap<>();
    private static final HashSet<Long> SEEN = new HashSet<>();
    private static final Map<ResourceLocation, RenderType> RT = new HashMap<>();
    private static boolean disabled;
    private static Object lastLevel;
    private static boolean lastIris;
    private static long frameNo;
    private static boolean loggedBake, loggedDraw;
    // 光影模式：世界级组合批（与 DecorVbo 同思路）——同贴图的静态层跨方块合并进组 VBO，脏了才重建
    private static final class Group {
        ResourceLocation tex;
        VertexBuffer vbo;
        int verts;
        float minX, minY, minZ, maxX, maxY, maxZ;   // 世界 AABB（保守外扩），用于视锥剔除
    }
    private static final Map<String, Group> GROUPS = new LinkedHashMap<>();
    private static final float[] FRUSTUM = new float[24];
    private static boolean haveFrustum;
    private static long groupVisibleSum, groupStatMs;

    /** 由 proj × (FRAME_VIEW × T(−cam)) 提取 6 个视锥平面（Gribb-Hartmann，内部 a·x+b·y+c·z+d ≥ 0） */
    private static void buildFrustum(Matrix4f proj) {
        var cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Matrix4f m = new Matrix4f(proj);
        m.mul(FRAME_VIEW);
        m.translate((float) -cam.x, (float) -cam.y, (float) -cam.z);
        // JOML mXY = 列 X 行 Y；裁剪空间 v' = M × v，行向量的组合给出六个裁剪平面
        float r00 = m.m00(), r10 = m.m10(), r20 = m.m20(), r30 = m.m30();
        float r01 = m.m01(), r11 = m.m11(), r21 = m.m21(), r31 = m.m31();
        float r02 = m.m02(), r12 = m.m12(), r22 = m.m22(), r32 = m.m32();
        float r03 = m.m03(), r13 = m.m13(), r23 = m.m23(), r33 = m.m33();
        setPlane(0, r03 + r00, r13 + r10, r23 + r20, r33 + r30);   // left：   w + x ≥ 0
        setPlane(1, r03 - r00, r13 - r10, r23 - r20, r33 - r30);   // right：  w − x ≥ 0
        setPlane(2, r03 + r01, r13 + r11, r23 + r21, r33 + r31);   // bottom： w + y ≥ 0
        setPlane(3, r03 - r01, r13 - r11, r23 - r21, r33 - r31);   // top：    w − y ≥ 0
        setPlane(4, r03 + r02, r13 + r12, r23 + r22, r33 + r32);   // near：   w + z ≥ 0
        setPlane(5, r03 - r02, r13 - r12, r23 - r22, r33 - r32);   // far：    w − z ≥ 0
        haveFrustum = true;
    }

    private static void setPlane(int i, float a, float b, float c, float d) {
        int o = i * 4;
        FRUSTUM[o] = a; FRUSTUM[o + 1] = b; FRUSTUM[o + 2] = c; FRUSTUM[o + 3] = d;
    }

    /** 保守 AABB 视锥测试：六个平面都判在外侧才剔除；贴近平面的保留 */
    private static boolean aabbVisible(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        if (!haveFrustum) return true;
        for (int i = 0; i < 6; i++) {
            int o = i * 4;
            float a = FRUSTUM[o], b = FRUSTUM[o + 1], c = FRUSTUM[o + 2], d = FRUSTUM[o + 3];
            float px = a >= 0 ? maxX : minX;
            float py = b >= 0 ? maxY : minY;
            float pz = c >= 0 ? maxZ : minZ;
            if (a * px + b * py + c * pz + d < 0f) return false;
        }
        return true;
    }
    private static final Matrix4f FRAME_VIEW = new Matrix4f();
    private static boolean gDirty = true, frameViewSet, loggedGroupDraw;
    private static int groupFrames;
    private static long groupDraws;

    private SignVbo() {
    }

    public static boolean isDisabled() { return disabled; }

    private static long mix(long h, long v) {
        return (h ^ v) * 1099511628211L;
    }

    /**
      * BER 里调用（必须在 pose.pushPose()/translate/rotate 之前，传 BER 的原始 pose）。
      * 返回 true = 已接管（不要走逐顶点），false = 走原来的逐顶点渲染。
     */
    public static boolean trySubmit(SignBlockEntity be, int light, PoseStack poseStack,
                                    ObjModel model, ResourceLocation panelLoc, ResourceLocation panelLocR,
                                    boolean poster2Kind, boolean posterKind, int facing, int ratioL, int ratioR) {
        if (disabled) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        try {
            // 换世界 / 开关光影（GL 上下文重建，旧 VBO 失效）
            boolean iris = TrafficLightRenderer.irisInUse();
            if (mc.level != lastLevel || iris != lastIris) {
                lastLevel = mc.level;
                lastIris = iris;
                clearAll();
            }
            // 光影 shadow pass（正交投影 m00≈0.008）：不接管，走原逐顶点路径，让 Iris 正常烘焙影子
            if (TrafficLightRenderer.shadowPassNow()) return false;

            long key = be.getBlockPos().asLong();
            if (!SEEN.add(key)) return true;   // 同一帧多 pass 只登记一次
            if (!frameViewSet) {
                FRAME_VIEW.set(poseStack.last().pose());
                BlockPos bp0 = be.getBlockPos();
                FRAME_VIEW.translate(-bp0.getX(), -bp0.getY(), -bp0.getZ());
                frameViewSet = true;
            }

            ResourceLocation tex0 = null, tex1 = null;
            if (posterKind || poster2Kind) {
                String c0 = be.getExitCode();
                if (c0 != null && !c0.trim().isEmpty() && SignRenderer.exitBadgeModel != null) {
                    tex0 = SignRenderer.exitBadgeTex(be, 0, c0.trim());
                }
                if (poster2Kind) {
                    String c1 = be.getExitCode2();
                    if (c1 != null && !c1.trim().isEmpty() && SignRenderer.exitBadgeModel != null) {
                        tex1 = SignRenderer.exitBadgeTex(be, 1, c1.trim());
                    }
                }
            }
            long sig = 1469598103934665603L;
            sig = mix(sig, System.identityHashCode(model));
            sig = mix(sig, facing);
            sig = mix(sig, light);
            sig = mix(sig, panelLoc == null ? 0 : panelLoc.hashCode());
            sig = mix(sig, panelLocR == null ? 0 : panelLocR.hashCode());
            sig = mix(sig, (poster2Kind ? 1 : 0) + (posterKind ? 2 : 0));
            sig = mix(sig, ratioL * 4L + ratioR);
            sig = mix(sig, be.getExitCode().hashCode());
            sig = mix(sig, be.getExitCode2().hashCode());
            sig = mix(sig, be.getExitCorner() + be.getExitCorner2() * 2L);
            sig = mix(sig, tex0 == null ? 0 : tex0.hashCode());
            sig = mix(sig, tex1 == null ? 0 : tex1.hashCode());

            Inst inst = CACHE.get(key);
            if (inst == null || inst.sig != sig) {
                Inst fresh = new Inst();
                fresh.sig = sig;
                fresh.be = be; fresh.model = model; fresh.panelLoc = panelLoc; fresh.panelLocR = panelLocR;
                fresh.tex0 = tex0; fresh.tex1 = tex1; fresh.poster2Kind = poster2Kind; fresh.posterKind = posterKind;
                fresh.light = light; fresh.facing = facing; fresh.ratioL = ratioL; fresh.ratioR = ratioR;
                gDirty = true;
                Inst old = CACHE.put(key, inst = fresh);
                if (old != null) closeLayers(old);
            }
            inst.lastSeen = frameNo;
            return true;
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 路牌 VBO 烘焙失败，回退逐顶点渲染: {}", t.toString());
            return false;
        }
    }

    private static BufferBuilder bb(Map<String, BufferBuilder> bufs, String prefix, ResourceLocation tex) {
        String key = prefix + "|" + tex;
        return bufs.computeIfAbsent(key, k -> {
            BufferBuilder b = new BufferBuilder(1 << 15);
            b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            return b;
        });
    }

    /** 把一块牌的完整几何烘成若干层（按贴图分 VBO） */
    /** 写一块牌的几何到按贴图分的 BufferBuilder；origin=null 本地（无光影 per-BE），非 null 世界坐标（光影组 VBO） */
    private static void emitGeometry(Map<String, BufferBuilder> bufs, String prefix, Matrix4f origin,
                                     SignBlockEntity be, int light, ObjModel model, ResourceLocation panelLoc,
                                     ResourceLocation panelLocR, boolean poster2Kind, boolean posterKind, int facing,
                                     int ratioL, int ratioR, ResourceLocation tex0, ResourceLocation tex1) {
        Matrix4f base = origin == null ? new Matrix4f() : new Matrix4f(origin);
        base.translate(0.5f, 0.0f, 0.5f);
        base.rotateY((float) Math.toRadians(180f - facing * 90f));
        // 主模型：m_metal → metal.png；m_panel_r → 右面板贴图；其余（m_panel）→ 左面板贴图
        model.feedWorldFiltered(bb(bufs, prefix, SignRenderer.METAL_TEX), base, light, 1f, 1f, 1f, 1f,
                mat -> mat != null && mat.contains("metal"));
        model.feedWorldFiltered(bb(bufs, prefix, panelLoc), base, light, 1f, 1f, 1f, 1f,
                mat -> mat == null || (!mat.contains("metal") && !mat.contains("panel_r")));
        if (poster2Kind) {
            model.feedWorldFiltered(bb(bufs, prefix, panelLocR), base, light, 1f, 1f, 1f, 1f,
                    mat -> mat != null && !mat.contains("metal") && mat.contains("panel_r"));
        }

        // 出口编号小牌（立在牌顶）+ 竖杆延伸：与 SignRenderer.renderExitSide 同几何同材质
        if (poster2Kind) {
            float wl = (float) (4.0 * SignBlockEntity.ratioWH(ratioL));
            float wr = (float) (4.0 * SignBlockEntity.ratioWH(ratioR));
            exitInto(bufs, prefix, base, light, be, 0, -1.25f - wl, -1.25f, tex0);
            exitInto(bufs, prefix, base, light, be, 1, 1.25f, 1.25f + wr, tex1);
        } else if (posterKind) {
            float wl = (float) (4.0 * SignBlockEntity.ratioWH(ratioL));
            exitInto(bufs, prefix, base, light, be, 0, -0.75f - wl, -0.75f, tex0);
        }
    }

    private static void exitInto(Map<String, BufferBuilder> bufs, String prefix, Matrix4f base, int light,
                                 SignBlockEntity be, int side, float panelLeft, float panelRight, ResourceLocation tex) {
        String code = side == 1 ? be.getExitCode2() : be.getExitCode();
        if (code == null) return;
        code = code.trim();
        if (code.isEmpty() || SignRenderer.exitBadgeModel == null) return;
        int corner = side == 1 ? be.getExitCorner2() : be.getExitCorner();
        float W = panelRight - panelLeft;
        float bw = Math.max(W, 6.0f) * SignRenderer.EXIT_BADGE_W_RATIO;   // 6:4 参考宽：双面牌左右两侧宽度不同也保持同样大小
        float bh = bw * 0.5f;
        float y0 = SignRenderer.EXIT_PANEL_TOP;
        float y1 = y0 + bh;
        float x0 = corner == 1 ? panelLeft : (panelRight - bw);
        if (tex != null) {
            Matrix4f m = new Matrix4f(base);
            m.translate(x0, y0, 0.20f);
            m.scale(bw / 2f, bh, 1f);
            SignRenderer.exitBadgeModel.feedWorldFiltered(bb(bufs, prefix, tex), m, light, 1f, 1f, 1f, 1f,
                    mat -> mat == null || !mat.contains("metal"));
            SignRenderer.exitBadgeModel.feedWorldFiltered(bb(bufs, prefix, SignRenderer.METAL_TEX), m, light, 1f, 1f, 1f, 1f,
                    mat -> mat != null && mat.contains("metal"));
        }
        if (SignRenderer.exitRibModel != null) {
            int n = Math.max(2, Math.round(W));
            float len = y1 - SignRenderer.EXIT_RIB_TOP;
            if (len > 0.01f) {
                for (int i = 0; i < n; i++) {
                    float cx = panelLeft + 0.5f + i * (W - 1f) / (n - 1);
                    if (cx < x0 - 0.05f || cx > x0 + bw + 0.05f) continue;
                    Matrix4f mr = new Matrix4f(base);
                    mr.translate(cx, SignRenderer.EXIT_RIB_TOP, 0f);
                    mr.scale(1f, len, 1f);
                    SignRenderer.exitRibModel.feedWorldFiltered(bb(bufs, prefix, SignRenderer.METAL_TEX), mr, light, 1f, 1f, 1f, 1f, null);
                }
            }
        }
    }

    /** 光影模式：把全部已登记方块按世界坐标重新烘进按贴图分组的组 VBO（只在脏时重建） */
    /** 把全部已登记方块按世界坐标烘进「贴图 × 区块」组 VBO（只在脏时重建），每组记录保守世界 AABB 供视锥剔除 */
    private static void rebuildGroups() {
        LinkedHashMap<String, BufferBuilder> bufs = new LinkedHashMap<>();
        LinkedHashMap<String, float[]> boxOf = new LinkedHashMap<>();
        int nc = 0;
        for (Inst ins : CACHE.values()) {
            if (ins.be == null) continue;
            int px = ins.be.getBlockPos().getX(), py = ins.be.getBlockPos().getY(), pz = ins.be.getBlockPos().getZ();
            String prefix = "c" + (px >> 4) + "_" + (pz >> 4);
                        emitGeometry(bufs, prefix, new Matrix4f().translation(px, py, pz), ins.be, ins.light, ins.model,
                    ins.panelLoc, ins.panelLocR, ins.poster2Kind, ins.posterKind, ins.facing, ins.ratioL, ins.ratioR, ins.tex0, ins.tex1);
            float[] b = boxOf.computeIfAbsent(prefix, k -> new float[]{Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE});
            float bx0 = px - 1f, by0 = py + 0f, bz0 = pz - 1f;
            float bx1 = px + 1f + 1f, by1 = py + 5f, bz1 = pz + 1f + 1f;
            if (bx0 < b[0]) b[0] = bx0;
            if (by0 < b[1]) b[1] = by0;
            if (bz0 < b[2]) b[2] = bz0;
            if (bx1 > b[3]) b[3] = bx1;
            if (by1 > b[4]) b[4] = by1;
            if (bz1 > b[5]) b[5] = bz1;
            nc++;
        }
        // 该区块内每个实际用到的贴图桶也记上同一份 AABB（贴图名从桶 key 取）
        LinkedHashMap<String, float[]> bucketBox = new LinkedHashMap<>();
        for (String k : bufs.keySet()) {
            int bar = k.indexOf('|');
            float[] b = boxOf.get(k.substring(0, bar));
            if (b != null) bucketBox.put(k, b);
        }
        for (Group g : GROUPS.values()) {
            if (g.vbo != null) { try { g.vbo.close(); } catch (Throwable ignored) { } }
        }
        GROUPS.clear();
        for (var en : bufs.entrySet()) {
            BufferBuilder.RenderedBuffer rb = en.getValue().end();
            if (rb == null || rb.isEmpty()) { if (rb != null) rb.release(); continue; }
            int n = rb.drawState().vertexCount();
            if (n <= 0) { rb.release(); continue; }
            VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
            vbo.bind();
            vbo.upload(rb);
            VertexBuffer.unbind();
            Group g = new Group();
            String k = en.getKey();
            g.tex = new ResourceLocation(k.substring(k.indexOf('|') + 1));
            float[] bb = bucketBox.get(k);
            if (bb != null) { g.minX = bb[0]; g.minY = bb[1]; g.minZ = bb[2]; g.maxX = bb[3]; g.maxY = bb[4]; g.maxZ = bb[5]; }
            g.vbo = vbo;
            g.verts = n;
            GROUPS.put(k, g);
        }
        int tv = 0;
        for (Group g : GROUPS.values()) tv += g.verts;
        Lupai.LOG.info("[lupai] 路牌 VBO 世界组批重建: iris={} 组={} 顶点={} 实例={}", TrafficLightRenderer.irisInUse(), GROUPS.size(), tv, nc);
    }

    private static void closeLayers(Inst inst) {
        if (inst == null) return;
        for (Layer ly : inst.layers) {
            if (ly == null || ly.vbo == null) continue;
            try { ly.vbo.close(); } catch (Throwable ignored) { }
            ly.vbo = null;
        }
    }

    private static void clearAll() {
        for (Inst inst : CACHE.values()) closeLayers(inst);
        CACHE.clear();
        for (Group g : GROUPS.values()) {
            if (g.vbo != null) { try { g.vbo.close(); } catch (Throwable ignored) { } }
        }
        GROUPS.clear();
        gDirty = true;
        frameViewSet = false;
        SEEN.clear();
    }

    /**
      * 帧末统一绘制（AFTER_BLOCK_ENTITIES，与红绿灯 drawPendingBodies / DecorVbo.drawPending 同一处调用）。
     */
    public static void drawPending() {
        if (SEEN.isEmpty()) return;
        frameNo++;
        try {
            if (disabled) return;
            Matrix4f proj = RenderSystem.getProjectionMatrix();
            if (TrafficLightRenderer.shadowPassNow()) return;
            var shader = GameRenderer.getRendertypeEntityCutoutNoCullShader();
            if (shader == null) return;
            if (frameNo % 30 == 0) pruneMissing();
            if (gDirty) { rebuildGroups(); gDirty = false; }
            buildFrustum(proj);
            boolean iris = TrafficLightRenderer.irisInUse();
            int gd = 0;
            for (Group g : GROUPS.values()) {
                if (g.vbo == null || g.verts <= 0) continue;
                if (!aabbVisible(g.minX, g.minY, g.minZ, g.maxX, g.maxY, g.maxZ)) continue;
                RenderType rt = RT.computeIfAbsent(g.tex, RenderType::entityCutoutNoCull);
                rt.setupRenderState();
                RenderSystem.setShaderTexture(0, g.tex);
                g.vbo.bind();
                g.vbo.drawWithShader(FRAME_VIEW, proj, shader);
                VertexBuffer.unbind();
                rt.clearRenderState();
                gd++;
            }
            groupFrames++;
            groupDraws += gd;
            if (!loggedGroupDraw) {
                loggedGroupDraw = true;
                int tv = 0;
                for (Group g : GROUPS.values()) tv += g.verts;
                Lupai.LOG.info("[lupai] 路牌 VBO(世界组批) 绘制正常: iris={} 组={} 可见组={} 顶点={} 实例={}", iris, GROUPS.size(), gd, tv, CACHE.size());
            }
            groupVisibleSum += gd;
            long nowMs = System.currentTimeMillis();
            if (nowMs - groupStatMs >= 5000L) {
                int frames = Math.max(1, groupFrames);
                Lupai.LOG.info("[lupai] 路牌 VBO 世界组批 5s: iris={} frames={} 组={} 可见组/f={} draws/f={}", iris, frames, GROUPS.size(),
                        String.format("%.1f", groupVisibleSum / (double) frames), String.format("%.1f", groupDraws / (double) frames));
                groupFrames = 0; groupDraws = 0; groupVisibleSum = 0; groupStatMs = nowMs;
            }
            if (frameNo % 300 == 0) cleanup();
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 路牌 VBO 绘制失败，回退逐顶点渲染: {}", t.toString());
        } finally {
            SEEN.clear();
            frameViewSet = false;
        }
    }

    /** 方块被挖/替换后尽快从合批组剔除（每 30 帧查一次，避免组 VBO 残留旧牌的残影） */
    private static void pruneMissing() {
        if (CACHE.isEmpty()) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var it = CACHE.entrySet().iterator();
        boolean changed = false;
        while (it.hasNext()) {
            var en = it.next();
            Inst ins = en.getValue();
            if (ins.be == null || level.getBlockEntity(ins.be.getBlockPos()) != ins.be) {
                closeLayers(ins);
                it.remove();
                changed = true;
            }
        }
        if (changed) gDirty = true;
    }

    private static void cleanup() {
        var it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            if (frameNo - en.getValue().lastSeen > 600L) {
                closeLayers(en.getValue());
                it.remove();
                gDirty = true;
            }
        }
    }
}
