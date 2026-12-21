package com.hzy.lupai.client.road;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.road.RoadCurve;
import com.hzy.lupai.road.RoadData.Cell;
import com.hzy.lupai.road.RoadData.Segment;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 连续道路曲面：模板烘焙四边形沿曲线精确变形，按快照版本缓存世界坐标顶点。
 * 用原版 cutout RenderType + 缓冲源绘制，交给游戏/光影管线处理贴图与相机矩阵；
 * 每个面先按世界法线校验绕序，避免背面被剔除导致末端开洞。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT)
public final class RoadSurfaceRenderer {
    private static final int STRIDE = 8;
    private static final double MAX_DIST_SQ = 180 * 180;

    private static final class Mesh {
        final Vec3 center;
        final double radius;
        final float[] data;
        Mesh(Vec3 center, double radius, float[] data) { this.center = center; this.radius = radius; this.data = data; }
    }

    private static Snapshot cachedData;
    private static Object cachedLevel;
    private static Object cachedModels;
    private static List<Mesh> meshes = List.of();

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.level != RoadClient.levelOf()) return;
        Snapshot data = RoadClient.dataOf();
        Object models = mc.getModelManager();
        if (cachedLevel != mc.level || cachedModels != models || cachedData != data) {
            cachedData = data; cachedLevel = mc.level; cachedModels = models;
            rebuildCache(mc, data);
        }
        if (meshes.isEmpty()) return;
        Camera cam = event.getCamera();
        Vec3 eye = cam.getPosition();
        // 顶点交给原版缓冲管线，矩阵只做视图变换；投影由 shader 统一处理，不能再乘一次投影。
        Matrix4f matrix = new Matrix4f();
        matrix.rotateX((float) Math.toRadians(cam.getXRot()));
        matrix.rotateY((float) Math.toRadians(cam.getYRot() + 180f));
        matrix.translate((float) -eye.x, (float) -eye.y, (float) -eye.z);
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        try {
            VertexConsumer vc = buffer.getBuffer(RenderType.cutout());
            for (Mesh mesh : meshes) {
                double reach = Math.sqrt(mesh.radius * mesh.radius + MAX_DIST_SQ) + mesh.radius;
                if (mesh.center.distanceToSqr(eye) > reach * reach) continue;
                float[] d = mesh.data;
                for (int i = 0; i < d.length; i += STRIDE) {
                    vc.vertex(matrix, d[i], d[i + 1], d[i + 2]).color(255, 255, 255, 255)
                            .uv(d[i + 3], d[i + 4]).uv2(0x00F000F0)
                            .normal(d[i + 5], d[i + 6], d[i + 7]).endVertex();
                }
            }
            buffer.endBatch(RenderType.cutout());
        } catch (RuntimeException error) {
            Lupai.LOG.warn("[road] 连续路面绘制失败（本帧跳过）", error);
        }
    }

    private static void rebuildCache(Minecraft mc, Snapshot data) {
        long start = System.nanoTime();
        List<Mesh> built = new ArrayList<>();
        Map<String, Template> templates = new HashMap<>();
        for (Template t : data.templates()) templates.put(t.name(), t);
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        for (Segment s : data.segments()) {
            Template template = templates.get(s.template());
            if (template == null || template.cells().isEmpty()) continue;
            RoadCurve curve = RoadDraft.curve(s);
            double len = curve.length();
            if (len < 1e-6) continue;
            int tiles = Math.max(1, (int) Math.ceil(len / Math.max(1, template.length())));
            double width = template.width();
            int length = template.length();
            Map<Long, Cell> cells = new HashMap<>();
            for (Cell c : template.cells()) cells.put(key(c.x(), c.y(), c.z()), c);
            FloatList out = new FloatList();
            for (Cell cell : template.cells()) {
                BlockState state = cell.state();
                if (state == null || state.isAir()) continue;
                ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(state.getBlock());
                if (id != null && id.getPath().startsWith("fishbone_line_")) continue;
                BakedModel model = dispatcher.getBlockModel(state);
                if (model == null) continue;
                boolean full = state.canOcclude();
                for (int tile = 0; tile < tiles; tile++) {
                    for (Direction dir : Direction.values()) {
                        boolean boundary = (dir == Direction.NORTH && cell.z() == 0)
                                || (dir == Direction.SOUTH && cell.z() == length - 1)
                                || (dir == Direction.WEST && cell.x() == 0)
                                || (dir == Direction.EAST && cell.x() == template.width() - 1);
                        if (full && !boundary && hasOpaque(cells, cell, dir)) continue;
                        List<BakedQuad> quads = model.getQuads(state, dir, mc.level.random);
                        for (BakedQuad quad : quads) emitQuad(out, quad, cell, curve, tiles, width, length, dir, tile);
                    }
                }
            }
            Vec3 center = Vec3.atCenterOf(s.a()).add(Vec3.atCenterOf(s.b())).scale(.5);
            double radius = center.distanceTo(Vec3.atCenterOf(s.a())) + template.width() + template.height() + 8;
            built.add(new Mesh(center, radius, out.toArray()));
        }
        meshes = built;
        Lupai.LOG.info("[road] 连续路面网格重建：{} 段，耗时 {} ms", built.size(), (System.nanoTime() - start) / 1_000_000);
    }

    private static boolean hasOpaque(Map<Long, Cell> cells, Cell cell, Direction dir) {
        Cell n = cells.get(key(cell.x() + dir.getStepX(), cell.y() + dir.getStepY(), cell.z() + dir.getStepZ()));
        return n != null && n.state() != null && !n.state().isAir() && n.state().canOcclude();
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0xFFFF) << 32) | ((long) (y & 0xFFFF) << 16) | (z & 0xFFFF);
    }

    private static void emitQuad(FloatList out, BakedQuad quad, Cell cell, RoadCurve curve,
                                 int tiles, double width, int length, Direction dir, int tile) {
        int[] raw = quad.getVertices();
        int stride = raw.length / 4;
        if (stride < 6) return;
        float[][] p = new float[4][3], uv = new float[4][2];
        for (int i = 0; i < 4; i++) {
            int b = i * stride;
            p[i][0] = Float.intBitsToFloat(raw[b]);
            p[i][1] = Float.intBitsToFloat(raw[b + 1]);
            p[i][2] = Float.intBitsToFloat(raw[b + 2]);
            uv[i][0] = Float.intBitsToFloat(raw[b + 4]);
            uv[i][1] = Float.intBitsToFloat(raw[b + 5]);
        }
        double maxDz = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) & 3;
            maxDz = Math.max(maxDz, Math.abs(p[j][2] - p[i][2]));
        }
        int n = Math.max(1, Math.min(6, (int) Math.ceil(maxDz * 2)));
        n = Math.max(n, (int) Math.ceil(Math.max(Math.abs(p[1][0] - p[0][0]), Math.abs(p[2][0] - p[3][0])) * 2));
        n = Math.max(n, (int) Math.ceil(Math.max(Math.abs(p[3][1] - p[0][1]), Math.abs(p[2][1] - p[1][1])) * 2));
        n = Math.min(n, 8);
        float nx = -dir.getStepX(), ny = -dir.getStepY(), nz = -dir.getStepZ();
        for (int a = 0; a < n; a++) {
            double s0 = (double) a / n, s1 = (double) (a + 1) / n;
            float[][] v = {
                    corner(p, uv, 0, 1, s0, cell, curve, tiles, width, length, nx, ny, nz, tile),
                    corner(p, uv, 3, 2, s0, cell, curve, tiles, width, length, nx, ny, nz, tile),
                    corner(p, uv, 3, 2, s1, cell, curve, tiles, width, length, nx, ny, nz, tile),
                    corner(p, uv, 0, 1, s1, cell, curve, tiles, width, length, nx, ny, nz, tile)
            };
            // Minecraft 模型面从外侧看为顺时针，正面法线与 (v1-v0)×(v2-v0) 相反。
            float ax = v[1][0] - v[0][0], ay = v[1][1] - v[0][1], az = v[1][2] - v[0][2];
            float bx = v[2][0] - v[0][0], by = v[2][1] - v[0][1], bz = v[2][2] - v[0][2];
            float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
            if (cx * nx + cy * ny + cz * nz > 0) { float[] t = v[1]; v[1] = v[3]; v[3] = t; }
            for (float[] f : v) for (float x : f) out.add(x);
        }
    }

    private static float[] corner(float[][] p, float[][] uv, int i0, int i1, double s,
                                  Cell cell, RoadCurve curve, int tiles, double width, int length,
                                  float nx, float ny, float nz, int tile) {
        float f = (float) s;
        double vx = p[i0][0] + (p[i1][0] - p[i0][0]) * f;
        double vy = p[i0][1] + (p[i1][1] - p[i0][1]) * f;
        double vz = p[i0][2] + (p[i1][2] - p[i0][2]) * f;
        float u = (float) (uv[i0][0] + (uv[i1][0] - uv[i0][0]) * f);
        float vv = (float) (uv[i0][1] + (uv[i1][1] - uv[i0][1]) * f);
        double right = cell.x() + vx - width * 0.5;
        double tParam = (tile + (cell.z() + vz) / length) / tiles;
        var frame = curve.frame(tParam, 0, 0);
        Vec3 pos = frame.position().add(frame.right().scale(right)).add(frame.up().scale(cell.y() + vy + 0.001));
        Vec3 normal = frame.right().scale(nx).add(frame.up().scale(ny)).add(frame.forward().scale(nz));
        return new float[]{(float) pos.x, (float) pos.y, (float) pos.z, u, vv, (float) normal.x, (float) normal.y, (float) normal.z};
    }

    private static final class FloatList {
        private float[] values = new float[STRIDE * 256];
        private int size;
        void add(float v) {
            if (size == values.length) values = java.util.Arrays.copyOf(values, values.length * 2);
            values[size++] = v;
        }
        float[] toArray() { return java.util.Arrays.copyOf(values, size); }
    }
}
