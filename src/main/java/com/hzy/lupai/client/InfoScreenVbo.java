package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.HighwayInfoScreenBlockEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
  * 高速信息屏的静态 VBO 缓存（与 GantryVbo / SignVbo / DecorVbo 同一套思路）：
  * 把屏幕外壳、横杆、主杆、桁架等 BAKED 静态元素按方块本地空间烘成按贴图分层（DARK_TEX / METAL_TEX 等）的
  * VertexBuffer，BER 里只登记本帧 pose，帧末 drawPending() 统一 drawWithShader；
  * LED 点阵动态面仍由 HighwayInfoScreenRenderer.drawLedFace 逐顶点绘制（不进 VBO）。
  * 签名 = 朝向 + 臂长 + 光照；光影 shadow pass 不接管，回退原逐顶点路径（保留长杆细分，影子正确）。
  * 异常时 disabled 置 true，renderer 自动回退逐顶点。
 */
public final class InfoScreenVbo {

    private static final class Layer {
        VertexBuffer vbo;
        int verts;
        ResourceLocation tex;
    }

    private static final class Inst {
        long sig;
        Layer[] layers = new Layer[0];
        long lastSeen;
        final Pending pending = new Pending();
    }

    private static final class Pending {
        Inst inst;
        final Matrix4f pose = new Matrix4f();
    }

    private record Draw(Layer ly, Matrix4f pose) {
    }

    private static final Map<Long, Inst> CACHE = new HashMap<>();
    private static final List<Pending> PENDING = new ArrayList<>();
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet SEEN = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static final Map<ResourceLocation, RenderType> RT = new HashMap<>();
    private static boolean disabled;
    private static Object lastLevel;
    private static boolean lastIris;
    private static long frameNo;
    private static boolean loggedBake, loggedDraw;

    private InfoScreenVbo() {
    }

    public static boolean isDisabled() { return disabled; }

    private static long mix(long h, long v) {
        return (h ^ v) * 1099511628211L;
    }

    private static long signature(HighwayInfoScreenBlockEntity be, int light) {
        long sig = 1469598103934665603L;
        sig = mix(sig, com.hzy.lupai.block.HighwayInfoScreenBlock.facingOf(be.getBlockState()));
        sig = mix(sig, be.getArmLength());
        sig = mix(sig, light);
        return sig;
    }

    /** BER 里调用：pose 是 BER 的原始 pose（view × 方块，尚未 translate(0.5)/rotate）。返回 true = 已接管（只用画 LED） */
    public static boolean trySubmit(HighwayInfoScreenBlockEntity be, int light, Matrix4f basePose) {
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
            // 光影 shadow pass：不接管，走原逐顶点路径（含长杆阴影细分）
            if (TrafficLightRenderer.shadowPassNow()) return false;
            long key = be.getBlockPos().asLong();
            if (!SEEN.add(key)) return true;

            HighwayInfoScreenRenderer.ensureModels();
            long sig = signature(be, light);
            Inst inst = CACHE.get(key);
            if (inst == null || inst.sig != sig) {
                Inst fresh = bake(be, light, sig);
                Inst old = CACHE.put(key, inst = fresh);
                if (old != null) closeLayers(old);
            }
            inst.lastSeen = frameNo;
            if (inst.layers.length > 0) {
                Pending pend = inst.pending;
                pend.inst = inst;
                pend.pose.set(basePose);
                PENDING.add(pend);
            }
            return true;
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 信息屏 VBO 烘焙失败，回退逐顶点渲染: {}", t.toString());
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

    private static Inst bake(HighwayInfoScreenBlockEntity be, int light, long sig) {
        LinkedHashMap<ResourceLocation, BufferBuilder> bufs = new LinkedHashMap<>();
        PoseStack local = new PoseStack();
        local.translate(0.5f, 0.0f, 0.5f);
        int facing = com.hzy.lupai.block.HighwayInfoScreenBlock.facingOf(be.getBlockState());
        local.mulPose(Axis.YP.rotationDegrees(180f - facing * 90f));
        HighwayInfoScreenRenderer.buildStatic(be, local, light, tex -> bb(bufs, tex));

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
            Lupai.LOG.info("[lupai] 信息屏 VBO 已接管渲染: 首次烘焙 pos={} 层={} 顶点={}",
                    be.getBlockPos().toShortString(), layers.size(), tv);
        }
        return inst;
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
        PENDING.clear();
        SEEN.clear();
    }

    /** 帧末统一绘制（AFTER_BLOCK_ENTITIES，在 ClientSetup 的帧末钩子里与 GantryVbo/SignVbo 同处调用） */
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
            LinkedHashMap<ResourceLocation, List<Draw>> byTex = new LinkedHashMap<>();
            for (Pending p : PENDING) {
                if (p.inst == null) continue;
                for (Layer ly : p.inst.layers) {
                    if (ly == null || ly.vbo == null) continue;
                    byTex.computeIfAbsent(ly.tex, k -> new ArrayList<>()).add(new Draw(ly, p.pose));
                }
            }
            if (byTex.isEmpty()) return;
            var shader = GameRenderer.getRendertypeEntityCutoutNoCullShader();
            if (shader == null) return;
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
            if (!loggedDraw) {
                loggedDraw = true;
                int tv = 0, tl = 0;
                for (Pending p : PENDING) {
                    if (p.inst == null) continue;
                    for (Layer ly : p.inst.layers) if (ly != null && ly.vbo != null) { tv += ly.verts; tl++; }
                }
                Lupai.LOG.info("[lupai] 信息屏 VBO 绘制正常: 本帧 {} 个 VBO / {} 顶点 / {} 个实例", tl, tv, PENDING.size());
            }
            if (frameNo % 300 == 0) cleanup();
        } catch (Throwable t) {
            disabled = true;
            clearAll();
            Lupai.LOG.warn("[lupai] 信息屏 VBO 绘制失败，回退逐顶点渲染: {}", t.toString());
        } finally {
            PENDING.clear();
            SEEN.clear();
        }
    }

    private static void cleanup() {
        var it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            if (frameNo - en.getValue().lastSeen > 600L) {
                closeLayers(en.getValue());
                it.remove();
            }
        }
    }
}
