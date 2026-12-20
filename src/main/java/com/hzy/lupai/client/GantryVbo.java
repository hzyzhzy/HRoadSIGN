package com.hzy.lupai.client;

import net.minecraft.core.BlockPos;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.GantryBlockEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import com.mojang.math.Axis;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
  * 龙门架的静态 VBO 优化（与红绿灯灯箱 VBO / 装饰 VBO / 路牌 VBO 同一套）：
  * <ul>
  * <li>把整座龙门架（骨架 gantry.json + 槽位牌体/竖杆/扣件/出口牌 + 各槽动态牌面贴图）按方块本地空间
  * 烘成若干层（每张贴图一个 VertexBuffer，Usage.STATIC）；</li>
  * <li>BER 里只登记本帧 BER 的 pose 矩阵（view × 方块），帧末 AFTER_BLOCK_ENTITIES 由 drawPending()
  * 用 drawWithShader(pose, proj, shader) 统一绘制（红绿灯 drawPendingBodies 同路）；</li>
  * <li>签名 = 朝向 + 臂长 + 光照 + 每槽类型/尺寸/出口编号/位置/海报名 + 动态牌面 RL；臂长或任一槽变化只重建这一座；
  * 换世界或开关光影全部作废；每帧清队列防重影；</li>
  * <li>异常把 disabled 置 true，{@link GantryRenderer} 自动回退原来的逐顶点渲染。</li>
  * </ul>
 */
public final class GantryVbo {

    private static final class Layer {
        VertexBuffer vbo;
        int verts;
        ResourceLocation tex;
    }

    private static final class Inst {
        long sig;
        Layer[] layers = new Layer[0];
        long lastSeen;
        GantryBlockEntity be;
        int light;
    }

    private static final Map<Long, Inst> CACHE = new HashMap<>();
    private static final HashSet<Long> SEEN = new HashSet<>();
    private static final Map<ResourceLocation, RenderType> RT = new HashMap<>();
    private static boolean disabled;
    private static Object lastLevel;
    private static boolean lastIris;
    private static long frameNo;
    private static boolean loggedBake, loggedDraw;
    // 光影模式：世界级组合批（与 DecorVbo 同思路）——同贴图的静态层跨座合并进组 VBO，脏了才重建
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

    private GantryVbo() {
    }

    public static boolean isDisabled() { return disabled; }

    private static long mix(long h, long v) {
        return (h ^ v) * 1099511628211L;
    }

    /** 场景签名：任一影响几何/贴图/光照的字段变了就重建 */
    private static long signature(GantryBlockEntity be, int light) {
        long sig = 1469598103934665603L;
        sig = mix(sig, be.getFacing());
        sig = mix(sig, be.getArmLength());
        sig = mix(sig, light);
        int n = Math.min(GantryBlockEntity.MAX_SLOTS, be.getArmLength());
        for (int i = 0; i < n; i++) {
            int kind = be.getKind(i);
            if (kind == GantryBlockEntity.KIND_EMPTY) continue;
            sig = mix(sig, i * 8L + kind);
            if (kind == GantryBlockEntity.KIND_CAPTURE) continue;
            int sz = Math.min(Math.max(0, be.getSize(i)), GantryBlockEntity.SIZES.length - 1);
            float w = GantryRenderer.PLATE_W[sz], h = GantryRenderer.PLATE_H[sz];
            String name = be.getPosterName(i);
            sig = mix(sig, sz);
            sig = mix(sig, name.hashCode());
            ResourceLocation pt = GantryRenderer.posterTex(name, w, h);
            sig = mix(sig, pt == null ? 0 : pt.hashCode());
            if (kind == GantryBlockEntity.KIND_POSTER_EXIT) {
                String code = be.getExitCode(i);
                sig = mix(sig, be.getExitCorner(i));
                sig = mix(sig, code == null ? 0 : code.hashCode());
                String c = code == null ? "" : code.trim();
                ResourceLocation et = c.isEmpty() ? null : GantryRenderer.exitTex(c);
                sig = mix(sig, et == null ? 0 : et.hashCode());
            }
        }
        return sig;
    }

