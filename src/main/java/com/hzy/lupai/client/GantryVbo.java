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

    private static final class Pending {
        Inst inst;
        Matrix4f pose;
    }

    private record Draw(Layer ly, Matrix4f pose) {
    }

    private static final Map<Long, Inst> CACHE = new HashMap<>();
    private static final List<Pending> PENDING = new ArrayList<>();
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
    }
    private static final Map<ResourceLocation, Group> GROUPS = new LinkedHashMap<>();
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
            if (iris && !frameViewSet) {
                FRAME_VIEW.set(basePose);
                BlockPos bp0 = be.getBlockPos();
                FRAME_VIEW.translate(-bp0.getX(), -bp0.getY(), -bp0.getZ());
                frameViewSet = true;
            }

            GantryRenderer.ensure();
            long sig = signature(be, light);
            Inst inst = CACHE.get(key);
            if (inst == null || inst.sig != sig) {
                Inst fresh = bake(be, light, sig);
                fresh.be = be; fresh.light = light;
                gDirty = true;
                Inst old = CACHE.put(key, inst = fresh);
                if (old != null) closeLayers(old);
            }
            inst.lastSeen = frameNo;
            if (inst.layers.length > 0) {
                Pending pend = new Pending();
                pend.inst = inst;
                pend.pose = new Matrix4f(basePose);
                PENDING.add(pend);
            }
            return true;
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 龙门架 VBO 烘焙失败，回退逐顶点渲染: {}", t.toString());
            return false;
        }
    }

    private static BufferBuilder bb(Map<ResourceLocation, BufferBuilder> bufs, ResourceLocation tex) {
        return bufs.computeIfAbsent(tex, k -> {
            BufferBuilder b = new BufferBuilder(1 << 15);
            b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            return b;
        });
    }

    /** 写一座龙门架的几何到按贴图分的 BufferBuilder；origin=null 本地（无光影 per-BE），非 null 世界坐标（光影组 VBO） */
    private static void emitGeometry(GantryBlockEntity be, int light, Matrix4f origin, LinkedHashMap<ResourceLocation, BufferBuilder> bufs) {
        PoseStack local = new PoseStack();
        if (origin != null) local.mulPoseMatrix(origin);
        local.translate(0.5f, 0.0f, 0.5f);
        Direction dir = be.getBlockState().getValue(com.hzy.lupai.block.GantryBlock.FACING);
        local.mulPose(Axis.YP.rotationDegrees(180f - dir.toYRot() + 180f));
        GantryRenderer.buildBody(be, local, light, tex -> bb(bufs, tex));
    }

    private static Inst bake(GantryBlockEntity be, int light, long sig) {
        LinkedHashMap<ResourceLocation, BufferBuilder> bufs = new LinkedHashMap<>();
        emitGeometry(be, light, null, bufs);
        List<Layer> layers = new ArrayList<>();
        for (var en : bufs.entrySet()) {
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
            Layer ly = new Layer();
            ly.vbo = vbo;
            ly.verts = n;
            ly.tex = en.getKey();
            layers.add(ly);
        }
        Inst inst = new Inst();
        inst.sig = sig;
        inst.layers = layers.toArray(new Layer[0]);
        if (!loggedBake) {
            loggedBake = true;
            int tv = 0;
            for (Layer ly : layers) tv += ly.verts;
            Lupai.LOG.info("[lupai] 龙门架 VBO 已接管渲染: 首次烘焙 pos={} 层={} 顶点={}",
                    be.getBlockPos().toShortString(), layers.size(), tv);
        }
        return inst;
    }

    /** 光影模式：把全部已登记龙门架按世界坐标重新烘进按贴图分组的组 VBO（只在脏时重建） */
    private static void rebuildGroups() {
        LinkedHashMap<ResourceLocation, BufferBuilder> bufs = new LinkedHashMap<>();
        int nc = 0;
        for (Inst ins : CACHE.values()) {
            if (ins.be == null) continue;
            int px = ins.be.getBlockPos().getX(), py = ins.be.getBlockPos().getY(), pz = ins.be.getBlockPos().getZ();
            emitGeometry(ins.be, ins.light, new Matrix4f().translation(px, py, pz), bufs);
            nc++;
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
            g.tex = en.getKey();
            g.vbo = vbo;
            g.verts = n;
            GROUPS.put(en.getKey(), g);
        }
        int tv = 0;
        for (Group g : GROUPS.values()) tv += g.verts;
        Lupai.LOG.info("[lupai] 龙门架 VBO 光影组批重建: 组={} 顶点={} 实例={}", GROUPS.size(), tv, nc);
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
        PENDING.clear();
        SEEN.clear();
    }

    /** 帧末统一绘制（AFTER_BLOCK_ENTITIES，与红绿灯 drawPendingBodies / DecorVbo / SignVbo 同一处调用） */
    public static void drawPending() {
        if (PENDING.isEmpty()) {
            SEEN.clear();
            return;
        }
        frameNo++;
        try {
            if (disabled) return;
            Matrix4f proj = RenderSystem.getProjectionMatrix();
            if (TrafficLightRenderer.shadowPassNow()) return;
            var shader = GameRenderer.getRendertypeEntityCutoutNoCullShader();
            if (shader == null) return;
            boolean iris = TrafficLightRenderer.irisInUse();
            if (iris) {
                if (frameNo % 30 == 0) pruneMissing();
                if (gDirty) { rebuildGroups(); gDirty = false; }
                int gd = 0;
                for (Group g : GROUPS.values()) {
                    if (g.vbo == null || g.verts <= 0) continue;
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
                    Lupai.LOG.info("[lupai] 龙门架 VBO(光影组批) 绘制正常: 组={} 顶点={} 实例={}", GROUPS.size(), tv, CACHE.size());
                }
            } else {
                LinkedHashMap<ResourceLocation, List<Draw>> byTex = new LinkedHashMap<>();
                for (Pending p : PENDING) {
                    if (p.inst == null) continue;
                    for (Layer ly : p.inst.layers) {
                        if (ly == null || ly.vbo == null) continue;
                        byTex.computeIfAbsent(ly.tex, k -> new ArrayList<>()).add(new Draw(ly, p.pose));
                    }
                }
                for (var en : byTex.entrySet()) {
                    ResourceLocation tex = en.getKey();
                    RenderType rt = RT.computeIfAbsent(tex, RenderType::entityCutoutNoCull);
                    rt.setupRenderState();
                    RenderSystem.setShaderTexture(0, tex);
                    for (Draw d : en.getValue()) {
                        Layer ly = d.ly;
                        if (ly.vbo == null || ly.verts <= 0) continue;
                        ly.vbo.bind();
                        ly.vbo.drawWithShader(d.pose, proj, shader);
                        VertexBuffer.unbind();
                    }
                    rt.clearRenderState();
                }
            }
            if (!loggedDraw) {
                loggedDraw = true;
                int tv = 0, tl = 0;
                for (Pending p : PENDING) {
                    if (p.inst == null) continue;
                    for (Layer ly : p.inst.layers) if (ly != null && ly.vbo != null) { tv += ly.verts; tl++; }
                }
                Lupai.LOG.info("[lupai] 龙门架 VBO 绘制正常: 本帧 {} 个 VBO / {} 顶点 / {} 个实例", tl, tv, PENDING.size());
            }
            if (frameNo % 300 == 0) cleanup();
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 龙门架 VBO 绘制失败，回退逐顶点渲染: {}", t.toString());
        } finally {
            PENDING.clear();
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
