package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.DecorBlockEntity;
import com.hzy.lupai.block.RoadStudBlock;
import com.hzy.lupai.render.ObjModel;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
  * 「道路护栏与标线」物品栏所有装饰方块的静态 VBO 优化。两条路径：
  * <ul>
  * <li>有光影（Iris）：整组合并（NTE 轨道式）：按（渲染层+贴图）分组的全局大 VBO（世界坐标），
  * 所有实例合并，一组每帧只 draw 一次；实例增删/朝向/角度/光照变化才整组重建。</li>
  * <li>无光影（原版管线）：每个实例一个「方块本地空间」VBO，帧末用 BER 的 pose（view×方块）矩阵
  * per-instance drawWithShader —— 原版管线下世界坐标+view 的方式不可见，这条是 0.1.1 验证过正常的那套。</li>
  * </ul>
  * 三层照搬原 {@link DecorRenderer}：本体 cutout、发光层 entityTranslucentEmissive、诱导标反光膜 entityTranslucent。
  * 光影 shadow pass 直接返回 false 走原逐顶点（细分/AABB 盒）路径，让 Iris 正常生成影子。
  * 异常把 disabled 置 true，{@link DecorRenderer} 自动回退原来的逐顶点渲染。
 */
public final class DecorVbo {

    private static final int KIND_CUTOUT = 0;
    private static final int KIND_EMISSIVE = 1;
    private static final int KIND_TRANSLUCENT = 2;
    /** 信标光束式加色发光（RenderType.beaconBeam）：初音隔离栏用，光影下同色泛光（MTR 信号灯同机制） */
    private static final int KIND_BEAM = 3;
    private static final boolean ENABLED = true;

    private record Spec(Predicate<String> mat, ResourceLocation tex, int kind,
                        boolean fullBright, float r, float g, float b) {
    }

    // 有光影：整组合批
    private static final class Inst {
        long sig;
        String id;
        boolean stud, chevron;
        final Matrix4f local = new Matrix4f();
        int posX, posY, posZ;
        int light;
        long lastSeen;
    }

    private static final class Group {
        ResourceLocation tex;
        int kind;
        VertexBuffer vbo;
        int verts;
        float minX, minY, minZ, maxX, maxY, maxZ;   // 世界 AABB（保守），用于视锥剔除
    }

    // 无光影：per-instance 本地 VBO
    private static final class SoloLayer {
        VertexBuffer vbo;
        int verts;
        ResourceLocation tex;
        int kind;
    }

    private static final class SoloInst {
        long sig;
        SoloLayer[] layers = new SoloLayer[0];
        long lastSeen;
    }

    private static final class SoloPending {
        SoloInst inst;
        Matrix4f pose;
    }

    private record SDraw(SoloLayer ly, Matrix4f pose) {
    }

    private static final Map<Long, Inst> CACHE = new HashMap<>();
    private static final Map<String, Group> GROUPS = new LinkedHashMap<>();
    private static final Map<Long, SoloInst> SOLO = new HashMap<>();
    private static final List<SoloPending> SOLO_PENDING = new ArrayList<>();
    private static final HashSet<Long> SEEN = new HashSet<>();
    private static final Map<Long, RenderType> RT = new HashMap<>();
    private static final Matrix4f FRAME_VIEW = new Matrix4f();
    private static boolean frameViewSet, frameSeen, dirty = true, disabled;
    private static Object lastLevel;
    private static boolean lastIris;
    private static long frameNo;
    private static boolean loggedBake, loggedDraw;
    // 诊断计数
    private static int statMain, statShadow, statFrames, statRebuilds, statDraws;
    private static long statRebuildNs, statLastLogMs;
    private static long statVisibleGroups, statVisibleVerts, statGroupFrames;
    private static final float[] FRUSTUM = new float[24];
    private static boolean haveFrustum;

