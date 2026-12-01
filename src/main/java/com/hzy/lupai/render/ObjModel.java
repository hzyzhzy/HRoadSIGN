package com.hzy.lupai.render;

import com.hzy.lupai.Lupai;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 OBJ 加载器 + 渲染器。
 * <p>
 * 只支持本模组用到的子集：v / vt / vn / f（三角或四边形）/ usemtl。
 * OBJ 约定 Y 轴向上、单位 = 1 格；Minecraft 的方块实体系用同一套坐标，直接把顶点喂给
 * {@link VertexConsumer} 即可。
 */
public final class ObjModel {

    public static final class Face {
        /** 每个顶点：{vIdx, vtIdx, vnIdx}，索引为 OBJ 的 0 基 */
        public final int[][] verts;
        public Face(int[][] verts) { this.verts = verts; }
    }

    public static final class Group {
        public final String material;
        public final List<Face> faces = new ArrayList<>();
        Group(String material) { this.material = material; }
    }

    private final float[] pos;       // xyz
    private final float[] uv;        // uv
    private final float[] nrm;       // xyz
    private final List<Group> groups;
    private final float minX, minY, minZ, maxX, maxY, maxZ;

    private ObjModel(float[] pos, float[] uv, float[] nrm, List<Group> groups) {
        this.pos = pos;
        this.uv = uv;
        this.nrm = nrm;
        this.groups = groups;
        float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = Float.MAX_VALUE;
        float d = -Float.MAX_VALUE, e = -Float.MAX_VALUE, f = -Float.MAX_VALUE;
        for (int i = 0; i < pos.length; i += 3) {
            a = Math.min(a, pos[i]); d = Math.max(d, pos[i]);
            b = Math.min(b, pos[i + 1]); e = Math.max(e, pos[i + 1]);
            c = Math.min(c, pos[i + 2]); f = Math.max(f, pos[i + 2]);
        }
        minX = a; minY = b; minZ = c; maxX = d; maxY = e; maxZ = f;
    }

