package com.hzy.lupai.render;

import com.hzy.lupai.Lupai;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
  * 极简 OBJ 加载器 + 渲染器。
  * <p>
  * 只支持本模组用到的子集：v / vt / vn / f（三角或四边形）/ usemtl。
  * OBJ 约定 Y 轴向上、单位 = 1 格；Minecraft 的方块实体系用同一套坐标，直接把顶点喂给
  * {@link VertexConsumer} 即可。
  * <p>
  * 渲染方式（性能相关）：面数据在 载入时一次性烘焙成扁平 float 数组
  * （每顶点 8 个分量：x,y,z,u,v,nx,ny,nz），渲染时只做顺序读取 + 矩阵变换。
  * 之前是每帧重新解引用 int[][] verts、每条分量都要做一次边界判断
  * （v[0] * 3 + 2 < pos.length），1501 面的灯箱 × 12 个就是几十万次判断/帧。
  * 烘焙后同样的场景实测明显更快，而且面数和外观完全不变。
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

    /** 烘焙后的一个材质组：扁平顶点流，每 8 个 float 一个顶点 */
    private static final class Baked {
        final String material;
        final float[] v;
        Baked(String material, float[] v) {
            this.material = material;
            this.v = v;
        }
    }

    private static final java.util.regex.Pattern SPACE = java.util.regex.Pattern.compile("\\s+");
    private final Baked[] baked;
    private final float minX, minY, minZ, maxX, maxY, maxZ;
    /** RenderType 缓存：同一张贴图不要每帧重新构造 CompositeRenderType */
    private final Map<ResourceLocation, RenderType> rtCull = new HashMap<>();
    private final Map<ResourceLocation, RenderType> rtNoCull = new HashMap<>();

    private ObjModel(float[] pos, float[] uv, float[] nrm, List<Group> groups) {
        float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = Float.MAX_VALUE;
        float d = -Float.MAX_VALUE, e = -Float.MAX_VALUE, f = -Float.MAX_VALUE;
        for (int i = 0; i < pos.length; i += 3) {
            a = Math.min(a, pos[i]); d = Math.max(d, pos[i]);
            b = Math.min(b, pos[i + 1]); e = Math.max(e, pos[i + 1]);
            c = Math.min(c, pos[i + 2]); f = Math.max(f, pos[i + 2]);
        }
        minX = a; minY = b; minZ = c; maxX = d; maxY = e; maxZ = f;
        this.baked = bake(pos, uv, nrm, groups);
    }

    /** 细分副本专用构造（复用已烘焙的顶点，不保留原始面表） */
    private ObjModel(Baked[] baked, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        this.baked = baked;
        this.minX = minX; this.minY = minY; this.minZ = minZ;
        this.maxX = maxX; this.maxY = maxY; this.maxZ = maxZ;
    }

    /**
      * 返回细分副本：每个四边面沿较长的那条边切成 ≤ maxEdge 的小段（UV/法线/位置线性插值）。
      * 只用于光影 shadow pass：阴影坐标的逐顶点畸变会把只有两端顶点的长杆影子拉弯，细分后影子近似直线。
     */
    public ObjModel subdivided(float maxEdge) {
        float edge = Math.max(0.05f, maxEdge);
        Baked[] out = new Baked[baked.length];
        for (int gi = 0; gi < baked.length; gi++) {
            Baked g = baked[gi];
            float[] a = g.v;
            int quads = a.length / 32;
            java.util.List<float[]> verts = new java.util.ArrayList<>(quads * 4);
            for (int q = 0; q < quads; q++) {
                int o = q * 32;
                // 两条参数方向的平均边长（取该方向两条对边的较大者）
                double lenU = Math.max(len(a, o, o + 8), len(a, o + 24, o + 16));
                double lenV = Math.max(len(a, o, o + 24), len(a, o + 8, o + 16));
                boolean cutU = lenU >= lenV;
                double len = cutU ? lenU : lenV;
                int segs = Math.max(1, Math.min(48, (int) Math.ceil(len / edge)));
                for (int sg = 0; sg < segs; sg++) {
                    float t0 = sg / (float) segs, t1 = (sg + 1) / (float) segs;
                    if (cutU) {
                        verts.add(bilerp(a, o, t0, 0f)); verts.add(bilerp(a, o, t1, 0f));
                        verts.add(bilerp(a, o, t1, 1f)); verts.add(bilerp(a, o, t0, 1f));
                    } else {
                        verts.add(bilerp(a, o, 0f, t0)); verts.add(bilerp(a, o, 1f, t0));
                        verts.add(bilerp(a, o, 1f, t1)); verts.add(bilerp(a, o, 0f, t1));
                    }
                }
            }
            float[] flat = new float[verts.size() * 8];
            for (int i = 0; i < verts.size(); i++) System.arraycopy(verts.get(i), 0, flat, i * 8, 8);
            out[gi] = new Baked(g.material, flat);
        }
        return new ObjModel(out, minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static double len(float[] a, int p, int q) {
        double dx = a[p] - a[q], dy = a[p + 1] - a[q + 1], dz = a[p + 2] - a[q + 2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float[] bilerp(float[] a, int o, float u, float v) {
        float[] r = new float[8];
        for (int k = 0; k < 8; k++) {
            float e0 = a[o + k] * (1f - u) + a[o + 8 + k] * u;
            float e1 = a[o + 24 + k] * (1f - u) + a[o + 16 + k] * u;
            r[k] = e0 * (1f - v) + e1 * v;
        }
        return r;
    }

    /** 把面表展开成扁平顶点流（载入时做一次，渲染时零解引用） */
    private Baked[] bake(float[] pos, float[] uv, float[] nrm, List<Group> groups) {
        Baked[] out = new Baked[groups.size()];
        for (int gi = 0; gi < groups.size(); gi++) {
            Group g = groups.get(gi);
            int count = 0;
            for (Face f : g.faces) count += f.verts.length;
            float[] arr = new float[count * 8];
            int o = 0;
            for (Face f : g.faces) {
                // 这个面<有没有>法线可用？整面都没有 ⇒ 用顶点叉积现算面法线。
                // 为什么要这条兜底：下面的默认值是 (0, 1, 0)（朝上），一旦 OBJ 导出时丢了 vn
                // （灯箱的 light_body*.obj 就是 797 顶点 / vn=0），整个模型等于「所有面都朝上」——
                // 光照全满、没有立体感，而且法线不随面朝向变，某些驱动/光影下会被算成异常亮度。
                // 取面内前 3 个不重合顶点算一次叉积，四个顶点共用（平面着色），与 Blockbench 导出一致。
                float[] fn = null;
                boolean faceHasNoNormal = true;
                for (int[] v : f.verts) {
                    if (v[2] >= 0 && v[2] * 3 + 2 < nrm.length) { faceHasNoNormal = false; break; }
                }
                if (faceHasNoNormal) fn = faceNormal(f, pos);

                for (int[] v : f.verts) {
                    float x = 0, y = 0, z = 0;
                    if (v[0] >= 0 && v[0] * 3 + 2 < pos.length) {
                        x = pos[v[0] * 3]; y = pos[v[0] * 3 + 1]; z = pos[v[0] * 3 + 2];
                    }
                    float u = 0, vv = 0;
                    if (v[1] >= 0 && v[1] * 2 + 1 < uv.length) {
                        u = uv[v[1] * 2]; vv = uv[v[1] * 2 + 1];
                    }
                    float nx = 0, ny = 1, nz = 0;
                    if (v[2] >= 0 && v[2] * 3 + 2 < nrm.length) {
                        nx = nrm[v[2] * 3]; ny = nrm[v[2] * 3 + 1]; nz = nrm[v[2] * 3 + 2];
                    } else if (fn != null) {
                        nx = fn[0]; ny = fn[1]; nz = fn[2];
                    }
                    arr[o++] = x; arr[o++] = y; arr[o++] = z;
                    arr[o++] = u; arr[o++] = vv;
                    arr[o++] = nx; arr[o++] = ny; arr[o++] = nz;
                }
            }
            out[gi] = new Baked(g.material, arr);
        }
        return out;
    }

    /**
      * 用面内前 3 个不重合顶点算面法线（归一化的叉积），并做朝外修正。
      * <p>
      * 退化面（三点共线 / 顶点数不足 / 坐标越界）返回 (0,1,0)，与原先的默认值一致，
      * 保证「算不出来时行为和以前完全相同」，不会因为这条兜底把别的模型改坏。
      * <p>
      * 为什么要朝外修正：灯箱模型的四边形绕序并不统一（这批 obj 是手工/脚本拼的），
      * 实测 895 个面里裸叉积有 52.9% 朝内。不修的话这些面会按背面受光被压到最暗档，
      * 表现是「整个壳一块亮一块暗」的花斑。判据用「面中心 − 模型包围盒中心」：
      * 灯箱外壳基本是凸的，这个判据足够；帽檐内壁极少数面可能被翻反，但它在壳里侧看不见。
     */
    private float[] faceNormal(Face f, float[] pos) {
        float[] p0 = null, p1 = null, p2 = null;
        for (int[] v : f.verts) {
            if (v[0] < 0 || v[0] * 3 + 2 >= pos.length) continue;
            float x = pos[v[0] * 3], y = pos[v[0] * 3 + 1], z = pos[v[0] * 3 + 2];
            if (p0 == null) { p0 = new float[]{x, y, z}; continue; }
            if (p1 == null) {
                if (x != p0[0] || y != p0[1] || z != p0[2]) p1 = new float[]{x, y, z};
                continue;
            }
            if ((x != p0[0] || y != p0[1] || z != p0[2])
                    && (x != p1[0] || y != p1[1] || z != p1[2])) {
                p2 = new float[]{x, y, z};
                break;
            }
        }
        if (p0 == null || p1 == null || p2 == null) return new float[]{0f, 1f, 0f};
        float ax = p1[0] - p0[0], ay = p1[1] - p0[1], az = p1[2] - p0[2];
        float bx = p2[0] - p0[0], by = p2[1] - p0[1], bz = p2[2] - p0[2];
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6f) return new float[]{0f, 1f, 0f};
        nx /= len; ny /= len; nz /= len;

        // 朝外修正：面中心相对模型包围盒中心的方向
        float cx = 0f, cy = 0f, cz = 0f;
        int cnt = 0;
        for (int[] v : f.verts) {
            if (v[0] < 0 || v[0] * 3 + 2 >= pos.length) continue;
            cx += pos[v[0] * 3]; cy += pos[v[0] * 3 + 1]; cz += pos[v[0] * 3 + 2];
            cnt++;
        }
        if (cnt > 0) {
            cx /= cnt; cy /= cnt; cz /= cnt;
            float dx = cx - (minX + maxX) * 0.5f;
            float dy = cy - (minY + maxY) * 0.5f;
            float dz = cz - (minZ + maxZ) * 0.5f;
            if (nx * dx + ny * dy + nz * dz < 0f) {
                nx = -nx; ny = -ny; nz = -nz;
            }
        }
        return new float[]{nx, ny, nz};
    }

    private RenderType rt(ResourceLocation tex, boolean cull) {
        Map<ResourceLocation, RenderType> m = cull ? rtCull : rtNoCull;
        RenderType t = m.get(tex);
        if (t == null) {
            t = cull ? RenderType.entityCutout(tex) : RenderType.entityCutoutNoCull(tex);
            m.put(tex, t);
        }
        return t;
    }

    public float[] bounds() {
        return new float[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    /** 面数（诊断用） */
    public int faceCount() {
        int n = 0;
        for (Baked g : baked) n += g.v.length / 32;
        return n;
    }

    // 载入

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
                String[] t = SPACE.split(line);
                switch (t[0]) {
                    case "v" -> vs.add(new float[]{
                            Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                    case "vt" -> vts.add(new float[]{
                            Float.parseFloat(t[1]), Float.parseFloat(t[2])});
                    case "vn" -> vns.add(new float[]{
                            Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                    case "usemtl" -> {
                        String material = t.length > 1 ? t[1] : "";
                        if (cur != null && cur.material.equals(material)) continue;
                        cur = new Group(material);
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
                            String token = t[i + 1];
                            int[] indices = idx[i] = new int[]{-1, -1, -1};
                            for (int k = 0, from = 0; k < 3 && from < token.length(); k++) {
                                int end = token.indexOf('/', from);
                                if (end < 0) end = token.length();
                                if (end > from) indices[k] = Integer.parseInt(token, from, end, 10) - 1;
                                from = end + 1;
                            }
                        }
                        // 关键：MC 的 RenderType 都按 QUADS 解释顶点流（每 4 个顶点一个方形面）。
                        // 如果这里把四边形拆成三角形，顶点数就变成 3 的倍数，后续面全部错位，
                        // 表现就是模型上出现莫名其妙的黑色三角形。所以必须保持每面 4 个顶点：
                        // - 四边形：原样保留
                        // - 三角形：补一个重复顶点成退化四边形
                        // - 五边形以上：扇形拆成多个四边形
                        if (n == 4) {
                            cur.faces.add(new Face(idx));
                        } else if (n == 3) {
                            cur.faces.add(new Face(new int[][]{idx[0], idx[1], idx[2], idx[2]}));
                        } else {
                            for (int i = 1; i + 1 < n; i += 2) {
                                cur.faces.add(new Face(new int[][]{idx[0], idx[i], idx[i + 1], idx[Math.min(i + 2, n - 1)]}));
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

    // 渲染

    /**
      * 带按面法线的背面剔除的渲染（实体模型用：灯箱、主杆、横杆）。
      * <p>
      * 为什么要自己算而不是直接换 entityCutout：这套模型里有手工拼的双面片
      * （牌面、薄板），交给 GPU 的绕序剔除会把它们剔掉一半。这里只剔除
      * 「法线背对相机」的面，双面片的正反面各算一个面，两边都还在。
      * <p>
      * 面上 4 个顶点共用第一个顶点的法线：一个面做 2 次矩阵变换（中心 + 法线），
      * 省掉 4 个顶点的变换与写入，面数多的时候净赚。
     */
    public void renderCulled(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                             float alpha, int light,
                             java.util.function.Function<String, ResourceLocation> texOf,
                             float camX, float camY, float camZ) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        for (Baked g : baked) {
            if (g.v.length < 32) continue;
            ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;
            VertexConsumer vc = buf.getBuffer(rt(tex, false));
            float[] a = g.v;
            for (int i = 0; i + 32 <= a.length; i += 32) {
                float nx = a[i + 5], ny = a[i + 6], nz = a[i + 7];
                float wnx = nmat.m00() * nx + nmat.m10() * ny + nmat.m20() * nz;
                float wny = nmat.m01() * nx + nmat.m11() * ny + nmat.m21() * nz;
                float wnz = nmat.m02() * nx + nmat.m12() * ny + nmat.m22() * nz;
                float cx = (a[i] + a[i + 8] + a[i + 16] + a[i + 24]) * 0.25f;
                float cy = (a[i + 1] + a[i + 9] + a[i + 17] + a[i + 25]) * 0.25f;
                float cz = (a[i + 2] + a[i + 10] + a[i + 18] + a[i + 26]) * 0.25f;
                float wx = mat.m00() * cx + mat.m10() * cy + mat.m20() * cz + mat.m30();
                float wy = mat.m01() * cx + mat.m11() * cy + mat.m21() * cz + mat.m31();
                float wz = mat.m02() * cx + mat.m12() * cy + mat.m22() * cz + mat.m32();
                if ((camX - wx) * wnx + (camY - wy) * wny + (camZ - wz) * wnz < 0f) continue;
                for (int k = 0; k < 32; k += 8) {
                    int o = i + k;
                    vc.vertex(mat, a[o], a[o + 1], a[o + 2])
                            .color(1f, 1f, 1f, alpha)
                            .uv(a[o + 3], a[o + 4])
                            .overlayCoords(OverlayTexture.NO_OVERLAY)
                            .uv2(light)
                            .normal(nmat, a[o + 5], a[o + 6], a[o + 7])
                            .endVertex();
                }
            }
        }
    }

    /** 按材质给纯色渲染 —— 给「物体本身没有贴图、只有材质色」的模型用
      * （红绿灯就是这种：MTR 的 eyecandy 只写 Kd 颜色，没有 png）。
      * <p>
      * 做法是拿一张纯白贴图乘顶点色，等于直接用顶点色上色；
      * 光照由 lightOf 决定，自发光的面（灯面）传 FULL_BRIGHT 即可。
      *
      * @param rgbOf   材质名 → {r,g,b}（0~255）；返回 null 表示这一组不画
      * @param lightOf 材质名 → 打包光照；传 null = 全亮
     */
    /**
      * 把烘焙顶点写进 VertexConsumer，模型局部坐标（不带变换）——
      * 给静态 VBO 烘焙用：之后每帧只换 modelview，顶点数据一次上传。
     */
    public void feedLocal(VertexConsumer vc, int light, boolean normalizeUV,
                          float cr, float cg, float cb, float ca) {
        float spanX = Math.max(1e-4f, maxX - minX);
        float spanY = Math.max(1e-4f, maxY - minY);
        for (Baked g : baked) {
            float[] a = g.v;
            for (int i = 0; i + 8 <= a.length; i += 8) {
                float x = a[i], y = a[i + 1], z = a[i + 2];
                float u = normalizeUV ? (x - minX) / spanX : a[i + 3];
                float vv = normalizeUV ? (y - minY) / spanY : a[i + 4];
                vc.vertex(x, y, z)
                        .color(cr, cg, cb, ca)
                        .uv(u, vv)
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
            }
        }
    }
    /**
      * 把顶点按一个世界变换矩阵写进 VertexConsumer —— 给「整世界合并成一个 VBO」用。
      * <p>
      * 和 {@link #feedLocal} 的区别只是这里自带矩阵：顶点会直接变成世界坐标，
      * 之后每一帧都不需要再做任何变换，一个 draw 就能把所有灯杆画完。
     */
    public void feedWorld(VertexConsumer vc, org.joml.Matrix4f mat, int light, boolean normalizeUV,
                          float cr, float cg, float cb, float ca) {
        org.joml.Matrix3f nmat = new org.joml.Matrix3f(mat);
        float spanX = Math.max(1e-4f, maxX - minX);
        float spanY = Math.max(1e-4f, maxY - minY);
        for (Baked g : baked) {
            float[] a = g.v;
            for (int i = 0; i + 8 <= a.length; i += 8) {
                float x = a[i], y = a[i + 1], z = a[i + 2];
                float u = normalizeUV ? (x - minX) / spanX : a[i + 3];
                float vv = normalizeUV ? (y - minY) / spanY : a[i + 4];
                vc.vertex(mat, x, y, z)
                        .color(cr, cg, cb, ca)
                        .uv(u, vv)
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(nmat, a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
            }
        }
    }
    /**
      * 同 {@link #feedWorld}，但只输出满足 matFilter 的材质组，并可指定顶点色（自发光层用）。
      * 给「道路护栏与标线」的静态 VBO 烘焙用：一个模型按层（本体 / 自发光 / 反光膜）分别写进各自的 VBO。
     */
    /** 只保留发光贴图上有亮像素的 quad 的子模型：发光叠加层用，避免把透明像素的整模型再写一遍顶点 */
    public ObjModel emissiveSubset(String texPath) {
        int W, H; int[] px;
        try (InputStream in = ObjModel.class.getResourceAsStream(texPath)) {
            if (in == null) return this;
            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(in);
            if (img == null) return this;
            W = img.getWidth(); H = img.getHeight();
            px = new int[W * H];
            img.getRGB(0, 0, W, H, px, 0, W);
        } catch (Throwable t) {
            return this;
        }
        Baked[] nb = new Baked[baked.length];
        for (int gi = 0; gi < baked.length; gi++) {
            Baked g = baked[gi];
            float[] a = g.v;
            float[] out = new float[a.length];
            int on = 0;
            for (int i = 0; i + 32 <= a.length; i += 32) {
                boolean bright = false;
                for (int k = 0; k < 5 && !bright; k++) {
                    int o = i + (k < 4 ? k : 0) * 8;
                    float u = a[o + 3], v = a[o + 4];
                    if (k == 4) {
                        u = (a[i + 3] + a[i + 11] + a[i + 19] + a[i + 27]) * 0.25f;
                        v = (a[i + 4] + a[i + 12] + a[i + 20] + a[i + 28]) * 0.25f;
                    }
                    int sx = Math.max(0, Math.min(W - 1, (int) (u * W)));
                    int sy = Math.max(0, Math.min(H - 1, (int) (v * H)));
                    int c = px[sy * W + sx];
                    int al = (c >>> 24), r = (c >> 16) & 255, gg = (c >> 8) & 255, bb = c & 255;
                    if (al > 16 && r + gg + bb > 40) bright = true;
                }
                if (bright) { System.arraycopy(a, i, out, on, 32); on += 32; }
            }
            float[] trim = new float[on];
            System.arraycopy(out, 0, trim, 0, on);
            nb[gi] = new Baked(g.material, trim);
        }
        return new ObjModel(nb, minX, minY, minZ, maxX, maxY, maxZ);
    }

    public void feedWorldFiltered(VertexConsumer vc, org.joml.Matrix4f mat, int light,
                                  float cr, float cg, float cb, float ca,
                                  java.util.function.Predicate<String> matFilter) {
        feedFiltered(vc, mat, light, cr, cg, cb, ca, matFilter, false);
    }

    /**
      * 同 feedWorldFiltered，但按 BLOCK 顶点格式（position/color/uv0/uv2/normal）输出——给
      * RenderType.beaconBeam 的加色发光 VBO 用（信标光束式发光：additive + 满亮 → 光影下产生同色泛光）。
     */
    public void feedWorldFilteredBlock(VertexConsumer vc, org.joml.Matrix4f mat, int light,
                                       float cr, float cg, float cb, float ca,
                                       java.util.function.Predicate<String> matFilter) {
        feedFiltered(vc, mat, light, cr, cg, cb, ca, matFilter, true);
    }

    private void feedFiltered(VertexConsumer vc, org.joml.Matrix4f mat, int light,
                              float cr, float cg, float cb, float ca,
                              java.util.function.Predicate<String> matFilter, boolean beam) {
        float bias = beam ? .002f : 0;
        for (Baked g : baked) {
            if (g.v.length == 0) continue;
            if (matFilter != null && !matFilter.test(g.material)) continue;
            float[] a = g.v;
            for (int i = 0; i + 8 <= a.length; i += 8) {
                // 加色发光层与本体同模型同位置：沿法线外推 2mm，避免与 base 层同深度在光影下 z-fight 闪烁
                float nx = a[i+5], ny = a[i+6], nz = a[i+7];
                float x = a[i] + nx*bias, y = a[i+1] + ny*bias, z = a[i+2] + nz*bias;
                vc.vertex(mat.m00()*x + mat.m10()*y + mat.m20()*z + mat.m30(),
                        mat.m01()*x + mat.m11()*y + mat.m21()*z + mat.m31(),
                        mat.m02()*x + mat.m12()*y + mat.m22()*z + mat.m32(),
                        cr, cg, cb, ca, a[i+3], a[i+4], OverlayTexture.NO_OVERLAY, light,
                        mat.m00()*nx + mat.m10()*ny + mat.m20()*nz,
                        mat.m01()*nx + mat.m11()*ny + mat.m21()*nz,
                        mat.m02()*nx + mat.m12()*ny + mat.m22()*nz);
            }
        }
    }
    /**
      * 以三角形列表写出烘焙顶点（每个四边形拆成 2 个三角形）。
      * <p>
      * 给自管 shader 管线用：那里用 glDrawArrays(GL_TRIANGLES)，
      * 不吃 MC 的 QUADS 顶点流。
     */
    public void feedTriangles(VertexConsumer vc, int light, boolean normalizeUV,
                              float cr, float cg, float cb, float ca) {
        float spanX = Math.max(1e-4f, maxX - minX);
        float spanY = Math.max(1e-4f, maxY - minY);
        for (Baked g : baked) {
            float[] a = g.v;
            for (int i = 0; i + 32 <= a.length; i += 32) {
                tri(vc, a, i, i + 8, i + 16, spanX, spanY, normalizeUV, light, cr, cg, cb, ca);
                tri(vc, a, i, i + 16, i + 24, spanX, spanY, normalizeUV, light, cr, cg, cb, ca);
            }
        }
    }

    private void tri(VertexConsumer vc, float[] a, int i0, int i1, int i2,
                     float spanX, float spanY, boolean normalizeUV, int light,
                     float cr, float cg, float cb, float ca) {
        int[] idx = {i0, i1, i2};
        for (int o : idx) {
            float x = a[o], y = a[o + 1], z = a[o + 2];
            float u = normalizeUV ? (x - minX) / spanX : a[o + 3];
            float vv = normalizeUV ? (y - minY) / spanY : a[o + 4];
            vc.vertex(x, y, z)
                    .color(cr, cg, cb, ca)
                    .uv(u, vv)
                    .overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(light)
                    .normal(a[o + 5], a[o + 6], a[o + 7])
                    .endVertex();
        }
    }
    /** 带背面剔除的 {@link #renderTinted}（灯箱这种「纯色 + 多面」的模型用） */
    public void renderTintedCulled(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                                   float alpha,
                                   java.util.function.Function<String, int[]> rgbOf,
                                   java.util.function.Function<String, Integer> lightOf,
                                   ResourceLocation whiteTex, boolean normalizeUV,
                                   float camX, float camY, float camZ) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        VertexConsumer vc = buf.getBuffer(rt(whiteTex, false));
        float spanX = Math.max(1e-4f, maxX - minX);
        float spanY = Math.max(1e-4f, maxY - minY);
        for (Baked g : baked) {
            if (g.v.length < 32) continue;
            int[] rgb = rgbOf.apply(g.material);
            if (rgb == null) continue;
            int light = (lightOf == null) ? LightTexture.FULL_BRIGHT : lightOf.apply(g.material);
            float r = rgb[0] / 255f, gg = rgb[1] / 255f, b = rgb[2] / 255f;
            float[] a = g.v;
            for (int i = 0; i + 32 <= a.length; i += 32) {
                float nx = a[i + 5], ny = a[i + 6], nz = a[i + 7];
                float wnx = nmat.m00() * nx + nmat.m10() * ny + nmat.m20() * nz;
                float wny = nmat.m01() * nx + nmat.m11() * ny + nmat.m21() * nz;
                float wnz = nmat.m02() * nx + nmat.m12() * ny + nmat.m22() * nz;
                float cx = (a[i] + a[i + 8] + a[i + 16] + a[i + 24]) * 0.25f;
                float cy = (a[i + 1] + a[i + 9] + a[i + 17] + a[i + 25]) * 0.25f;
                float cz = (a[i + 2] + a[i + 10] + a[i + 18] + a[i + 26]) * 0.25f;
                float wx = mat.m00() * cx + mat.m10() * cy + mat.m20() * cz + mat.m30();
                float wy = mat.m01() * cx + mat.m11() * cy + mat.m21() * cz + mat.m31();
                float wz = mat.m02() * cx + mat.m12() * cy + mat.m22() * cz + mat.m32();
                if ((camX - wx) * wnx + (camY - wy) * wny + (camZ - wz) * wnz < 0f) continue;
                for (int k = 0; k < 32; k += 8) {
                    int o = i + k;
                    float u = normalizeUV ? (a[o] - minX) / spanX : a[o + 3];
                    float vv = normalizeUV ? (a[o + 1] - minY) / spanY : a[o + 4];
                    vc.vertex(mat, a[o], a[o + 1], a[o + 2])
                            .color(r, gg, b, alpha)
                            .uv(u, vv)
                            .overlayCoords(OverlayTexture.NO_OVERLAY)
                            .uv2(light)
                            .normal(nmat, a[o + 5], a[o + 6], a[o + 7])
                            .endVertex();
                }
            }
        }
    }

    public void renderTinted(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                             float alpha,
                             java.util.function.Function<String, int[]> rgbOf,
                             java.util.function.Function<String, Integer> lightOf,
                             ResourceLocation whiteTex) {
        renderTinted(pose, buf, alpha, rgbOf, lightOf, whiteTex, false);
    }

    /**
      * @param normalizeUV true = 把 UV 归一化到整个模型包围盒（0~1），
      * 这样一张贴图正好铺满这个模型 —— 灯面的点阵图就要这样贴；
      * false = 用局部坐标平铺（金属/拉丝这种可重复的纹理用）。
     */
    public void renderTinted(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                             float alpha,
                             java.util.function.Function<String, int[]> rgbOf,
                             java.util.function.Function<String, Integer> lightOf,
                             ResourceLocation whiteTex,
                             boolean normalizeUV) {
        renderTinted(pose, buf, alpha, rgbOf, lightOf, whiteTex, normalizeUV,
                RenderType.entityCutoutNoCull(whiteTex));
    }

    /**
      * @param layering 用哪个 RenderType 提交。灯面要传 RenderType.eyes(tex) ——
      * 那套 shader 不受光照/光影调暗，才是「灯自己会亮」的样子；
      * 用 entityCutout 会被环境光压成暗红。
     */
    public void renderTinted(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                             float alpha,
                             java.util.function.Function<String, int[]> rgbOf,
                             java.util.function.Function<String, Integer> lightOf,
                             ResourceLocation whiteTex,
                             boolean normalizeUV,
                             RenderType layering) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        VertexConsumer vc = buf.getBuffer(layering);
        float spanX = Math.max(1e-4f, maxX - minX);
        float spanY = Math.max(1e-4f, maxY - minY);
        for (Baked g : baked) {
            if (g.v.length == 0) continue;
            int[] rgb = rgbOf.apply(g.material);
            if (rgb == null) continue;
            int light = (lightOf == null) ? LightTexture.FULL_BRIGHT : lightOf.apply(g.material);
            float r = rgb[0] / 255f, gg = rgb[1] / 255f, b = rgb[2] / 255f;
            float[] a = g.v;
            for (int i = 0; i < a.length; i += 8) {
                float x = a[i], y = a[i + 1], z = a[i + 2];
                // 模型没有 UV（MTR 的 eyecandy 只给 Kd 颜色），用局部坐标现算
                float u = normalizeUV ? (x - minX) / spanX : x * 2.0f;
                float vv = normalizeUV ? (y - minY) / spanY : (y + z) * 2.0f;
                vc.vertex(mat, x, y, z)
                        .color(r, gg, b, alpha)
                        .uv(u, vv)
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(nmat, a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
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
                       java.util.function.Function<String, ResourceLocation> texOf) {
        render(pose, buf, alpha, light, texOf, false);
    }

    /**
      * @param cullBackface 是否做背面剔除。正常渲染要 false（手工画的圆柱/梯形板绕序不统一，
      * 剔除会丢面）；但光影的阴影渲染阶段必须 true ——
      * 牌面是双面片，两面在 shadow map 里深度几乎相同，
      * 不剔除就会出现「牌面上罩一层自己影子」的斑纹。
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, ResourceLocation> texOf,
                       boolean cullBackface) {
        render(pose, buf, alpha, light, texOf, cullBackface, null);
    }

    /**
      * @param zBias 按材质给的局部 z 偏移（model 局部坐标，正 = 往牌面前方）。
      * shadow 阶段把骨架往后推一点，避免它把自己的影子打到牌面上。
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, ResourceLocation> texOf,
                       boolean cullBackface,
                       java.util.function.ToDoubleFunction<String> zBias) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        for (Baked g : baked) {
            if (g.v.length == 0) continue;
            ResourceLocation tex = texOf.apply(g.material);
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
            VertexConsumer vc = buf.getBuffer(rt(tex, cullBackface));
            float[] a = g.v;
            for (int i = 0; i < a.length; i += 8) {
                vc.vertex(mat, a[i], a[i + 1], a[i + 2])
                        .color(1f, 1f, 1f, alpha)
                        .uv(a[i + 3], a[i + 4])
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(nmat, a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
            }
        }
    }

    /**
      * 带自发光的渲染：对 emissiveTest(material) 为 true 的材质组（如路灯的 glow 材质）用
      * 自发光 RenderType + 满亮度 + 暖白色，其它材质按普通光照渲染。
     */
    public void renderWithEmissive(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                                   float alpha, int light,
                                   java.util.function.Function<String, ResourceLocation> texOf,
                                   java.util.function.Predicate<String> emissiveTest) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        for (Baked g : baked) {
            if (g.v.length == 0) continue;
            ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;
            boolean em = emissiveTest.test(g.material);
            VertexConsumer vc;
            int l;
            float cr, cg, cb;
            if (em) {
                vc = buf.getBuffer(RenderType.entityTranslucentEmissive(tex));
                l = LightTexture.FULL_BRIGHT;
                cr = 1.0f; cg = 0.93f; cb = 0.75f;   // 暖白灯光
            } else {
                vc = buf.getBuffer(rt(tex, false));
                l = light;
                cr = cg = cb = 1.0f;
            }
            float[] a = g.v;
            for (int i = 0; i < a.length; i += 8) {
                vc.vertex(mat, a[i], a[i + 1], a[i + 2])
                        .color(cr, cg, cb, alpha)
                        .uv(a[i + 3], a[i + 4])
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(l)
                        .normal(nmat, a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
            }
        }
    }

    /**
      * 满亮自发光但使用 cutout（alpha test + 写深度）：用于中国结灯箱等实体发光贴图，
      * 避免半透明 RenderType 不写深度导致背后支架/灯杆穿透发光面。
     */
    public void renderWithEmissiveCutout(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                                         float alpha, int light,
                                         java.util.function.Function<String, ResourceLocation> texOf,
                                         java.util.function.Predicate<String> emissiveTest) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        for (Baked g : baked) {
            if (g.v.length == 0) continue;
            ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;
            boolean em = emissiveTest.test(g.material);
            VertexConsumer vc = buf.getBuffer(rt(tex, false));
            int l = em ? LightTexture.FULL_BRIGHT : light;
            float cr = em ? 1.0f : 1.0f;
            float cg = em ? 0.93f : 1.0f;
            float cb = em ? 0.75f : 1.0f;
            float[] a = g.v;
            for (int i = 0; i < a.length; i += 8) {
                vc.vertex(mat, a[i], a[i + 1], a[i + 2])
                        .color(cr, cg, cb, alpha)
                        .uv(a[i + 3], a[i + 4])
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(l)
                        .normal(nmat, a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
            }
        }
    }

    /**
      * 自发光叠加层：用给定贴图（一般是 _e 发光贴图）把整个模型以自发光 RenderType + 满亮度再画一遍。
      * 黑色区域不发光（乘出来是 0），所以只画有颜色的发光部分。
     */
    public void renderEmissiveOverlay(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                                      float alpha,
                                      java.util.function.Function<String, ResourceLocation> texOf) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        for (Baked g : baked) {
            if (g.v.length == 0) continue;
            ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;
            VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucentEmissive(tex));
            float[] a = g.v;
            for (int i = 0; i < a.length; i += 8) {
                vc.vertex(mat, a[i], a[i + 1], a[i + 2])
                        .color(1f, 1f, 1f, alpha)
                        .uv(a[i + 3], a[i + 4])
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(LightTexture.FULL_BRIGHT)
                        .normal(nmat, a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
            }
        }
    }

    /**
      * 半透明叠加层渲染：translucentTest(material) 为 true 的材质组用 entityTranslucent（支持 alpha 混合与 PBR）
      * 渲染，其余用普通的 cutout 渲染。用于诱导标正面盖一层透明反光膜（film 材质）。
     */
    public void renderTranslucentOverlay(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                                         float alpha, int light,
                                         java.util.function.Function<String, ResourceLocation> texOf,
                                         java.util.function.Predicate<String> translucentTest) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();
        for (Baked g : baked) {
            if (g.v.length == 0) continue;
            ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;
            boolean tr = translucentTest.test(g.material);
            VertexConsumer vc = buf.getBuffer(tr ? RenderType.entityTranslucent(tex) : rt(tex, false));
            float[] a = g.v;
            for (int i = 0; i < a.length; i += 8) {
                vc.vertex(mat, a[i], a[i + 1], a[i + 2])
                        .color(1f, 1f, 1f, alpha)
                        .uv(a[i + 3], a[i + 4])
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(nmat, a[i + 5], a[i + 6], a[i + 7])
                        .endVertex();
            }
        }
    }
}