    /** BER 里调用：pose 是 BER 的原始 pose（view × 方块，尚未 translate(0.5)/rotate）。返回 true = 已接管 */
    public static boolean trySubmit(GantryBlockEntity be, int light, Matrix4f basePose) {
        if (disabled) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        try {
            boolean iris = TrafficLightRenderer.irisInUse();
            if (mc.level != lastLevel || iris != lastIris) {
                lastLevel = mc.level;
                lastIris = iris;
                clearAll();
            }
            // 光影 shadow pass（正交投影 m00≈0.008）：不接管，走原逐顶点路径，让 Iris 正常烘焙影子
            if (TrafficLightRenderer.shadowPassNow()) return false;
            long key = be.getBlockPos().asLong();
            if (!SEEN.add(key)) return true;
            if (!frameViewSet) {
                FRAME_VIEW.set(basePose);
                BlockPos bp0 = be.getBlockPos();
                FRAME_VIEW.translate(-bp0.getX(), -bp0.getY(), -bp0.getZ());
                frameViewSet = true;
            }

            GantryRenderer.ensure();
            long sig = signature(be, light);
            Inst inst = CACHE.get(key);
            if (inst == null || inst.sig != sig) {
                Inst fresh = new Inst();
                fresh.sig = sig;
                fresh.be = be; fresh.light = light;
                gDirty = true;
                Inst old = CACHE.put(key, inst = fresh);
                if (old != null) closeLayers(old);
            }
            inst.lastSeen = frameNo;
            return true;
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 龙门架 VBO 烘焙失败，回退逐顶点渲染: {}", t.toString());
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

    /** 写一座龙门架的几何到按贴图分的 BufferBuilder；origin=null 本地（无光影 per-BE），非 null 世界坐标（光影组 VBO） */
    private static void emitGeometry(GantryBlockEntity be, int light, Matrix4f origin, Map<String, BufferBuilder> bufs, String prefix) {
        PoseStack local = new PoseStack();
        if (origin != null) local.mulPoseMatrix(origin);
        local.translate(0.5f, 0.0f, 0.5f);
        Direction dir = be.getBlockState().getValue(com.hzy.lupai.block.GantryBlock.FACING);
        local.mulPose(Axis.YP.rotationDegrees(180f - dir.toYRot() + 180f));
        GantryRenderer.buildBody(be, local, light, tex -> bb(bufs, prefix, tex));
    }

    /** 光影模式：把全部已登记龙门架按世界坐标重新烘进按贴图分组的组 VBO（只在脏时重建） */
    /** 把全部已登记方块按世界坐标烘进「贴图 × 区块」组 VBO（只在脏时重建），每组记录保守世界 AABB 供视锥剔除 */
    private static void rebuildGroups() {
        LinkedHashMap<String, BufferBuilder> bufs = new LinkedHashMap<>();
        LinkedHashMap<String, float[]> boxOf = new LinkedHashMap<>();
        int nc = 0;
        for (Inst ins : CACHE.values()) {
            if (ins.be == null) continue;
            int px = ins.be.getBlockPos().getX(), py = ins.be.getBlockPos().getY(), pz = ins.be.getBlockPos().getZ();
            String prefix = "c" + (px >> 4) + "_" + (pz >> 4);
                        emitGeometry(ins.be, ins.light, new Matrix4f().translation(px, py, pz), bufs, prefix);
            float[] b = boxOf.computeIfAbsent(prefix, k -> new float[]{Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE});
            float bx0 = px - 3f, by0 = py + -1f, bz0 = pz - 3f;
            float bx1 = px + 1f + 3f, by1 = py + 9f, bz1 = pz + 1f + 3f;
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
        Lupai.LOG.info("[lupai] 龙门架 VBO 世界组批重建: iris={} 组={} 顶点={} 实例={}", TrafficLightRenderer.irisInUse(), GROUPS.size(), tv, nc);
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

    /** 帧末统一绘制（AFTER_BLOCK_ENTITIES，与红绿灯 drawPendingBodies / DecorVbo / SignVbo 同一处调用） */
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
                Lupai.LOG.info("[lupai] 龙门架 VBO(世界组批) 绘制正常: iris={} 组={} 可见组={} 顶点={} 实例={}", iris, GROUPS.size(), gd, tv, CACHE.size());
            }
            groupVisibleSum += gd;
            long nowMs = System.currentTimeMillis();
            if (nowMs - groupStatMs >= 5000L) {
                int frames = Math.max(1, groupFrames);
                Lupai.LOG.info("[lupai] 龙门架 VBO 世界组批 5s: iris={} frames={} 组={} 可见组/f={} draws/f={}", iris, frames, GROUPS.size(),
                        String.format("%.1f", groupVisibleSum / (double) frames), String.format("%.1f", groupDraws / (double) frames));
                groupFrames = 0; groupDraws = 0; groupVisibleSum = 0; groupStatMs = nowMs;
            }
            if (frameNo % 300 == 0) cleanup();
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 龙门架 VBO 绘制失败，回退逐顶点渲染: {}", t.toString());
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
