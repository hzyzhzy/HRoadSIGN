package com.hzy.lupai.client.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.road.RoadCurve;
import com.hzy.lupai.road.RoadData.*;
import com.hzy.lupai.road.RoadObjDeformer;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

import static com.hzy.lupai.road.RoadObjDeformer.along;

@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT)
public final class RoadSurfaceRenderer {
    private static final int STRIDE = 10;
    private static final Map<String, RoadModelCapture.View> VIEWS = new HashMap<>();
    private static final int MODEL_VARIANTS = 4;
    private static final Map<String, Map<Cell, List<List<RoadModelCapture.Quad>>>> MODELS = new HashMap<>();
    private static final Map<String, Map<StateKey, List<List<RoadModelCapture.Quad>>>> STATE_MODELS = new HashMap<>();
    private record StateKey(Cell cell, BlockState state) {}
    private static final Map<Segment, List<Part>> PARTS = new LinkedHashMap<>();
    private static Snapshot cachedData;
    private static final List<Part> drawList = new ArrayList<>();
    private static boolean drawListDirty;

    private static void rebuildDrawList() {
        drawList.clear();
        for (var parts : PARTS.values()) for (var part : parts) {
            if (part.overlay) {
                boolean active = false;
                for (var m : RoadAttachmentView.in(part.segment)) {
                    if (m.tile() >= part.start && m.tile() < part.end) { active = true; break; }
                }
                if (!active) {
                    if (part.batches != null) { part.releaseGpu(); part.batches = null; }
                    DIRTY.remove(part);
                    continue;
                }
            }
            drawList.add(part);
        }
        drawListDirty = false;
    }
    private static volatile boolean allDirty;
    private static final java.util.Set<Part> DIRTY = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    public static void invalidate() { allDirty = true; }

    public static void chunkChanged(net.minecraft.world.level.ChunkPos chunk) {
        if (PARTS.isEmpty()) return;
        for (var parts : PARTS.values()) for (var part : parts) {
            var box = part.updateBounds;
            if (part.batches != null && box.maxX >= chunk.getMinBlockX()-2 && box.minX <= chunk.getMaxBlockX()+3
                    && box.maxZ >= chunk.getMinBlockZ()-2 && box.minZ <= chunk.getMaxBlockZ()+3) DIRTY.add(part);
        }
    }

    private static final Set<Long> LIGHT_SECTIONS = new HashSet<>();

    public static void lightChanged(net.minecraft.core.SectionPos section) {
        synchronized (LIGHT_SECTIONS) { LIGHT_SECTIONS.add(section.asLong()); }
    }

    private static void applyLightUpdates() {
        Set<Long> changed;
        synchronized (LIGHT_SECTIONS) {
            if (LIGHT_SECTIONS.isEmpty()) return;
            changed = new HashSet<>(LIGHT_SECTIONS);
            LIGHT_SECTIONS.clear();
        }
        for (Part part : drawList) {
            if (part.batches == null || part.batches.isEmpty() || DIRTY.contains(part)) continue;
            AABB box = part.bounds.inflate(2.1);
            scan: for (int x = (int)Math.floor(box.minX) >> 4; x <= (int)Math.floor(box.maxX) >> 4; x++)
                for (int y = (int)Math.floor(box.minY) >> 4; y <= (int)Math.floor(box.maxY) >> 4; y++)
                    for (int z = (int)Math.floor(box.minZ) >> 4; z <= (int)Math.floor(box.maxZ) >> 4; z++)
                        if (changed.contains(net.minecraft.core.SectionPos.asLong(x,y,z))) {
                            DIRTY.add(part);
                            break scan;
                        }
        }
    }

