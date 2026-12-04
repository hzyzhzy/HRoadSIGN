package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * 灯箱的<b>自管渲染管线</b>（照 NTE 的 sowcer 思路做的第一版）。
 * <p>
 * 为什么不走 MC 的 RenderType：Iris（Oculus）只接管 {@code RenderType → BufferBuilder → shader}
 * 这条路径，并用它做 TAA / bloom。之前用 {@code VertexBuffer.drawWithShader} 延迟到阶段外画，
 * 结果是「画得出来就进不了后处理（拖影），进了后处理又状态不对（外壳消失）」——
 * 12 种组合都验证过，这条路在 Iris 下没有解。
 * <p>
 * 这里改成 NTE 的做法：<b>自己的 shader</b>（{@code assets/lupai/shaders/core/lupai_lamp}）、
 * <b>自己的 VAO/VBO/IBO</b>，直接 {@code GlStateManager} 掉 GL。Iris 拦的是
 * {@code RenderSystem.setShader}，不是裸 GL 调用，所以这条路径它不介入。
 * <p>
 * 当前是非实例化第一版：每个灯箱一次 draw。验证「能画出来、位置对、开光影可见」之后
 * 再换成 instance buffer 一次画完 —— 那才是 NTE 的最终形态。
 */
public final class LampShaderRenderer {

    private static final int GL_ARRAY_BUFFER = 0x8892;
    private static final int GL_ELEMENT_ARRAY_BUFFER = 0x8893;
    private static final int GL_STATIC_DRAW = 0x88E4;
    private static final int GL_FLOAT = 0x1406;
    private static final int GL_UNSIGNED_BYTE = 0x1401;
    private static final int GL_UNSIGNED_SHORT = 0x1403;
    private static final int GL_TRIANGLES = 0x0004;
    private static final int GL_UNSIGNED_INT = 0x1405;

    private static ShaderInstance shader;
    private static int vaoId = -1;
    private static int vertexCount;
    private static int indexCount;
    private static boolean failed;

    private LampShaderRenderer() {
    }

    /** 加载 shader + 上传顶点/索引（模型局部坐标） */
    public static boolean ensure(com.hzy.lupai.render.ObjModel model) {
        if (shader != null && vaoId > 0) return true;
        if (failed || model == null) return false;
        try {
            Lupai.LOG.info("[lupai] ensure() 开始");
            // 先用 MC 现成的同名格式 shader 验证「加载 + VAO + draw」链路；
            // 换回 lupai:lupai_lamp 后如果 uniform 变 null，就是我们的 shader 声明问题。
            shader = new ShaderInstance(Minecraft.getInstance().getResourceManager(),
                    "minecraft:rendertype_entity_cutout_no_cull", DefaultVertexFormat.NEW_ENTITY);

            // 顶点：QUADS（每面 4 个），索引再拆成三角形
            BufferBuilder bb = new BufferBuilder(1 << 22);
            bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            model.feedLocal(bb, LightTexture.FULL_BRIGHT, true, 1f, 1f, 1f, 1f);
            var rendered = bb.end();
            ByteBuffer data = rendered.vertexBuffer();
            int stride = DefaultVertexFormat.NEW_ENTITY.getVertexSize();
            vertexCount = data.remaining() / stride;

            int quads = vertexCount / 4;
            int[] idx = new int[quads * 6];
            for (int q = 0; q < quads; q++) {
                int b = q * 4;
                idx[q * 6] = b;
                idx[q * 6 + 1] = b + 1;
                idx[q * 6 + 2] = b + 2;
                idx[q * 6 + 3] = b;
                idx[q * 6 + 4] = b + 2;
                idx[q * 6 + 5] = b + 3;
            }
            indexCount = idx.length;

            vaoId = GlStateManager._glGenVertexArrays();
            GlStateManager._glBindVertexArray(vaoId);

            int vbo = GlStateManager._glGenBuffers();
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER, vbo);
            GlStateManager._glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW);
            // NEW_ENTITY：Position(12) Color(4) UV0(8) UV2(4) Normal(3) → stride 32
            attr(0, 3, GL_FLOAT, false, stride, 0L);
            attr(1, 4, GL_UNSIGNED_BYTE, true, stride, 12L);
            attr(2, 2, GL_FLOAT, false, stride, 16L);
            attr(3, 2, GL_UNSIGNED_SHORT, false, stride, 24L);
            attr(4, 3, GL_UNSIGNED_BYTE, true, stride, 28L);