    /** 由 proj × FRAME_VIEW 提取 6 个视锥平面（Gribb-Hartmann，内部 a·x+b·y+c·z+d ≥ 0）；FRAME_VIEW 已是 view × T(−cam) */
    private static void buildFrustum(Matrix4f proj) {
        Matrix4f m = new Matrix4f(proj);
        m.mul(FRAME_VIEW);
        float r00 = m.m00(), r10 = m.m10(), r20 = m.m20(), r30 = m.m30();
        float r01 = m.m01(), r11 = m.m11(), r21 = m.m21(), r31 = m.m31();
        float r02 = m.m02(), r12 = m.m12(), r22 = m.m22(), r32 = m.m32();
        float r03 = m.m03(), r13 = m.m13(), r23 = m.m23(), r33 = m.m33();
        setPlane(0, r03 + r00, r13 + r10, r23 + r20, r33 + r30);
        setPlane(1, r03 - r00, r13 - r10, r23 - r20, r33 - r30);
        setPlane(2, r03 + r01, r13 + r11, r23 + r21, r33 + r31);
        setPlane(3, r03 - r01, r13 - r11, r23 - r21, r33 - r31);
        setPlane(4, r03 + r02, r13 + r12, r23 + r22, r33 + r32);
        setPlane(5, r03 - r02, r13 - r12, r23 - r22, r33 - r32);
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

    private DecorVbo() {
    }

    public static boolean isDisabled() { return disabled; }

    /** BER 里调用：登记本实例（返回 true = 本帧由 VBO 池接管，不逐顶点绘制） */
    public static boolean trySubmit(DecorBlockEntity be, int light, PoseStack poseStack) {
        if (disabled || !ENABLED) return false;
        if (!TrafficLightRenderer.irisInUse()) return trySubmitSolo(be, light, poseStack);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        try {
            boolean iris = TrafficLightRenderer.irisInUse();
            if (mc.level != lastLevel || iris != lastIris) {
                lastLevel = mc.level;
                lastIris = iris;
                clearAll();
                dirty = true;
            }
            // 光影 shadow pass：不接管，返回 false 走原逐顶点（DecorRenderer 用 AABB 盒/细分模型），让 Iris 正常生成影子
            if (TrafficLightRenderer.shadowPassNow()) {
                statShadow++;
                return false;
            }
            BlockState st = be.getBlockState();
            Block block = st.getBlock();
            boolean stud = block instanceof RoadStudBlock;
            DecorBlock db = null;
            String id;
            if (stud) {
                id = "road_stud";
            } else if (block instanceof DecorBlock d) {
                db = d;
                id = d.getModelId();
            } else {
                return false;
            }
            ObjModel model = DecorRenderer.model(id);
            if (model == null) return false;

            BlockPos pos = be.getBlockPos();
            long key = pos.asLong();
            if (!SEEN.add(key)) return true;
            statMain++;
            frameSeen = true;
            if (!frameViewSet) {
                FRAME_VIEW.set(poseStack.last().pose());
                FRAME_VIEW.translate(-pos.getX(), -pos.getY(), -pos.getZ());
                frameViewSet = true;
            }

            Matrix4f mat = new Matrix4f();
            long sig = 1469598103934665603L;
            sig = mix(sig, id.hashCode());
            // light 不入签名：光照变化不触发整组重建（首次登记时的 light 保留作顶点光照）
            if (stud) {
                Direction face = st.getValue(RoadStudBlock.FACING);
                int rot = st.getValue(RoadStudBlock.ROT);
                switch (face) {
                    case UP -> mat.translate(0.5f, 0.0f, 0.5f);
                    case DOWN -> { mat.translate(0.5f, 1.0f, 0.5f); mat.rotateX((float) Math.PI); }
                    case NORTH -> { mat.translate(0.5f, 0.5f, 1.0f); mat.rotateX((float) Math.toRadians(-90)); }
                    case SOUTH -> { mat.translate(0.5f, 0.5f, 0.0f); mat.rotateX((float) Math.toRadians(90)); }
                    case EAST -> { mat.translate(0.0f, 0.5f, 0.5f); mat.rotateZ((float) Math.toRadians(-90)); }
                    case WEST -> { mat.translate(1.0f, 0.5f, 0.5f); mat.rotateZ((float) Math.toRadians(90)); }
                }
                mat.rotateY((float) Math.toRadians(rot * 90f));
                sig = mix(sig, face.ordinal() * 4 + rot);
            } else {
                Direction dir = st.getValue(DecorBlock.FACING);
                float yaw = 180f - dir.toYRot() + ((db.isMarking() || db.isChevron() || "delineator_post".equals(id)) ? 180f : 0f);
                float sc = DecorRenderer.SCALE.getOrDefault(id, 1f);
                float angle = db.isChevron() ? be.getAngle() : 0f;
                mat.translate(0.5f, 0.0f, 0.5f);
                mat.rotateY((float) Math.toRadians(yaw));
                if (sc != 1f) mat.scale(sc, sc, sc);
                if (db.isChevron()) mat.rotateY((float) Math.toRadians(angle));
                sig = mix(sig, dir.ordinal());
                sig = mix(sig, Float.floatToIntBits(angle));
            }

            Inst inst = CACHE.get(key);
            if (inst == null || inst.sig != sig) {
                Inst fresh = new Inst();
                fresh.sig = sig;
                fresh.id = id;
                fresh.stud = stud;
                fresh.chevron = db != null && db.isChevron();
                fresh.local.set(mat);
                fresh.posX = pos.getX(); fresh.posY = pos.getY(); fresh.posZ = pos.getZ();
                fresh.light = light;
                CACHE.put(key, inst = fresh);
                dirty = true;
                if (!loggedBake) {
                    loggedBake = true;
                    Lupai.LOG.info("[lupai] 装饰 VBO(整体合批/光影) 首次登记 id={} 实例={}", id, CACHE.size());
                }
            }
            inst.lastSeen = frameNo;
            return true;
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 装饰 VBO 烘焙失败，回退逐顶点渲染: {}", t.toString());
            return false;
        }
    }

    /**
      * 无光影（原版管线）：每个实例一个本地空间 VBO（不含方块平移），帧末用 BER pose（view×方块）per-instance draw。
     */
    private static boolean trySubmitSolo(DecorBlockEntity be, int light, PoseStack poseStack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        try {
            if (mc.level != lastLevel || lastIris) {
                lastLevel = mc.level;
                lastIris = false;
                clearAll();
                dirty = true;
            }
            if (TrafficLightRenderer.shadowPassNow()) {
                statShadow++;
                return false;
            }
            BlockState st = be.getBlockState();
            Block block = st.getBlock();
            boolean stud = block instanceof RoadStudBlock;
            DecorBlock db = null;
            String id;
            if (stud) {
                id = "road_stud";
            } else if (block instanceof DecorBlock d) {
                db = d;
                id = d.getModelId();
            } else {
                return false;
            }
            ObjModel model = DecorRenderer.model(id);
            if (model == null) return false;
            BlockPos pos = be.getBlockPos();
            long key = pos.asLong();
            if (!SEEN.add(key)) return true;
            statMain++;
            frameSeen = true;

            Matrix4f mat = new Matrix4f();
            long sig = 1469598103934665603L;
            sig = mix(sig, id.hashCode());
            // light 不入签名：光照变化不触发整组重建（首次登记时的 light 保留作顶点光照）
            boolean chevron;
            if (stud) {
                Direction face = st.getValue(RoadStudBlock.FACING);
                int rot = st.getValue(RoadStudBlock.ROT);
                switch (face) {
                    case UP -> mat.translate(0.5f, 0.0f, 0.5f);
                    case DOWN -> { mat.translate(0.5f, 1.0f, 0.5f); mat.rotateX((float) Math.PI); }
                    case NORTH -> { mat.translate(0.5f, 0.5f, 1.0f); mat.rotateX((float) Math.toRadians(-90)); }
                    case SOUTH -> { mat.translate(0.5f, 0.5f, 0.0f); mat.rotateX((float) Math.toRadians(90)); }
                    case EAST -> { mat.translate(0.0f, 0.5f, 0.5f); mat.rotateZ((float) Math.toRadians(-90)); }
                    case WEST -> { mat.translate(1.0f, 0.5f, 0.5f); mat.rotateZ((float) Math.toRadians(90)); }
                }
                mat.rotateY((float) Math.toRadians(rot * 90f));
                sig = mix(sig, face.ordinal() * 4 + rot);
                chevron = false;
            } else {
                Direction dir = st.getValue(DecorBlock.FACING);
                float yaw = 180f - dir.toYRot() + ((db.isMarking() || db.isChevron() || "delineator_post".equals(id)) ? 180f : 0f);
                float sc = DecorRenderer.SCALE.getOrDefault(id, 1f);
                float angle = db.isChevron() ? be.getAngle() : 0f;
                mat.translate(0.5f, 0.0f, 0.5f);
                mat.rotateY((float) Math.toRadians(yaw));
                if (sc != 1f) mat.scale(sc, sc, sc);
                if (db.isChevron()) mat.rotateY((float) Math.toRadians(angle));
                sig = mix(sig, dir.ordinal());
                sig = mix(sig, Float.floatToIntBits(angle));
                chevron = db.isChevron();
            }
            SoloInst inst = SOLO.get(key);
            if (inst == null || inst.sig != sig) {
                SoloInst fresh = bakeSolo(id, stud, chevron, model, mat, light, sig);
                SoloInst old = SOLO.put(key, inst = fresh);
                if (old != null) closeSolo(old);
            }
            inst.lastSeen = frameNo;
            if (inst.layers.length > 0) {
                SoloPending sp = new SoloPending();
                sp.inst = inst;
                sp.pose = new Matrix4f(poseStack.last().pose());
                SOLO_PENDING.add(sp);
            }
            return true;
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 装饰 VBO(无光影) 烘焙失败，回退逐顶点渲染: {}", t.toString());
            return false;
        }
    }

    private static SoloInst bakeSolo(String id, boolean stud, boolean chevron, ObjModel model, Matrix4f mat, int light, long sig) {
        List<Spec> specs = new ArrayList<>();
        collectSpecs(id, stud, chevron, specs);
        List<SoloLayer> layers = new ArrayList<>();
        for (Spec sp : specs) {
            BufferBuilder bb = new BufferBuilder(1 << 14);
            bb.begin(VertexFormat.Mode.QUADS, sp.kind == KIND_BEAM ? DefaultVertexFormat.BLOCK : DefaultVertexFormat.NEW_ENTITY);
            int l = sp.fullBright ? LightTexture.FULL_BRIGHT : light;
            if (sp.kind == KIND_BEAM) model.feedWorldFilteredBlock(bb, mat, l, sp.r, sp.g, sp.b, 1f, sp.mat);
            else model.feedWorldFiltered(bb, mat, l, sp.r, sp.g, sp.b, 1f, sp.mat);
            BufferBuilder.RenderedBuffer rb = bb.end();
            if (rb == null || rb.isEmpty()) {
                if (rb != null) rb.release();
                continue;
            }
            int n = rb.drawState().vertexCount();
            if (n <= 0) { rb.release(); continue; }
            VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
            vbo.bind();
            vbo.upload(rb);
            VertexBuffer.unbind();
            SoloLayer ly = new SoloLayer();
            ly.vbo = vbo;
            ly.verts = n;
            ly.tex = sp.tex;
            ly.kind = sp.kind;
            layers.add(ly);
        }
        SoloInst inst = new SoloInst();
        inst.sig = sig;
        inst.layers = layers.toArray(new SoloLayer[0]);
        return inst;
    }

    private static long mix(long h, long v) {
        return (h ^ v) * 1099511628211L;
    }

    /** 某实例的所有渲染层（照 DecorRenderer.render 分支逐项对应） */
    private static void collectSpecs(String id, boolean stud, boolean chevron, List<Spec> out) {
        if (stud) {
            out.add(new Spec(m -> !"m_lens".equals(m), DecorRenderer.tex("road_stud"), KIND_CUTOUT, false, 1f, 1f, 1f));
            out.add(new Spec(m -> "m_lens".equals(m), DecorRenderer.ROAD_STUD_LENS, KIND_CUTOUT, false, 1f, 1f, 1f));
            out.add(new Spec(m -> "m_lens".equals(m), DecorRenderer.ROAD_STUD_LENS_E, KIND_EMISSIVE, true, 1f, 1f, 1f));
        } else if ("street_lamp".equals(id)) {
            out.add(new Spec(m -> !m.startsWith("glow"), DecorRenderer.tex(id), KIND_CUTOUT, false, 1f, 1f, 1f));
            out.add(new Spec(m -> m.startsWith("glow"), DecorRenderer.tex(id), KIND_EMISSIVE, true, 1f, 0.93f, 0.75f));
        } else if ("divider_barrier_miku".equals(id)) {
            out.add(new Spec(null, DecorRenderer.tex(id), KIND_CUTOUT, false, 1f, 1f, 1f));
            out.add(new Spec(null, DecorRenderer.MIKU_E, KIND_BEAM, true, 1f, 1f, 1f));
        } else if ("guardrail_double_wave".equals(id) || "guardrail_triple_wave".equals(id)
                || "highway_median".equals(id)) {
            out.add(new Spec(null, DecorRenderer.tex(id), KIND_CUTOUT, false, 1f, 1f, 1f));
            out.add(new Spec(null, DecorRenderer.LAMP_E, KIND_EMISSIVE, true, 1f, 1f, 1f));
        } else if (chevron) {
            out.add(new Spec(m -> !"film".equals(m), DecorRenderer.tex(id), KIND_CUTOUT, false, 1f, 1f, 1f));
            out.add(new Spec(m -> "film".equals(m), DecorRenderer.FILM_OVERLAY, KIND_TRANSLUCENT, false, 1f, 1f, 1f));
        } else {
            out.add(new Spec(m -> "arrow".equals(m), DecorRenderer.arrowTex(id), KIND_CUTOUT, false, 1f, 1f, 1f));
            out.add(new Spec(m -> !"arrow".equals(m), DecorRenderer.tex(id), KIND_CUTOUT, false, 1f, 1f, 1f));
        }
    }

    /** 重建全部渲染组：把所有已登记实例重新写进各组的大 VBO（只在 dirty 时执行，有光影） */
    private static void rebuildAll() {
        dirty = false;
        long rbT0 = System.nanoTime();
        statRebuilds++;
        LinkedHashMap<String, BufferBuilder> bbs = new LinkedHashMap<>();
        LinkedHashMap<String, ResourceLocation> texOf = new LinkedHashMap<>();
        LinkedHashMap<String, Integer> kindOf = new LinkedHashMap<>();
        List<Spec> specs = new ArrayList<>();
        LinkedHashMap<String, float[]> boxOf = new LinkedHashMap<>();
        Matrix4f w = new Matrix4f();
        for (Inst ins : CACHE.values()) {
            ObjModel model = DecorRenderer.model(ins.id);
            if (model == null) continue;
            specs.clear();
            collectSpecs(ins.id, ins.stud, ins.chevron, specs);
            w.identity();
            w.translation(ins.posX, ins.posY, ins.posZ);
            w.mul(ins.local);
            for (Spec sp : specs) {
                int ckx = ins.posX >> 4, ckz = ins.posZ >> 4;
                String gk = sp.kind + "|" + sp.tex + "|" + ckx + "_" + ckz;
                // 该区块列的保守世界 AABB（x/z 取 chunk 边界 ±4，y 按实例 pos.y−2..+10 合并），供视锥剔除
                float[] box = boxOf.get(gk);
                float iy0 = ins.posY - 2f, iy1 = ins.posY + 10f;
                if (box == null) {
                    boxOf.put(gk, new float[]{ckx * 16f - 4f, iy0, ckz * 16f - 4f, ckx * 16f + 20f, iy1, ckz * 16f + 20f});
                } else {
                    if (iy0 < box[1]) box[1] = iy0;
                    if (iy1 > box[4]) box[4] = iy1;
                }
                BufferBuilder bb = bbs.get(gk);
                if (bb == null) {
                    bb = new BufferBuilder(1 << 16);
                    bb.begin(VertexFormat.Mode.QUADS, sp.kind == KIND_BEAM ? DefaultVertexFormat.BLOCK : DefaultVertexFormat.NEW_ENTITY);
                    bbs.put(gk, bb);
                    texOf.put(gk, sp.tex);
                    kindOf.put(gk, sp.kind);
                }
                int l = sp.fullBright ? LightTexture.FULL_BRIGHT : ins.light;
                if (sp.kind == KIND_BEAM) model.feedWorldFilteredBlock(bb, w, l, sp.r, sp.g, sp.b, 1f, sp.mat);
                else model.feedWorldFiltered(bb, w, l, sp.r, sp.g, sp.b, 1f, sp.mat);
            }
        }
        for (Group g : GROUPS.values()) {
            if (g.vbo != null) { try { g.vbo.close(); } catch (Throwable ignored) { } }
        }
        GROUPS.clear();
        for (var en : bbs.entrySet()) {
            BufferBuilder.RenderedBuffer rb = en.getValue().end();
            if (rb == null || rb.isEmpty()) {
                if (rb != null) rb.release();
                continue;
            }
            int n = rb.drawState().vertexCount();
            if (n <= 0) { rb.release(); continue; }
            VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
            vbo.bind();
            vbo.upload(rb);
            VertexBuffer.unbind();
            Group g = new Group();
            g.tex = texOf.get(en.getKey());
            g.kind = kindOf.get(en.getKey());
            g.vbo = vbo;
            g.verts = n;
            float[] box = boxOf.get(en.getKey());
            if (box != null) { g.minX = box[0]; g.minY = box[1]; g.minZ = box[2]; g.maxX = box[3]; g.maxY = box[4]; g.maxZ = box[5]; }
            GROUPS.put(en.getKey(), g);
        }
        statRebuildNs += System.nanoTime() - rbT0;
    }

    private static void closeSolo(SoloInst inst) {
        if (inst == null) return;
        for (SoloLayer ly : inst.layers) {
            if (ly == null || ly.vbo == null) continue;
            try { ly.vbo.close(); } catch (Throwable ignored) { }
            ly.vbo = null;
        }
    }

    private static void clearAll() {
        for (Group g : GROUPS.values()) {
            if (g.vbo != null) { try { g.vbo.close(); } catch (Throwable ignored) { } g.vbo = null; }
        }
        GROUPS.clear();
        CACHE.clear();
        for (SoloInst si : SOLO.values()) closeSolo(si);
        SOLO.clear();
        SOLO_PENDING.clear();
        SEEN.clear();
        frameSeen = false;
        frameViewSet = false;
    }

    private static RenderType renderType(int kind, ResourceLocation tex) {
        long k = ((long) kind << 40) ^ tex.hashCode();
        RenderType rt = RT.get(k);
        if (rt == null) {
            rt = switch (kind) {
                case KIND_EMISSIVE -> RenderType.entityTranslucentEmissive(tex);
                case KIND_TRANSLUCENT -> RenderType.entityTranslucent(tex);
                case KIND_BEAM -> RenderType.beaconBeam(tex, false);
                default -> RenderType.entityCutoutNoCull(tex);
            };
            RT.put(k, rt);
        }
        return rt;
    }

    private static net.minecraft.client.renderer.ShaderInstance shaderFor(int kind) {
        return switch (kind) {
            case KIND_EMISSIVE -> GameRenderer.getRendertypeEntityTranslucentEmissiveShader();
            case KIND_TRANSLUCENT -> GameRenderer.getRendertypeEntityTranslucentShader();
            case KIND_BEAM -> GameRenderer.getRendertypeBeaconBeamShader();
            default -> GameRenderer.getRendertypeEntityCutoutNoCullShader();
        };
    }

    /** 无光影：per-instance 绘制（本地 VBO + BER pose） */
    private static void drawSolo(Matrix4f proj) {
        for (int kind = KIND_CUTOUT; kind <= KIND_BEAM; kind++) {
            var shader = shaderFor(kind);
            if (shader == null) continue;
            LinkedHashMap<ResourceLocation, List<SDraw>> byTex = new LinkedHashMap<>();
            for (SoloPending p : SOLO_PENDING) {
                if (p.inst == null) continue;
                for (SoloLayer ly : p.inst.layers) {
                    if (ly == null || ly.kind != kind || ly.vbo == null) continue;
                    byTex.computeIfAbsent(ly.tex, k -> new ArrayList<>()).add(new SDraw(ly, p.pose));
                }
            }
            for (var en : byTex.entrySet()) {
                ResourceLocation tex = en.getKey();
                RenderType rt = renderType(kind, tex);
                rt.setupRenderState();
                RenderSystem.setShaderTexture(0, tex);
                for (SDraw d : en.getValue()) {
                    if (statDraws >= 0) statDraws++;
                    d.ly.vbo.bind();
                    d.ly.vbo.drawWithShader(d.pose, proj, shader);
                    VertexBuffer.unbind();
                }
                rt.clearRenderState();
            }
        }
    }

    /** 帧末统一绘制（AFTER_BLOCK_ENTITIES，在红绿灯 drawPendingBodies 旁边调用） */
    public static void drawPending() {
        if (!frameSeen) {
            SEEN.clear();
            return;
        }
        frameNo++;
        try {
            if (disabled) return;
            statFrames++;
            Matrix4f proj = RenderSystem.getProjectionMatrix();
            if (Math.abs(proj.m00()) < 0.1f) return;
            boolean iris = TrafficLightRenderer.irisInUse();
            if (!iris) {
                drawSolo(proj);
            } else {
                pruneUnseen();
                if (dirty) rebuildAll();
                if (GROUPS.isEmpty()) return;
                buildFrustum(proj);
                int visGroups = 0;
                long visVerts = 0;
                for (int kind = KIND_CUTOUT; kind <= KIND_BEAM; kind++) {
                    var shader = shaderFor(kind);
                    if (shader == null) continue;
                    for (Group g : GROUPS.values()) {
                        if (g.kind != kind || g.vbo == null || g.verts <= 0) continue;
                        if (!aabbVisible(g.minX, g.minY, g.minZ, g.maxX, g.maxY, g.maxZ)) continue;
                        visGroups++;
                        visVerts += g.verts;
                        statDraws++;
                        RenderType rt = renderType(kind, g.tex);
                        rt.setupRenderState();
                        RenderSystem.setShaderTexture(0, g.tex);
                        g.vbo.bind();
                        g.vbo.drawWithShader(FRAME_VIEW, proj, shader);
                        VertexBuffer.unbind();
                        rt.clearRenderState();
                    }
                }
                statVisibleGroups += visGroups;
                statVisibleVerts += visVerts;
                statGroupFrames++;
            }
            if (!loggedDraw) {
                loggedDraw = true;
                int tv = 0, tg = 0;
                for (Group g : GROUPS.values()) { tv += g.verts; tg++; }
                Lupai.LOG.info("[lupai] 装饰 VBO 绘制正常: 光影={} 组={} 顶点={} 实例={}",
                        iris, tg, tv, iris ? CACHE.size() : SOLO.size());
            }
            if (frameNo % 300 == 0) cleanup();
            long nowMs = System.currentTimeMillis();
            if (statLastLogMs == 0L) statLastLogMs = nowMs;
            if (nowMs - statLastLogMs >= 5000L) {
                int frames = Math.max(1, statFrames);
                double gframes = Math.max(1, statGroupFrames);
                Lupai.LOG.info("[lupai] DecorVbo 5s: iris={} frames={} mainCalls/f={} shadowCalls/f={} draws/f={} rebuilds={} rebuildMsTotal={} | groups={} verts={} cache={} solo={} visGroups/f={} visVerts/f={}",
                        iris, statFrames, String.format("%.1f", statMain / (double) frames),
                        String.format("%.1f", statShadow / (double) frames),
                        String.format("%.2f", statDraws / (double) frames),
                        statRebuilds, String.format("%.1f", statRebuildNs / 1_000_000.0),
                        GROUPS.size(), totalVerts(), CACHE.size(), SOLO.size(),
                        String.format("%.1f", statVisibleGroups / gframes), String.format("%.0f", statVisibleVerts / gframes));
                statMain = statShadow = statFrames = statRebuilds = statDraws = 0;
                statVisibleGroups = statVisibleVerts = statGroupFrames = 0;
                statRebuildNs = 0L;
                statLastLogMs = nowMs;
            }
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 装饰 VBO 绘制失败，回退逐顶点渲染: {}", t.toString());
        } finally {
            PENDING_CLEAR();
        }
    }

    private static void PENDING_CLEAR() {
        SOLO_PENDING.clear();
        SEEN.clear();
        frameSeen = false;
        frameViewSet = false;
    }

    private static int totalVerts() {
        int v = 0;
        for (Group g : GROUPS.values()) v += g.verts;
        return v;
    }

        /**
      * 移除本帧没有被 BER 提交的实例（方块被拆 / 离开渲染范围）。
      * 不清理的话，整组合批（Iris 光影路径）会继续把已拆除的旧实例画出来 —— 就是「放方块旁边出现虚影」。
     */
    private static void pruneUnseen() {
        boolean removed = false;
        var it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            if (!SEEN.contains(en.getKey())) {
                it.remove();
                removed = true;
            }
        }
        if (removed) dirty = true;
    }
/** 清理长时间没再被 BER 登记的实例（方块被拆掉 / 走远了），整组重建一次 */
    private static void cleanup() {
        boolean removed = false;
        var it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            if (frameNo - en.getValue().lastSeen > 600L) {
                it.remove();
                removed = true;
            }
        }
        if (removed) dirty = true;
        var it2 = SOLO.entrySet().iterator();
        while (it2.hasNext()) {
            var en = it2.next();
            if (frameNo - en.getValue().lastSeen > 600L) {
                closeSolo(en.getValue());
                it2.remove();
            }
        }
    }
}