    public static void invalidateAt(BlockPos pos) {
        AABB box = new AABB(pos).inflate(1.5);
        synchronized (PARTS) {
            for (var list : PARTS.values()) for (Part p : list)
                if (p.updateBounds.intersects(box)) DIRTY.add(p);
        }
    }
    static void attachmentChanged(RoadAttachmentView.Mount m) {
        if (m == null || !m.added()) return;
        drawListDirty = true;
        var parts = PARTS.get(m.segment());
        if (parts == null) return;
        for (var part : parts) {
            if (part.overlay && m.tile() >= part.start && m.tile() < part.end) {
                DIRTY.add(part);
                part.bounds = part.initialBounds;
                break;
            }
        }
    }
    private static Object cachedModels;
    private record Material(RenderType layer, boolean bright) {}
    private record Batch(Material material, float[] vertices) {}
    private record GpuBatch(Material material, com.mojang.blaze3d.vertex.VertexBuffer buffer, int verts) {}

    private static final class Part {
        final Segment segment;
        final boolean overlay;
        final AABB initialBounds;
        final RoadCurve curve;
        final Template template;
        final Map<Long, Cell> cells;
        final int start, end, count;
        final Vec3 origin;
        List<Batch> batches;
        boolean coarse;
        private Boolean straightEnough;

        boolean allowCoarse() {
            if (straightEnough != null) return straightEnough;
            // 同一横断面统一细分，避免路肩和标线的共边出现裂缝。
            int length = template.length();
            double step = 1.0 / (count * (double) length);
            for (int side = -1; side <= 1; side += 2) {
                double offset = side * template.width() * .5 + curve.deckOffset(template.width());
                Vec3 a = curve.point(start * length * step, offset);
                for (int j = start * length; j < end * length; j++) {
                    Vec3 b = curve.point((j + 1) * step, offset);
                    Vec3 mid = curve.point((j + .5) * step, offset);
                    if (mid.distanceToSqr(a.lerp(b, .5)) > 1.0 / 65536) return straightEnough = false;
                    a = b;
                }
            }
            return straightEnough = true;
        }
        AABB bounds;
        final AABB updateBounds;
        final List<GpuBatch> gpu = new ArrayList<>();
        boolean gpuValid, provisional;
        long retryGpuAt;

        void releaseGpu() {
            for (GpuBatch g : gpu) {
                try { g.buffer.close(); } catch (Throwable ignored) { }
            }
            gpu.clear();
            gpuValid = false;
        }

        boolean ensureGpu() {
            if (gpuValid) return true;
            if (retryGpuAt != 0 && System.nanoTime() < retryGpuAt) return false;
            releaseGpu();
            if (batches == null) return false;
            try {
                for (Batch batch : batches) {
                    var layer = batch.material.layer;
                    var bb = new com.mojang.blaze3d.vertex.BufferBuilder(Math.max(256, batch.vertices.length * 4));
                    bb.begin(layer.mode(), layer.format());
                    float[] d = batch.vertices;
                    boolean overlay = layer.format() == DefaultVertexFormat.NEW_ENTITY;
                    for (int i = 0; i < d.length; i += STRIDE) {
                        int packed = batch.material.bright ? LightTexture.FULL_BRIGHT : Float.floatToRawIntBits(d[i + 9]);
                        putVertex(bb, null, overlay, d, i, packed);
                    }
                    var rendered = bb.end();
                    if (rendered.isEmpty()) { rendered.release(); continue; }
                    int n = rendered.drawState().vertexCount();
                    var vb = new com.mojang.blaze3d.vertex.VertexBuffer(com.mojang.blaze3d.vertex.VertexBuffer.Usage.STATIC);
                    try {
                        vb.bind();
                        vb.upload(rendered);
                    } catch (RuntimeException ex) {
                        vb.close();
                        throw ex;
                    } finally { com.mojang.blaze3d.vertex.VertexBuffer.unbind(); }
                    gpu.add(new GpuBatch(batch.material, vb, n));
                }
                retryGpuAt = 0;
                gpuValid = true;
                return true;
            } catch (RuntimeException ex) {
                if (retryGpuAt == 0) Lupai.LOG.warn("弯坡网格上传失败，临时逐顶点绘制：{}", origin, ex);
                retryGpuAt = System.nanoTime() + 2_000_000_000L;
                releaseGpu();
                return false;
            }
        }

