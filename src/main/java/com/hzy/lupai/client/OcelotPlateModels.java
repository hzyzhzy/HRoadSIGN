package com.hzy.lupai.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 参照 Ocelotsign 模组（wallroadsign/extra）搬来的「其他形状路牌模型」渲染：
 * 模型是其像素块拼成的 JSON 方块模型（圆牌 *_round / 警告三角 warning / 让行倒三角 yield / 停车八角 stop / 矩形 middle）。
 * 资源已拷到 assets/lupai/models/ocelot/*.json 与 textures/sign/ocelot/*.png。
 */
public final class OcelotPlateModels {
    private static final float[][] QUAD_UV = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};

    private static final class Quad {
        final float[] p = new float[12];   // 4 vertices × xyz（模型坐标，单位 1/16 格）
        final float[] uv = new float[8];
        final float nx, ny, nz;
        Quad(float nx, float ny, float nz) { this.nx = nx; this.ny = ny; this.nz = nz; }
    }

    public static final class Plate {
        public final String tex;
        public final List<Quad> quads;
        Plate(String tex, List<Quad> quads) { this.tex = tex; this.quads = quads; }
    }

    private static final Map<String, Plate> CACHE = new HashMap<>();

    private OcelotPlateModels() {
    }

    /** 模型键 → 贴图文件名（不含 .png） */
    private static String texOf(String key) {
        return switch (key) {
            case "yield" -> "warning_red_stroke";
            case "rect" -> "rect";
            default -> key;
        };
    }

    private static String pathOf(String key) {
        if ("rect".equals(key)) return "/assets/lupai/models/ocelot/rect.json";
        return "/assets/lupai/models/ocelot/" + key + ".json";
    }

    private static void addFace(List<Quad> out, float x0, float y0, float z0, float x1, float y1, float z1,
                                String face, float[] uv, float ts) {
        // 模型坐标 x 右、y 上、z 南（+Z 为牌面正面）
        float[][] pos;
        float nx, ny, nz;
        switch (face) {
            case "south" -> { // +Z
                pos = new float[][]{{x0, y1, z1}, {x1, y1, z1}, {x1, y0, z1}, {x0, y0, z1}};
                nx = 0; ny = 0; nz = 1;
            }
            case "north" -> { // -Z
                pos = new float[][]{{x1, y1, z0}, {x0, y1, z0}, {x0, y0, z0}, {x1, y0, z0}};
                nx = 0; ny = 0; nz = -1;
            }
            case "west" -> { // -X
                pos = new float[][]{{x0, y1, z0}, {x0, y1, z1}, {x0, y0, z1}, {x0, y0, z0}};
                nx = -1; ny = 0; nz = 0;
            }
            case "east" -> { // +X
                pos = new float[][]{{x1, y1, z1}, {x1, y1, z0}, {x1, y0, z0}, {x1, y0, z1}};
                nx = 1; ny = 0; nz = 0;
            }
            case "up" -> { // +Y
                pos = new float[][]{{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
                nx = 0; ny = 1; nz = 0;
            }
            case "down" -> { // -Y
                pos = new float[][]{{x0, y0, z1}, {x1, y0, z1}, {x1, y0, z0}, {x0, y0, z0}};
                nx = 0; ny = -1; nz = 0;
            }
            default -> { return; }
        }
        Quad q = new Quad(nx, ny, nz);
        float u1 = uv[0] / ts, v1 = uv[1] / ts, u2 = uv[2] / ts, v2 = uv[3] / ts;
        float[] us = {u1, u2, u2, u1}, vs = {v1, v1, v2, v2};
        for (int i = 0; i < 4; i++) {
            q.p[i * 3] = pos[i][0]; q.p[i * 3 + 1] = pos[i][1]; q.p[i * 3 + 2] = pos[i][2];
            q.uv[i * 2] = us[i]; q.uv[i * 2 + 1] = vs[i];
        }
        out.add(q);
    }

    public static Plate get(String key) {
        if (CACHE.containsKey(key)) return CACHE.get(key);
        List<Quad> quads = new ArrayList<>();
        try (var in = OcelotPlateModels.class.getResourceAsStream(pathOf(key))) {
            if (in == null) { CACHE.put(key, null); return null; }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            float ts = 16f;
            JsonArray tsa = root.getAsJsonArray("texture_size");
            if (tsa != null && tsa.size() > 0) {
                float t0 = tsa.get(0).getAsFloat();
                if (t0 > 0) ts = t0;
            }
            for (JsonElement ee : root.getAsJsonArray("elements")) {
                JsonObject e = ee.getAsJsonObject();
                if (e.has("rotation") && e.getAsJsonObject("rotation").has("angle")) {
                    float ang = e.getAsJsonObject("rotation").get("angle").getAsFloat();
                    if (Math.abs(ang) > 0.01f) continue; // 我们的形状模型没有旋转块；有就跳过
                }
                JsonArray fr = e.getAsJsonArray("from"), to = e.getAsJsonArray("to");
                float x0 = fr.get(0).getAsFloat(), y0 = fr.get(1).getAsFloat(), z0 = fr.get(2).getAsFloat();
                float x1 = to.get(0).getAsFloat(), y1 = to.get(1).getAsFloat(), z1 = to.get(2).getAsFloat();
                JsonObject faces = e.getAsJsonObject("faces");
                for (String fn : new String[]{"north", "south", "east", "west", "up", "down"}) {
                    if (!faces.has(fn)) continue;
                    JsonObject f = faces.getAsJsonObject(fn);
                    float[] uv = {0, 0, ts, ts};
                    if (f.has("uv")) {
                        JsonArray ua = f.getAsJsonArray("uv");
                        for (int i = 0; i < 4 && i < ua.size(); i++) uv[i] = ua.get(i).getAsFloat();
                    }
                    addFace(quads, x0, y0, z0, x1, y1, z1, fn, uv, ts);
                }
            }
        } catch (Throwable t) {
            CACHE.put(key, null);
            return null;
        }
        Plate p = new Plate(texOf(key), quads);
        CACHE.put(key, p);
        return p;
    }

    /**
     * 在牌位处渲染形状模型：
     * @param cx      牌位中心 X（模型局部，=0）
     * @param cy      牌位中心 Y（上槽 2.9375 / 下槽 1.75）
     * @param zFront  牌板正面 Z（~0.086）
     * @param scale   模型 0..16 → 牌位 1.125 格：0.0703125
     */
    public static void render(PoseStack pose, MultiBufferSource buf, int light, String key,
                              float cx, float cy, float zFront, float scale) {
        Plate p = get(key);
        if (p == null) return;
        ResourceLocation rl = new ResourceLocation("lupai", "textures/sign/ocelot/" + p.tex + ".png");
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutout(rl));
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        for (Quad q : p.quads) {
            for (int i = 0; i < 4; i++) {
                float x = cx + (q.p[i * 3] - 8f) * scale;
                float y = cy + (q.p[i * 3 + 1] - 8f) * scale;
                float z = zFront + q.p[i * 3 + 2] * scale;
                vc.vertex(m, x, y, z).color(255, 255, 255, 255).uv(q.uv[i * 2], q.uv[i * 2 + 1])
                        .overlayCoords(0).uv2(light).normal(nm, q.nx, q.ny, q.nz).endVertex();
            }
        }
    }
}
