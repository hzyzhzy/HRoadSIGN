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

/** 光影按材质合批；原版管线保留方块局部坐标。 */
public final class DecorVbo {

    private static final int KIND_CUTOUT = 0;
    private static final int KIND_EMISSIVE = 1;
    private static final int KIND_TRANSLUCENT = 2;
    /** 信标光束式加色发光（RenderType.beaconBeam）：初音隔离栏用，光影下同色泛光（MTR 信号灯同机制） */
    private static final int KIND_BEAM = 3;
    private static final boolean ENABLED = true;

    private record Spec(Predicate<String> mat, ResourceLocation tex, int kind,
                        boolean fullBright, float r, float g, float b, String key) {
        Spec(Predicate<String> mat, ResourceLocation tex, int kind, boolean fullBright, float r, float g, float b) {
            this(mat, tex, kind, fullBright, r, g, b, kind + "|" + tex);
        }
    }

    // 有光影：整组合批
    private static final class Inst {
        DecorBlockEntity owner;
        BlockState state;
        float angle;
        Spec[] specs;
        String[] groupKeys;
        String id;
        final Matrix4f local = new Matrix4f();
        int posX, posY, posZ;
        int regionX, regionY, regionZ;
        int light;
        long lastSeen;
    }

    private static final class Group {
        ResourceLocation tex;
        int kind;
        VertexBuffer vbo;
        int verts;
        int regionX, regionY, regionZ;
    }

    // 无光影：per-instance 本地 VBO
    private static final class SoloLayer {
        VertexBuffer vbo;
        int verts;
        ResourceLocation tex;
        int kind;
    }

    private record MeshKey(BlockState state, float angle, int light) {}
    private static final Map<MeshKey, SharedMesh> MESHES = new HashMap<>();

    private static final class SharedMesh {
        final SoloLayer[] layers;
        int users;
        SharedMesh(SoloLayer[] layers) { this.layers = layers; }
    }

    private static final class SoloInst {
        final MeshKey key;
        final SharedMesh mesh;
        final SoloPending pending = new SoloPending();
        final SDraw[] draws;
        long lastSeen;

        SoloInst(MeshKey key, SharedMesh mesh) {
            this.key = key;
            this.mesh = mesh;
            draws = new SDraw[mesh.layers.length];
            for (int i = 0; i < draws.length; i++) draws[i] = new SDraw(mesh.layers[i], pending.pose);
            mesh.users++;
        }
    }

    private static final class SoloPending {
        SoloInst inst;
        final Matrix4f pose = new Matrix4f();
    }

    private record SDraw(SoloLayer ly, Matrix4f pose) {
    }

    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Inst> CACHE = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static final Map<String, Spec[]> LAYERS = new HashMap<>();
    private static final HashSet<String> CHANGED = new HashSet<>();
    private static final HashSet<String> VISIBLE = new HashSet<>();
    private static final Map<String, Group> GROUPS = new LinkedHashMap<>();
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<SoloInst> SOLO = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static final List<SoloPending> SOLO_PENDING = new ArrayList<>();
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet SEEN = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static final Map<Long, RenderType> RT = new HashMap<>();
    private static int anchorX, anchorY, anchorZ;
    private static final Matrix4f FRAME_VIEW = new Matrix4f();
    private static boolean frameViewSet, frameSeen, disabled;
    private static Object lastLevel;
    private static boolean lastIris;
    private static long frameNo;
    private static boolean loggedBake, loggedDraw;
    // 诊断计数
    private static int statMain, statShadow, statFrames, statRebuilds, statDraws;
    private static long statRebuildNs, statLastLogMs;

    private static boolean batchRoad(String id) {
        return "guardrail_double_wave".equals(id) || "guardrail_triple_wave".equals(id) || "highway_median".equals(id);
    }

    private DecorVbo() {
    }

    public static boolean isDisabled() { return disabled; }