        Part(Segment segment, RoadCurve curve, Template template, Map<Long, Cell> cells, int start, int end, int count, boolean overlay) {
            this.overlay = overlay;
            this.segment = segment; this.curve = curve; this.template = template; this.cells = cells;
            this.start = start; this.end = end; this.count = count;
            origin = curve.point((start + end) * .5 / count, 0);
            double radius = curve.length() * (end - start) / count + template.width() + template.height() + 24;
            initialBounds = bounds = new AABB(origin, origin).inflate(radius);
            double halfSpan = curve.length() * (end - start) / (2.0 * count) + template.width() * .5 + 3;
            updateBounds = overlay ? initialBounds : new AABB(origin, origin).inflate(halfSpan, radius, halfSpan);
        }

        void bake(boolean far) { build(far, false); }

        void build(boolean far, boolean preview) {
            provisional = preview;
            releaseGpu();
            Map<Material, Floats> out = new LinkedHashMap<>();
            var world = Minecraft.getInstance().level;
            if (!overlay) for (Cell cell : template.cells()) {
                BlockState state = cell.state();
                if (state == null || state.isAir()) continue;
                if (preview && hidden(cell, Direction.UP, start)) continue;
                var variants = models(template, cell);
                for (int tile = start; tile < end; tile++) {
                    var tileVariants = variants;
                    if (world != null) {
                        BlockPos wp = com.hzy.lupai.road.RoadSurfaces.clientCarrier(segment, curve, cell, template, tile, count);
                        if (wp == null) continue;
                        if (segment.replace() != com.hzy.lupai.road.RoadReplaceMode.NONE) {
                            // 客户端 hasChunkAt 可能为真但只会返回空占位区块，不能据此判定已拆除。
                            var chunk = world.getChunkSource().getChunk(wp.getX() >> 4, wp.getZ() >> 4, false);
                            BlockState ws = chunk == null ? state : chunk.getBlockState(wp);
                            var expected = com.hzy.lupai.road.RoadSurfaces.originalState(world, wp);
                            if (expected != null && chunk != null && ws.getBlock() != expected.getBlock()
                                    && !(ws.getBlock() instanceof com.hzy.lupai.road.RoadSurfaceBlock)) continue;
                            if (ws.getBlock() == state.getBlock()) {
                                BlockState visual = interactiveVisual(state, ws);
                                if (!visual.equals(state)) tileVariants = models(template, cell, visual);
                            }
                        }
                    }
                    var faces = tileVariants.get(variantAt(curve, template, cell, tile, count, tileVariants.size()));
                    for (var face : faces) {
                        if (preview) {
                            if (face.vertices()[6] <= .01f) continue;
                        } else if (face.side() != null && hidden(cell, face.side(), tile)) continue;
                        var material = new Material(face.layer(), face.bright());
                        var vertices = out.computeIfAbsent(material, ignored -> new Floats());
                        emit(vertices, face, curve, template, cell, tile, count, origin, far, preview ? null : world);
                    }
                }
            }
            if (overlay) for (var m : RoadAttachmentView.in(segment)) {
                if (m.tile() < start || m.tile() >= end || world == null) continue;
                var chunk = world.getChunkSource().getChunk(m.pos().getX() >> 4, m.pos().getZ() >> 4, false);
                if (chunk == null) continue;
                var live = chunk.getBlockState(m.pos());
                if (!live.is(m.block())) continue;
                var c = new Cell(m.base().x(), m.base().y() + 1, m.base().z(), live);
                var view = VIEWS.computeIfAbsent(template.name(), k -> new RoadModelCapture.View(template));
                var faces = RoadModelCapture.capture(c, live, view, m.pos().asLong());
                double lift = m.height() - 1 - view.supportOffset(c);
                for (var face : faces) {
                    for (int j = 1; j < 32; j += 8) face.vertices()[j] += (float) lift;
                    var vertices = out.computeIfAbsent(new Material(face.layer(), face.bright()), k -> new Floats());
                    emit(vertices, face, curve, template, c, m.tile(), count, origin, far, preview ? null : world);
                }
            }
            List<Batch> result = new ArrayList<>();
            double x0 = 0, y0 = 0, z0 = 0, x1 = 0, y1 = 0, z1 = 0;
            for (var entry : out.entrySet()) {
                float[] v = entry.getValue().array();
                for (int i = 0; i < v.length; i += STRIDE) {
                    x0 = Math.min(x0, v[i]); y0 = Math.min(y0, v[i + 1]); z0 = Math.min(z0, v[i + 2]);
                    x1 = Math.max(x1, v[i]); y1 = Math.max(y1, v[i + 1]); z1 = Math.max(z1, v[i + 2]);
                }
                result.add(new Batch(entry.getKey(), v));
            }
            // 分块部分加载时，缺失的顶点仍要能被后续区块包命中。
            if (!preview && !result.isEmpty()) {
                bounds = new AABB(x0, y0, z0, x1, y1, z1).move(origin).inflate(.05);
            } else {
                bounds = initialBounds;
            }
            batches = result;
            coarse = far;
        }