    public float[] bounds() {
        return new float[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    public List<Group> groups() {
        return groups;
    }

    // ------------------------------------------------------------------ 载入

    public static ObjModel load(InputStream in) throws IOException {
        List<float[]> vs = new ArrayList<>();
        List<float[]> vts = new ArrayList<>();
        List<float[]> vns = new ArrayList<>();
        List<Group> groups = new ArrayList<>();
        Group cur = null;

        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] t = line.split("\\s+");
                switch (t[0]) {
                    case "v" -> vs.add(new float[]{
                            Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                    case "vt" -> vts.add(new float[]{
                            Float.parseFloat(t[1]), Float.parseFloat(t[2])});
                    case "vn" -> vns.add(new float[]{
                            Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                    case "usemtl" -> {
                        cur = new Group(t.length > 1 ? t[1] : "");
                        groups.add(cur);
                    }
                    case "f" -> {
                        if (cur == null) {
                            cur = new Group("default");
                            groups.add(cur);
                        }
                        int n = t.length - 1;
                        if (n < 3) break;
                        int[][] idx = new int[n][];
                        for (int i = 0; i < n; i++) {
                            String[] part = t[i + 1].split("/");
                            int vi = part.length > 0 && !part[0].isEmpty()
                                    ? Integer.parseInt(part[0]) - 1 : -1;
                            int ti = part.length > 1 && !part[1].isEmpty()
                                    ? Integer.parseInt(part[1]) - 1 : -1;
                            int ni = part.length > 2 && !part[2].isEmpty()
                                    ? Integer.parseInt(part[2]) - 1 : -1;
                            idx[i] = new int[]{vi, ti, ni};
                        }
                        // 关键：MC 的 RenderType 都按 QUADS 解释顶点流（每 4 个顶点一个方形面）。
                        // 如果这里把四边形拆成三角形，顶点数就变成 3 的倍数，后续面全部错位，
                        // 表现就是模型上出现莫名其妙的黑色三角形。所以必须保持每面 4 个顶点：
                        //   - 四边形：原样保留
                        //   - 三角形：补一个重复顶点成退化四边形
                        //   - 五边形以上：扇形拆成多个四边形
                        if (n == 4) {
                            cur.faces.add(new Face(new int[][]{idx[0], idx[1], idx[2], idx[3]}));
                        } else if (n == 3) {
                            cur.faces.add(new Face(new int[][]{idx[0], idx[1], idx[2], idx[2]}));
                        } else {
                            for (int i = 1; i + 2 < n; i += 2) {
                                cur.faces.add(new Face(new int[][]{idx[i - 1], idx[i], idx[i + 1], idx[i + 2]}));
                            }
                        }
                    }
                    default -> { /* o / g / s / mtllib 忽略 */ }
                }
            }
        }

        float[] pos = new float[vs.size() * 3];
        for (int i = 0; i < vs.size(); i++) {
            float[] v = vs.get(i);
            pos[i * 3] = v[0];
            pos[i * 3 + 1] = v[1];
            pos[i * 3 + 2] = v[2];
        }
        float[] uv = new float[vts.size() * 2];
        for (int i = 0; i < vts.size(); i++) {
            float[] v = vts.get(i);
            uv[i * 2] = v[0];
            uv[i * 2 + 1] = v[1];
        }
        float[] nrm = new float[vns.size() * 3];
        for (int i = 0; i < vns.size(); i++) {
            float[] v = vns.get(i);
            nrm[i * 3] = v[0];
            nrm[i * 3 + 1] = v[1];
            nrm[i * 3 + 2] = v[2];
        }
        Lupai.LOG.info("OBJ 载入: {} 顶点 / {} UV / {} 法线 / {} 面组",
                vs.size(), vts.size(), vns.size(), groups.size());
        return new ObjModel(pos, uv, nrm, groups);
    }

    // ------------------------------------------------------------------ 渲染

    /**
     * 按材质给纯色渲染 —— 给「物体本身没有贴图、只有材质色」的模型用
     * （红绿灯就是这种：MTR 的 eyecandy 只写 Kd 颜色，没有 png）。
     * <p>
     * 做法是拿一张纯白贴图乘顶点色，等于直接用顶点色上色；
     * 光照由 {@code lightOf} 决定，自发光的面（灯面）传 FULL_BRIGHT 即可。
     *
     * @param rgbOf   材质名 → {r,g,b}（0~255）；返回 null 表示这一组不画
     * @param lightOf 材质名 → 打包光照；传 null = 全亮
     */
    public void renderTinted(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                             float alpha,
                             java.util.function.Function<String, int[]> rgbOf,
                             java.util.function.Function<String, Integer> lightOf,
                             net.minecraft.resources.ResourceLocation whiteTex) {
        renderTinted(pose, buf, alpha, rgbOf, lightOf, whiteTex, false);
    }

    /**
     * @param normalizeUV true = 把 UV 归一化到整个模型包围盒（0~1），
     *                    这样一张贴图正好铺满这个模型 —— 灯面的点阵图就要这样贴；
     *                    false = 用局部坐标平铺（金属/拉丝这种可重复的纹理用）。
     */
    public void renderTinted(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                             float alpha,
                             java.util.function.Function<String, int[]> rgbOf,
                             java.util.function.Function<String, Integer> lightOf,
                             net.minecraft.resources.ResourceLocation whiteTex,
                             boolean normalizeUV) {
        renderTinted(pose, buf, alpha, rgbOf, lightOf, whiteTex, normalizeUV,
                net.minecraft.client.renderer.RenderType.entityCutoutNoCull(whiteTex));
    }

    /**
     * @param layering 用哪个 RenderType 提交。灯面要传 {@code RenderType.eyes(tex)} ——
     *                 那套 shader 不受光照/光影调暗，才是「灯自己会亮」的样子；
     *                 用 entityCutout 会被环境光压成暗红。
     */
    public void renderTinted(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                             float alpha,
                             java.util.function.Function<String, int[]> rgbOf,
                             java.util.function.Function<String, Integer> lightOf,
                             net.minecraft.resources.ResourceLocation whiteTex,
                             boolean normalizeUV,
                             net.minecraft.client.renderer.RenderType layering) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        VertexConsumer vc = buf.getBuffer(layering);
        float spanX = Math.max(1e-4f, maxX - minX);
        float spanY = Math.max(1e-4f, maxY - minY);
        for (Group g : groups) {
            if (g.faces.isEmpty()) continue;
            int[] rgb = rgbOf.apply(g.material);
            if (rgb == null) continue;
            int light = (lightOf == null) ? LightTexture.FULL_BRIGHT : lightOf.apply(g.material);
            float r = rgb[0] / 255f, gg = rgb[1] / 255f, b = rgb[2] / 255f;
            for (Face f : g.faces) {
                for (int[] v : f.verts) {
                    float x = (v[0] >= 0 && v[0] * 3 + 2 < pos.length) ? pos[v[0] * 3] : 0;
                    float y = (v[0] >= 0 && v[0] * 3 + 2 < pos.length) ? pos[v[0] * 3 + 1] : 0;
                    float z = (v[0] >= 0 && v[0] * 3 + 2 < pos.length) ? pos[v[0] * 3 + 2] : 0;
                    float nx = 0, ny = 1, nz = 0;
                    if (v[2] >= 0 && v[2] * 3 + 2 < nrm.length) {
                        nx = nrm[v[2] * 3];
                        ny = nrm[v[2] * 3 + 1];
                        nz = nrm[v[2] * 3 + 2];
                    }
                    // 模型没有 UV（MTR 的 eyecandy 只给 Kd 颜色），用局部坐标现算
                    float u = normalizeUV ? (x - minX) / spanX : x * 2.0f;
                    float vv = normalizeUV ? (y - minY) / spanY : (y + z) * 2.0f;
                    vc.vertex(mat, x, y, z)
                            .color(r, gg, b, alpha)
                            .uv(u, vv)
                            .overlayCoords(OverlayTexture.NO_OVERLAY)
                            .uv2(light)
                            .normal(nmat, nx, ny, nz)
                            .endVertex();
                }
            }
        }
    }

    /**
     * 把模型提交到顶点缓冲（按材质分组，每个材质用各自的贴图）。
     *
     * @param pose  当前变换
     * @param buf   顶点缓冲
     * @param alpha 透明度 0~1
     * @param light 打包光照（由 TER 传入，不要用 FULL_BRIGHT，否则暗处也发亮）
     * @param texOf 材质名 → 贴图位置
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf) {
        render(pose, buf, alpha, light, texOf, false);
    }

    /**
     * @param cullBackface 是否做背面剔除。正常渲染要 false（手工画的圆柱/梯形板绕序不统一，
     *                     剔除会丢面）；但光影的<b>阴影渲染阶段</b>必须 true ——
     *                     牌面是双面片，两面在 shadow map 里深度几乎相同，
     *                     不剔除就会出现「牌面上罩一层自己影子」的斑纹。
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface) {
        render(pose, buf, alpha, light, texOf, cullBackface, null);
    }

    /**
     * @param zBias 按材质给的局部 z 偏移（model 局部坐标，正 = 往牌面前方）。
     *              shadow 阶段把骨架往后推一点，避免它把自己的影子打到牌面上。
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface,
                       java.util.function.ToDoubleFunction<String> zBias) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        for (Group g : groups) {
            if (g.faces.isEmpty()) continue;
            net.minecraft.resources.ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;
            double dz = (zBias == null) ? 0.0 : zBias.applyAsDouble(g.material);
            if (dz != 0.0) {
                pose.pushPose();
                pose.translate(0.0, 0.0, dz);
                p = pose.last();
                mat = p.pose();
                nmat = p.normal();
            }
            // entityCutoutNoCull：不做背面剔除（手工画的圆柱/梯形板绕序不完全一致，
            // 用 entitySolid 时会有几个面被剔掉看不见），alpha test 对全不透明贴图无影响。
            VertexConsumer vc = buf.getBuffer(cullBackface
                    ? net.minecraft.client.renderer.RenderType.entityCutout(tex)
                    : net.minecraft.client.renderer.RenderType.entityCutoutNoCull(tex));
            for (Face f : g.faces) {
                for (int[] v : f.verts) {
                    float x = (v[0] >= 0 && v[0] * 3 + 2 < pos.length) ? pos[v[0] * 3] : 0;
                    float y = (v[0] >= 0 && v[0] * 3 + 2 < pos.length) ? pos[v[0] * 3 + 1] : 0;
                    float z = (v[0] >= 0 && v[0] * 3 + 2 < pos.length) ? pos[v[0] * 3 + 2] : 0;
                    float u = (v[1] >= 0 && v[1] * 2 + 1 < uv.length) ? uv[v[1] * 2] : 0;
                    float vv = (v[1] >= 0 && v[1] * 2 + 1 < uv.length) ? uv[v[1] * 2 + 1] : 0;
                    float nx = 0, ny = 1, nz = 0;
                    if (v[2] >= 0 && v[2] * 3 + 2 < nrm.length) {
                        nx = nrm[v[2] * 3];
                        ny = nrm[v[2] * 3 + 1];
                        nz = nrm[v[2] * 3 + 2];
                    }
                    vc.vertex(mat, x, y, z)
                            .color(1f, 1f, 1f, alpha)
                            .uv(u, vv)
                            .overlayCoords(OverlayTexture.NO_OVERLAY)
                            .uv2(light)
                            .normal(nmat, nx, ny, nz)
                            .endVertex();
                }
            }
        }
    }
}