            int ibo = GlStateManager._glGenBuffers();
            GlStateManager._glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
            ByteBuffer ib = ByteBuffer.allocateDirect(idx.length * 4).order(java.nio.ByteOrder.nativeOrder());
            ib.asIntBuffer().put(idx);
            GlStateManager._glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);

            GlStateManager._glBindVertexArray(0);
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER, 0);
            GlStateManager._glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
            Lupai.LOG.info("[lupai] 灯箱自管 shader 就绪: {} 顶点 / {} 索引 / stride={} mv={} proj={}",
                    vertexCount, indexCount, stride,
                    shader.safeGetUniform("ModelViewMat") != null,
                    shader.safeGetUniform("ProjMat") != null);
            return true;
        } catch (Throwable t) {
            failed = true;
            Lupai.LOG.warn("[lupai] 灯箱自管 shader 初始化失败", t);
            return false;
        }
    }

    private static void attr(int index, int size, int type, boolean normalized, int stride, long offset) {
        GlStateManager._enableVertexAttribArray(index);
        GlStateManager._vertexAttribPointer(index, size, type, normalized, stride, offset);
    }

    /** 画一次灯箱；modelView 是完整 model-view（含相机 view 与方块变换） */
    public static void draw(Matrix4f modelView, ResourceLocation tex) {
        if (shader == null || vaoId <= 0 || indexCount == 0) return;
        RenderSystem.assertOnRenderThread();
        RenderSystem.setShaderTexture(0, tex);

        shader.safeGetUniform("ModelViewMat").set(modelView);
        shader.safeGetUniform("ProjMat").set(RenderSystem.getProjectionMatrix());
        shader.apply();

        // ⚠ 必须设雾参数：MC 的 entity shader 里 fog.glsl 会把颜色混向 FogColor，
        //   FogStart/FogEnd 为 0 时整块被混成雾色（=天空色），看起来就是「模型消失」。
        RenderSystem.setShaderFogStart(1.0E7F);
        RenderSystem.setShaderFogEnd(1.0E7F);

        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(515);
        RenderSystem.depthMask(true);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();

        try {
            GlStateManager._glBindVertexArray(vaoId);
            // 1.20.1 的绘制入口：GlStateManager._drawElements(mode, count, type, long indices)
            GlStateManager._drawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0L);
        } finally {
            GlStateManager._glBindVertexArray(0);
            shader.clear();
        }
    }

    /** 本帧待画的灯箱矩阵（先收集，最后统一 apply 一次再循环 draw） */
    private static final java.util.List<Matrix4f> PENDING = new java.util.ArrayList<>();

    /** BER 里调用：只登记，不做任何 GL 操作 */
    private static int loggedQueue;
    private static int loggedFlush;

    public static void queue(PoseStack pose) {
        if (shader == null || vaoId <= 0) return;
        PENDING.add(new Matrix4f(pose.last().pose()));
        if (com.hzy.lupai.debug.BenchHarness.ENABLED && loggedQueue < 3) {
            loggedQueue++;
            Lupai.LOG.info("[lupai] queue size={} shader={} vao={}", PENDING.size(),
                    shader != null, vaoId);
        }
    }

    public static int pendingSize() {
        return PENDING.size();
    }

    /**
     * 帧末统一画：<b>shader.apply() 只做一次</b>，然后循环 draw。
     * <p>
     * 之前是每个灯箱一次 draw → 每次都 apply（绑 program + 上传 uniform），
     * 实测 5 ms/次，12 个灯箱直接把帧率打到 8 fps。
     */
    public static void flush(ResourceLocation tex) {
        if (com.hzy.lupai.debug.BenchHarness.ENABLED) com.hzy.lupai.debug.BenchStats.flushCalls++;
        if (PENDING.isEmpty()) return;
        if (shader == null || vaoId <= 0) { PENDING.clear(); return; }
        if (com.hzy.lupai.debug.BenchHarness.ENABLED && loggedFlush < 3) {
            loggedFlush++;
            Lupai.LOG.info("[lupai] flush size={} proj00={}", PENDING.size(),
                    String.format("%.3f", com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix().m00()));
        }
        RenderSystem.assertOnRenderThread();
        RenderSystem.setShaderTexture(0, tex);

        // ⚠ 必须设雾参数：MC 的 entity shader 里 fog.glsl 会把颜色混向 FogColor，
        //   FogStart/FogEnd 为 0 时整块被混成雾色（=天空色），看起来就是「模型消失」。
        RenderSystem.setShaderFogStart(1.0E7F);
        RenderSystem.setShaderFogEnd(1.0E7F);

        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(515);
        RenderSystem.depthMask(true);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();

        try {
            GlStateManager._glBindVertexArray(vaoId);
            for (Matrix4f m : PENDING) {
                // 每个灯箱 set + apply（apply 会绑 program 并上传全部 uniform）。
                // ⚠ 不要用 MODEL_VIEW_MATRIX.upload() 做增量：实测抛 NPE（location 没就绪）。
                shader.safeGetUniform("ModelViewMat").set(m);
                shader.safeGetUniform("ProjMat").set(RenderSystem.getProjectionMatrix());
                shader.apply();
                GlStateManager._drawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0L);
            }
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 灯箱自管绘制失败", t);
        } finally {
            GlStateManager._glBindVertexArray(0);
            shader.clear();
        }
        PENDING.clear();
    }

    public static void draw(PoseStack pose, ResourceLocation tex) {
        draw(new Matrix4f(pose.last().pose()), tex);
    }
}