        private boolean hidden(Cell c, Direction side, int tile) {
            Direction f = template.forward();
            int x = c.x() + (int) along(f.getClockWise(), side.getStepX(), side.getStepZ());
            int z = c.z() + (int) along(f, side.getStepX(), side.getStepZ());
            if (z < 0 && tile > 0) { z += template.length(); tile--; }
            else if (z >= template.length() && tile + 1 < count) { z -= template.length(); tile++; }
            Cell neighbor = cells.get(BlockPos.asLong(x, c.y() + side.getStepY(), z));
            if (neighbor == null || neighbor.state().isAir()) return false;
            var state = neighbor.state();
            if (!state.canOcclude() || !state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) return false;
            var world = Minecraft.getInstance().level;
            BlockPos p = com.hzy.lupai.road.RoadSurfaces.clientCarrier(segment, curve, neighbor, template, tile, count);
            if (p == null) return false;
            var chunk = world == null ? null : world.getChunkSource().getChunk(p.getX() >> 4, p.getZ() >> 4, false);
            return chunk == null || !chunk.getBlockState(p).isAir();
        }
    }

    private static BlockState interactiveVisual(BlockState base, BlockState world) {
        var block = base.getBlock();
        if (!(block instanceof net.minecraft.world.level.block.DoorBlock
                || block instanceof net.minecraft.world.level.block.TrapDoorBlock
                || block instanceof net.minecraft.world.level.block.FenceGateBlock
                || block instanceof net.minecraft.world.level.block.LeverBlock
                || block instanceof net.minecraft.world.level.block.ButtonBlock)) return base;
        BlockState result = base;
        for (var property : base.getProperties()) {
            if ((property == net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN
                    || property == net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)
                    && world.hasProperty(property)) {
                result = result.setValue((net.minecraft.world.level.block.state.properties.Property) property,
                        world.getValue((net.minecraft.world.level.block.state.properties.Property) property));
            }
        }
        return result;
    }

    private static List<List<RoadModelCapture.Quad>> models(Template template, Cell cell) {
        return MODELS.computeIfAbsent(template.name(), k -> new HashMap<>()).computeIfAbsent(cell, c -> captureVariants(template, c, c.state()));
    }

    private static List<List<RoadModelCapture.Quad>> models(Template template, Cell cell, BlockState state) {
        if (state.equals(cell.state())) return models(template, cell);
        return STATE_MODELS.computeIfAbsent(template.name(), k -> new HashMap<>())
                .computeIfAbsent(new StateKey(cell, state), key -> captureVariants(template, cell, state));
    }