    /** BER 里调用：登记本实例（返回 true = 本帧由 VBO 池接管，不逐顶点绘制） */
    public static boolean trySubmit(DecorBlockEntity be, int light, PoseStack poseStack) {
        if (disabled || !ENABLED) return false;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        try {
            boolean iris = TrafficLightRenderer.irisInUse();
            if (!iris) {
                Block block = be.getBlockState().getBlock();
                if (!(block instanceof DecorBlock decor) || !batchRoad(decor.getModelId()))
                    return trySubmitSolo(be, light, poseStack);
            }
            if (mc.level != lastLevel || iris != lastIris) {
                lastLevel = mc.level;
                lastIris = iris;
                clearAll();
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

            BlockPos pos = be.getBlockPos();
            long key = pos.asLong();
            if (!SEEN.add(key)) return true;
            statMain++;
            frameSeen = true;
            if (!frameViewSet) {
                FRAME_VIEW.set(poseStack.last().pose());
                anchorX = pos.getX(); anchorY = pos.getY(); anchorZ = pos.getZ();
                frameViewSet = true;
            }

            float angle = db != null && db.isChevron() ? be.getAngle() : 0;
            Inst inst = CACHE.get(key);
            if (inst == null || inst.state != st || inst.angle != angle) {
                if (DecorRenderer.model(id) == null) return false;
                if (inst != null) mark(inst, CHANGED);
                Inst fresh = new Inst();
                fresh.state = st;
                fresh.angle = angle;
                fresh.id = id;
                fresh.specs = specs(id, stud, db != null && db.isChevron());
                fresh.regionX = (pos.getX() & ~31) + 16;
                fresh.regionY = (pos.getY() & ~31) + 16;
                fresh.regionZ = (pos.getZ() & ~31) + 16;
                String region = "|" + fresh.regionX + ":" + fresh.regionY + ":" + fresh.regionZ;
                fresh.groupKeys = new String[fresh.specs.length];
                for (int i = 0; i < fresh.specs.length; i++) {
                    Spec spec = fresh.specs[i];
                    fresh.groupKeys[i] = spec.kind == KIND_CUTOUT || !iris ? spec.key + region : spec.key;
                }
                fresh.local.set(local(st, db, id, stud, angle));
                mark(fresh, CHANGED);
                fresh.posX = pos.getX(); fresh.posY = pos.getY(); fresh.posZ = pos.getZ();
                fresh.light = light;
                CACHE.put(key, inst = fresh);
                if (!loggedBake) {
                    loggedBake = true;
                    Lupai.LOG.info("[lupai] 装饰 VBO(整体合批/光影) 首次登记 id={} 实例={}", id, CACHE.size());
                }
            }
            if (inst.light != light) {
                inst.light = light;
                for (int i = 0; i < inst.specs.length; i++) if (!inst.specs[i].fullBright) CHANGED.add(inst.groupKeys[i]);
            }
            inst.owner = be;
            inst.lastSeen = frameNo;
            mark(inst, VISIBLE);
            return true;
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 装饰 VBO 烘焙失败，回退逐顶点渲染: {}", t.toString());
            return false;
        }
    }

    /**
      * 无光影（原版管线）：同状态、角度和光照共享本地空间 VBO（不含方块平移），帧末用 BER pose（view×方块）per-instance draw。
     */
    private static boolean trySubmitSolo(DecorBlockEntity be, int light, PoseStack poseStack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        try {
            if (mc.level != lastLevel || lastIris) {
                lastLevel = mc.level;
                lastIris = false;
                clearAll();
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
            if (db != null && db.isChevron()) return false;
            BlockPos pos = be.getBlockPos();
            long key = pos.asLong();
            if (!SEEN.add(key)) return true;
            statMain++;
            frameSeen = true;

            boolean chevron = db != null && db.isChevron();
            float angle = chevron ? be.getAngle() : 0;
            SoloInst inst = SOLO.get(key);
            if (inst == null || inst.key.state != st || inst.key.angle != angle || inst.key.light != light) {
                MeshKey meshKey = new MeshKey(st, angle, light);
                SharedMesh mesh = MESHES.get(meshKey);
                if (mesh == null) {
                    ObjModel model = DecorRenderer.model(id);
                    if (model == null) return false;
                    mesh = bakeSolo(id, stud, chevron, model, local(st, db, id, stud, angle), light);
                    MESHES.put(meshKey, mesh);
                }
                SoloInst fresh = new SoloInst(meshKey, mesh);
                SoloInst old = SOLO.put(key, inst = fresh);
                if (old != null) closeSolo(old);
            }
            inst.lastSeen = frameNo;
            if (inst.draws.length > 0) {
                SoloPending sp = inst.pending;
                sp.inst = inst;
                sp.pose.set(poseStack.last().pose());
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

    private static SharedMesh bakeSolo(String id, boolean stud, boolean chevron, ObjModel model, Matrix4f mat, int light) {
        Spec[] specs = specs(id, stud, chevron);
        List<SoloLayer> layers = new ArrayList<>();
        for (Spec sp : specs) {
            BufferBuilder bb = new BufferBuilder(1 << 14);
            bb.begin(VertexFormat.Mode.QUADS, sp.kind == KIND_BEAM ? DefaultVertexFormat.BLOCK : DefaultVertexFormat.NEW_ENTITY);
            int l = sp.fullBright ? LightTexture.FULL_BRIGHT : light;
            if (sp.kind == KIND_BEAM) model.feedWorldFilteredBlock(bb, mat, l, sp.r, sp.g, sp.b, 1f, sp.mat);
            else { ObjModel fm = (sp.kind == KIND_EMISSIVE && DecorRenderer.LAMP_E.equals(sp.tex)) ? DecorRenderer.emissiveLampModel(id) : model; if (fm == null) fm = model; fm.feedWorldFiltered(bb, mat, l, sp.r, sp.g, sp.b, 1f, sp.mat); }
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
        return new SharedMesh(layers.toArray(new SoloLayer[0]));
    }

    private static Matrix4f local(BlockState st, DecorBlock db, String id, boolean stud, float angle) {
        Matrix4f mat = new Matrix4f();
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
        } else {
            Direction dir = st.getValue(DecorBlock.FACING);
            float yaw = 180f - dir.toYRot() + ((db.isMarking() || db.isChevron() || "delineator_post".equals(id)) ? 180f : 0f);
            float sc = DecorRenderer.SCALE.getOrDefault(id, 1f);
            mat.translate(0.5f, 0.0f, 0.5f);
            mat.rotateY((float) Math.toRadians(yaw));
            if (sc != 1f) mat.scale(sc, sc, sc);
            if (db.isChevron()) mat.rotateY((float) Math.toRadians(angle));
        }
        return mat;
    }

    private static Spec[] specs(String id, boolean stud, boolean chevron) {
        return LAYERS.computeIfAbsent(id, key -> {
            List<Spec> specs = new ArrayList<>();
            collectSpecs(key, stud, chevron, specs);
            return specs.toArray(Spec[]::new);
        });
    }

    private static void mark(Inst inst, HashSet<String> keys) {
        for (String key : inst.groupKeys) keys.add(key);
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

    private static void rebuildChanged() {
        long rbT0 = System.nanoTime();
        statRebuilds++;
        LinkedHashMap<String, BufferBuilder> bbs = new LinkedHashMap<>();
        LinkedHashMap<String, ResourceLocation> texOf = new LinkedHashMap<>();
        LinkedHashMap<String, Integer> kindOf = new LinkedHashMap<>();
        Map<String, Inst> origins = new HashMap<>();
        Matrix4f w = new Matrix4f();
        for (Inst ins : CACHE.values()) {
            boolean changed = false;
            for (String key : ins.groupKeys) if (CHANGED.contains(key)) { changed = true; break; }
            if (!changed) continue;
            ObjModel model = DecorRenderer.model(ins.id);
            if (model == null) continue;
            for (int i = 0; i < ins.specs.length; i++) {
                Spec sp = ins.specs[i];
                String gk = ins.groupKeys[i];
                if (!CHANGED.contains(gk)) continue;
                boolean local = sp.kind == KIND_CUTOUT || !lastIris;
                w.translation(ins.posX - (local ? ins.regionX : 0), ins.posY - (local ? ins.regionY : 0), ins.posZ - (local ? ins.regionZ : 0)).mul(ins.local);
                BufferBuilder bb = bbs.get(gk);
                if (bb == null) {
                    bb = new BufferBuilder(1 << 16);
                    bb.begin(VertexFormat.Mode.QUADS, sp.kind == KIND_BEAM ? DefaultVertexFormat.BLOCK : DefaultVertexFormat.NEW_ENTITY);
                    if (local) origins.put(gk, ins);
                    bbs.put(gk, bb);
                    texOf.put(gk, sp.tex);
                    kindOf.put(gk, sp.kind);
                }
                int l = sp.fullBright ? LightTexture.FULL_BRIGHT : ins.light;
                if (sp.kind == KIND_BEAM) model.feedWorldFilteredBlock(bb, w, l, sp.r, sp.g, sp.b, 1f, sp.mat);
                else if (sp.kind == KIND_TRANSLUCENT && DecorRenderer.FILM_OVERLAY.equals(sp.tex)) {
                    model.feedFilm(bb, w, l, sp.mat, PlateFinish.mix(BlockPos.asLong(ins.posX, ins.posY, ins.posZ)+1));
                }
                else { ObjModel fm = (sp.kind == KIND_EMISSIVE && DecorRenderer.LAMP_E.equals(sp.tex)) ? DecorRenderer.emissiveLampModel(ins.id) : model; if (fm == null) fm = model; fm.feedWorldFiltered(bb, w, l, sp.r, sp.g, sp.b, 1f, sp.mat); }
            }
        }
        for (String key : CHANGED) {
            Group old = GROUPS.remove(key);
            if (old != null && old.vbo != null) old.vbo.close();
        }
        CHANGED.clear();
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
            Inst origin = origins.get(en.getKey());
            if (origin != null) { g.regionX = origin.regionX; g.regionY = origin.regionY; g.regionZ = origin.regionZ; }
            g.tex = texOf.get(en.getKey());
            g.kind = kindOf.get(en.getKey());
            g.vbo = vbo;
            g.verts = n;
            GROUPS.put(en.getKey(), g);
        }
        statRebuildNs += System.nanoTime() - rbT0;
    }

    private static void closeSolo(SoloInst inst) {
        if (inst == null || --inst.mesh.users != 0) return;
        MESHES.remove(inst.key);
        for (SoloLayer ly : inst.mesh.layers) {
            if (ly == null || ly.vbo == null) continue;
            try { ly.vbo.close(); } catch (Throwable ignored) { }
            ly.vbo = null;
        }
    }

    static void logout() {
        clearAll();
        lastLevel = null;
    }

    private static void clearAll() {
        for (Group g : GROUPS.values()) {
            if (g.vbo != null) { try { g.vbo.close(); } catch (Throwable ignored) { } g.vbo = null; }
        }
        GROUPS.clear();
        CACHE.clear();
        CHANGED.clear();
        for (SoloInst si : SOLO.values()) closeSolo(si);
        SOLO.clear();
        assert MESHES.isEmpty();
        SOLO_PENDING.clear();
        VISIBLE.clear();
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
        List<Map<ResourceLocation, List<SDraw>>> queues = new ArrayList<>(4);
        for (int k = 0; k <= KIND_BEAM; k++) queues.add(new LinkedHashMap<>());
        for (SoloPending p : SOLO_PENDING) {
            for (SDraw draw : p.inst.draws) {
                SoloLayer ly = draw.ly;
                if (ly.vbo != null) queues.get(ly.kind).computeIfAbsent(ly.tex, k -> new ArrayList<>()).add(draw);
            }
        }
        for (int kind = KIND_CUTOUT; kind <= KIND_BEAM; kind++) {
            var byTex = queues.get(kind);
            if (byTex.isEmpty()) continue;
            var shader = shaderFor(kind);
            if (shader == null) continue;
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
            if (!iris) drawSolo(proj);
            if (!CACHE.isEmpty() || !CHANGED.isEmpty()) {
                pruneUnseen();
                if (!CHANGED.isEmpty()) rebuildChanged();
                Matrix4f view = new Matrix4f();
                for (int kind = KIND_CUTOUT; kind <= KIND_BEAM; kind++) {
                    var shader = shaderFor(kind);
                    if (shader == null) continue;
                    for (String key : VISIBLE) {
                        Group g = GROUPS.get(key);
                        if (g == null) continue;
                        if (g.kind != kind || g.vbo == null || g.verts <= 0) continue;
                        statDraws++;
                        RenderType rt = renderType(kind, g.tex);
                        rt.setupRenderState();
                        RenderSystem.setShaderTexture(0, g.tex);
                        g.vbo.bind();
                        view.set(FRAME_VIEW).translate(g.regionX - anchorX, g.regionY - anchorY, g.regionZ - anchorZ);
                        g.vbo.drawWithShader(view, proj, shader);
                        VertexBuffer.unbind();
                        rt.clearRenderState();
                    }
                }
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
                Lupai.LOG.info("[lupai] DecorVbo 5s: iris={} frames={} mainCalls/f={} shadowCalls/f={} draws/f={} rebuilds={} rebuildMsTotal={} | groups={} verts={} cache={} solo={} meshes={}",
                        iris, statFrames, String.format("%.1f", statMain / (double) frames),
                        String.format("%.1f", statShadow / (double) frames),
                        String.format("%.2f", statDraws / (double) frames),
                        statRebuilds, String.format("%.1f", statRebuildNs / 1_000_000.0),
                        GROUPS.size(), totalVerts(), CACHE.size(), SOLO.size(), MESHES.size());
                statMain = statShadow = statFrames = statRebuilds = statDraws = 0;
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
        VISIBLE.clear();
        SEEN.clear();
        frameSeen = false;
        frameViewSet = false;
    }

    private static int totalVerts() {
        int v = 0;
        for (Group g : GROUPS.values()) v += g.verts;
        return v;
    }

    // 转头不会改变几何；拆除、换向和卸载不能等到定期清理。
    private static void pruneUnseen() {
        var level = Minecraft.getInstance().level;
        var it = CACHE.values().iterator();
        while (it.hasNext()) {
            Inst inst = it.next();
            if (inst.lastSeen == frameNo - 1) continue;
            DecorBlockEntity be = inst.owner;
            if (be.isRemoved() || be.getLevel() != level || !level.hasChunkAt(be.getBlockPos())
                    || level.getBlockEntity(be.getBlockPos()) != be || be.getBlockState() != inst.state
                    || (inst.state.getBlock() instanceof DecorBlock db && db.isChevron() && be.getAngle() != inst.angle)
                    || (frameNo % 120 == 0 && frameNo - inst.lastSeen > 240)) {
                mark(inst, CHANGED);
                it.remove();
            }
        }
    }

    private static void cleanup() {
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