    private static List<List<RoadModelCapture.Quad>> captureVariants(Template template, Cell cell, BlockState state) {
        var view = VIEWS.computeIfAbsent(template.name(), k -> new RoadModelCapture.View(template));
        int amount = RoadModelCapture.randomModel(cell) ? MODEL_VARIANTS : 1;
        List<List<RoadModelCapture.Quad>> variants = new ArrayList<>(amount);
        for (int v = 0; v < amount; v++) {
            try { variants.add(RoadModelCapture.capture(cell, state, view, variantSeed(template, cell, v))); }
            catch (RuntimeException ex) {
                Lupai.LOG.warn("[road] 模型无法加入道路模板：{}", state, ex);
                variants.add(List.of());
            }
        }
        return variants;
    }

    private static long variantSeed(Template template, Cell cell, int variant) {
        long h = 0x9E3779B97F4A7C15L * (variant + 1L);
        h ^= Long.rotateLeft(template.name().hashCode(), 17);
        h ^= ((long) cell.x() << 32) ^ ((long) cell.y() << 20) ^ cell.z();
        h ^= (long) template.forward().ordinal() << 48;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        return h;
    }

    private static int variantAt(RoadCurve curve, Template template, Cell cell, int tile, int count, int variants) {
        if (variants <= 1) return 0;
        Vec3 point = RoadObjDeformer.cellCenter(curve, cell, template, tile, count).position();
        long hash = BlockPos.asLong((int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z));
        hash ^= (long) cell.x() * 0x9E3779B97F4A7C15L;
        hash ^= (long) cell.y() * 0x165667B19E3779F9L;
        hash ^= (long) cell.z() * 0xC2B2AE3D27D4EB4FL;
        hash ^= (long) tile * 0x94D049BB133111EBL;
        hash ^= hash >>> 29;
        hash *= 0xBF58476D1CE4E5B9L;
        hash ^= hash >>> 32;
        return (int) Math.floorMod(hash, variants);
    }

    static void clear() {
        for (var list : PARTS.values()) for (Part p : list) p.releaseGpu();
        drawList.clear();
        cachedData = null; cachedModels = null; PARTS.clear(); MODELS.clear(); STATE_MODELS.clear(); VIEWS.clear(); DIRTY.clear(); allDirty = false;
    }

    private static void refresh(Minecraft mc, Snapshot data) {
        if (allDirty) {
            allDirty = false;
            for (var list : PARTS.values()) DIRTY.addAll(list);
        }
        Object models = mc.getModelManager().getMissingModel();
        if (models != cachedModels) { clear(); cachedModels = models; }
        if (cachedData == data) return;
        var keep = new HashSet<>(data.segments());
        var shared=RoadObjDeformer.joints(data);
        PARTS.entrySet().removeIf(e -> {
            if (keep.contains(e.getKey()) && RoadObjDeformer.sameEnds(e.getValue().get(0).curve,RoadObjDeformer.fitted(e.getKey(),shared))) return false;
            for (Part p : e.getValue()) { DIRTY.remove(p); p.releaseGpu(); }
            return true;
        });
        for (var segment : data.segments()) {
            if (PARTS.containsKey(segment)) continue;
            Template t = RoadClient.template(segment.template());
            if (t == null) continue;
            var curve = RoadObjDeformer.fitted(segment,shared);
            if (curve.length() < 1e-6) continue;
            int count = RoadObjDeformer.tiles(curve, t);
            Map<Long, Cell> cells = new HashMap<>();
            for (Cell c : t.cells()) cells.put(BlockPos.asLong(c.x(), c.y(), c.z()), c);
            List<Part> parts = new ArrayList<>();
            int step = Math.max(1, 16 / t.length());
            for (int i = 0; i < count; i += step) {
                int end = Math.min(count, i + step);
                parts.add(new Part(segment, curve, t, cells, i, end, count, false));
                parts.add(new Part(segment, curve, t, cells, i, end, count, true));
            }
            PARTS.put(segment, parts);
        }
        drawListDirty = true;
        cachedData = data;
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        draw(event.getPoseStack(),Minecraft.getInstance().renderBuffers().bufferSource(),
                event.getCamera().getPosition(),event.getFrustum(),false);
    }

    public static void shadow(com.mojang.blaze3d.vertex.PoseStack stack,
                              net.minecraft.client.renderer.MultiBufferSource.BufferSource source,Vec3 eye,
                              net.minecraft.client.renderer.culling.Frustum frustum) {
        draw(stack,source,eye,frustum,true);
    }

    private static void draw(com.mojang.blaze3d.vertex.PoseStack stack,
                             net.minecraft.client.renderer.MultiBufferSource.BufferSource source,Vec3 eye,
                             net.minecraft.client.renderer.culling.Frustum frustum,boolean shadow) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.level != RoadClient.levelOf()) return;
        var rgba=com.mojang.blaze3d.systems.RenderSystem.getShaderColor();
        float red=rgba[0],green=rgba[1],blue=rgba[2],alpha=rgba[3];
        boolean tinted=red!=1 || green!=1 || blue!=1 || alpha!=1;
        if(tinted)com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1,1,1,1);
        try {
            drawParts(mc,stack,source,eye,frustum,shadow);
        } finally {
            if(tinted)com.mojang.blaze3d.systems.RenderSystem.setShaderColor(red,green,blue,alpha);
        }
    }

    private static void drawParts(Minecraft mc,com.mojang.blaze3d.vertex.PoseStack stack,
                                  net.minecraft.client.renderer.MultiBufferSource.BufferSource source,Vec3 eye,
                                  net.minecraft.client.renderer.culling.Frustum frustum,boolean shadow) {
        refresh(mc, RoadClient.dataOf());
        Set<RenderType> used = new LinkedHashSet<>();
        int builds = 0, previews = 0;
        double reach = RoadLod.range(mc);
        double near = Math.min(144, Math.max(48, mc.options.renderDistance().get() * 12));
        if (drawListDirty) rebuildDrawList();
        if (!shadow) applyLightUpdates();
        // 优先补齐转头后新进入视野的路面。阴影不消耗主画面的首绘名额。
        if (!shadow) {
            Part[] first = new Part[4];
            for (Part p : drawList) {
                if (p.overlay || (p.batches != null && !p.provisional) || !frustum.isVisible(p.bounds)) continue;
                double d = p.bounds.distanceToSqr(eye);
                if (d > reach * reach) continue;
                int i = first.length - 1;
                if (first[i] != null && first[i].origin.distanceToSqr(eye) <= p.origin.distanceToSqr(eye)) continue;
                while (i > 0 && (first[i-1] == null || first[i-1].origin.distanceToSqr(eye) > p.origin.distanceToSqr(eye))) {
                    first[i] = first[i-1]; i--;
                }
                first[i] = p;
            }
            for (Part p : first) {
                if (p == null) break;
                p.bake(p.bounds.distanceToSqr(eye) > (near+8)*(near+8) && p.allowCoarse());
                DIRTY.remove(p); builds++;
            }
        }
        for (Part part : drawList) {
            double distance = part.bounds.distanceToSqr(eye);
            if (distance > (reach + 48) * (reach + 48)) {
                if (part.batches != null) { part.batches = null; part.releaseGpu(); part.bounds = part.initialBounds; }
                continue;
            }
            if (distance > reach * reach || !frustum.isVisible(part.bounds)) continue;
            double threshold = part.coarse ? near - 8 : near + 8;
            boolean far = distance > threshold * threshold && part.allowCoarse();
            if ((shadow ? builds < 1 && part.batches == null : builds < 4 &&
                    (part.batches == null || part.coarse != far || DIRTY.contains(part)))) {
                part.bake(far);
                DIRTY.remove(part); builds++;
            }
            // 突然转向时先显示模板顶面；限制超长线路一次性生成的临时网格数。
            if (!shadow && !part.overlay && part.batches == null && previews++ < 16) part.build(true, true);
            if (part.batches == null) continue;
            if (part.batches.isEmpty()) continue;
            Vec3 origin = part.origin;
            if (!part.provisional && part.ensureGpu()) {
                stack.pushPose();
                try {
                    stack.translate(origin.x - eye.x, origin.y - eye.y, origin.z - eye.z);
                    var pose = stack.last();
                    for (GpuBatch g : part.gpu) {
                        var layer = g.material.layer;
                        layer.setupRenderState();
                        try {
                            var shader = com.mojang.blaze3d.systems.RenderSystem.getShader();
                            if (shader == null) continue;
                            g.buffer.bind();
                            try {
                                g.buffer.drawWithShader(pose.pose(), com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix(), shader);
                            } finally { com.mojang.blaze3d.vertex.VertexBuffer.unbind(); }
                        } finally { layer.clearRenderState(); }
                    }
                } finally { stack.popPose(); }
                continue;
            }
            stack.pushPose();
            try {
                stack.translate(origin.x - eye.x, origin.y - eye.y, origin.z - eye.z);
                var pose = stack.last();
                for (Batch batch : part.batches) {
                    var layer = batch.material.layer;
                    used.add(layer);
                    VertexConsumer vc = source.getBuffer(layer);
                    boolean overlay = layer.format() == DefaultVertexFormat.NEW_ENTITY;
                    float[] d = batch.vertices;
                    var matrix = pose.pose();
                    for (int i = 0; i < d.length; i += STRIDE) {
                        int packed = batch.material.bright ? LightTexture.FULL_BRIGHT : Float.floatToRawIntBits(d[i + 9]);
                        putVertex(vc, matrix, overlay, d, i, packed);
                    }
                }
            } finally { stack.popPose(); }
        }
        if(!shadow) for (RenderType layer : used) source.endBatch(layer);
    }

    // 只沿纵向跨度较大的参数边细分，保持原模型顶点绕序与 UV 对应关系。
    static void emit(Floats out, RoadModelCapture.Quad face, RoadCurve curve, Template t,
                     Cell cell, int tile, int count, Vec3 origin, boolean far, Level level) {
        float[] v = face.vertices();
        int axis = t.forward().getAxis() == Direction.Axis.X ? 0 : 2;
        float a = Math.max(Math.abs(v[axis] - v[8 + axis]), Math.abs(v[24 + axis] - v[16 + axis]));
        float b = Math.max(Math.abs(v[axis] - v[24 + axis]), Math.abs(v[8 + axis] - v[16 + axis]));
        float span = Math.max(a, b);
        int n = far && span <= 1.00001f ? 1 : Math.max(1, Math.min(16, (int) Math.ceil(span * 2 - 1e-5)));
        int i0 = a >= b ? 0 : 8, i1 = (i0 + 8) % 32, i2 = (i0 + 16) % 32, i3 = (i0 + 24) % 32;
        for (int j = 0; j < n; j++) {
            float lo = (float) j / n, hi = (float) (j + 1) / n;
            int base = out.size;
            if (j == 0) corner(out, face, i0, i1, lo, curve, t, cell, tile, count, origin, level);
            else out.copyVertex(base - 3 * STRIDE);
            corner(out, face, i0, i1, hi, curve, t, cell, tile, count, origin, level);
            corner(out, face, i3, i2, hi, curve, t, cell, tile, count, origin, level);
            if (j == 0) corner(out, face, i3, i2, lo, curve, t, cell, tile, count, origin, level);
            else out.copyVertex(base - 2 * STRIDE);
        }
    }

    private static void corner(Floats out, RoadModelCapture.Quad face, int a, int b, float f,
                               RoadCurve curve, Template t, Cell cell, int tile, int count, Vec3 origin, Level level) {
        float[] v = face.vertices();
        Direction forward = t.forward(), right = forward.getClockWise();
        double x = lerp(v, a, b, f) - .5, y = lerp(v, a + 1, b + 1, f), z = lerp(v, a + 2, b + 2, f) - .5;
        var frame = RoadObjDeformer.vertexPlacement(curve, cell, t, .5 + along(right, x, z), y,
                .5 + along(forward, x, z), tile, count);
        Vec3 p = frame.position().subtract(origin);
        double nx = lerp(v, a + 5, b + 5, f), ny = lerp(v, a + 6, b + 6, f), nz = lerp(v, a + 7, b + 7, f);
        Vec3 n = frame.right().scale(along(right, nx, nz)).add(frame.up().scale(ny))
                .add(frame.forward().scale(along(forward, nx, nz))).normalize();
        int packed = face.bright() ? LightTexture.FULL_BRIGHT : sampleLight(level, frame.position().add(n.scale(.05)), n.y > .5);
        out.add((float) p.x); out.add((float) p.y); out.add((float) p.z);
        out.add(lerp(v, a + 3, b + 3, f)); out.add(lerp(v, a + 4, b + 4, f));
        out.add((float) n.x); out.add((float) n.y); out.add((float) n.z);
        out.add(Float.intBitsToFloat(face.color()));
        out.add(Float.intBitsToFloat(packed));
    }

    private static int sampleLight(Level level, Vec3 position, boolean upward) {
        if (level == null) return LightTexture.pack(0, 15);
        BlockPos pos = BlockPos.containing(position);
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return LightTexture.pack(0, 15);
        // 弯坡的可见顶面可能低于承载格顶面，不能从实心格内部采光。
        if (upward && level.getBrightness(LightLayer.SKY, pos) == 0) {
            for (int i = 0; i < 2 && com.hzy.lupai.road.RoadSurfaces.originalState(level, pos) != null; i++) {
                BlockPos above = pos.above();
                if (level.getBlockState(above).isAir()) { pos = above; break; }
                if (com.hzy.lupai.road.RoadSurfaces.originalState(level, above) == null) break;
                pos = above;
            }
        }
        return LightTexture.pack(level.getBrightness(LightLayer.BLOCK, pos), level.getBrightness(LightLayer.SKY, pos));
    }

    private static void putVertex(VertexConsumer vc, org.joml.Matrix4f pose, boolean overlay,
                                  float[] d, int i, int packed) {
        int color = Float.floatToRawIntBits(d[i + 8]);
        VertexConsumer v = pose == null ? vc.vertex(d[i], d[i + 1], d[i + 2])
                : vc.vertex(pose, d[i], d[i + 1], d[i + 2]);
        v = v.color(color >> 16 & 255, color >> 8 & 255, color & 255, color >>> 24).uv(d[i + 3], d[i + 4]);
        if (overlay) v = v.overlayCoords(OverlayTexture.NO_OVERLAY);
        v.uv2(packed).normal(d[i + 5], d[i + 6], d[i + 7]).endVertex();
    }

    private static float lerp(float[] v, int a, int b, float f) { return v[a] * (1 - f) + v[b] * f; }

    static final class Floats {
        private float[] values = new float[STRIDE * 64];
        private int size;
        void add(float value) {
            if (size == values.length) values = Arrays.copyOf(values, size * 2);
            values[size++] = value;
        }
        void copyVertex(int index) {
            if (size + STRIDE > values.length) values = Arrays.copyOf(values, size * 2);
            System.arraycopy(values, index, values, size, STRIDE);
            size += STRIDE;
        }
        float[] array() { return Arrays.copyOf(values, size); }
    }
}
