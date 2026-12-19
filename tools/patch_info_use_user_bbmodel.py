# -*- coding: utf-8 -*-
"""让渲染器使用用户精修的 bbmodel 几何（info_screen_user.json）。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

if 'info_screen_user.json' not in s:
    # 1) ensureModels 加 loadBaked
    old = '''    private static void ensureModels() {
        if (modelsTried) return;
        modelsTried = true;
        loadPoleModel();
    }'''
    new = '''    private static void ensureModels() {
        if (modelsTried) return;
        modelsTried = true;
        loadPoleModel();
        loadBaked();
    }'''
    assert old in s, 'ensureModels 锚点未匹配'
    s = s.replace(old, new, 1)

    # 2) 替换 render 方法（旧程序化几何 → 用 bbmodel 资源）
    start = s.index('    @Override\n    public void render(')
    end = s.index('    /** 用和横杆相同的顶点路径画一根主杆')
    new_render = '''    @Override
    public void render(HighwayInfoScreenBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buf, int light, int overlay) {
        ensureModels();
        int facing = com.hzy.lupai.block.HighwayInfoScreenBlock.facingOf(be.getBlockState());
        int len = be.getArmLength();

        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180f - facing * 90f));
        PoseStack.Pose p = pose.last();

        // 用户精修过的 bbmodel（info_screen_user.json），默认长度 9；长度变化时按比例缩放 X
        float f = (len + 0.9f) / 9.9f;
        float dxFar = -(len - 9f);

        float[] bezel = null;
        for (BakedElem e : BAKED) {
            if ("screen_bezel".equals(e.name)) { bezel = boundsOf(e); break; }
        }

        for (BakedElem e : BAKED) {
            boolean far = e.name.startsWith("pole_far");
            boolean nearStatic = e.name.startsWith("pole_near") || e.name.startsWith("collar_near")
                    || e.name.startsWith("brace_far");
            VertexConsumer vc = buf.getBuffer(cutout(texFor(e.name)));
            float[] a = e.verts;
            for (int i = 0; i + 7 < a.length; i += 8) {
                float x = a[i];
                float nx = a[i + 5], ny = a[i + 6], nz = a[i + 7];
                if (far) {
                    x += dxFar;
                } else if (!nearStatic) {
                    x *= f;
                    nx /= f;                       // 非等比缩放后法线 X 分量反比
                    float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (nl > 1e-6f) { nx /= nl; ny /= nl; nz /= nl; }
                }
                vtx(p, vc, x, a[i + 1], a[i + 2], a[i + 3], a[i + 4], nx, ny, nz, light);
            }
        }

        // LED 点阵面：按 screen_bezel 的包围盒内缩 0.06 得到屏幕区域
        if (bezel != null) {
            float x0 = bezel[0] * f + 0.06f * f;
            float x1 = bezel[3] * f - 0.06f * f;
            float y0 = bezel[1] + 0.06f;
            float y1 = bezel[4] - 0.06f;
            float zf = bezel[5] + 0.004f;
            drawLedFace(be, pose, buf, x0, x1, y0, y1, zf, partialTick);
        }

        pose.popPose();
    }

    // ------------------------------------------------------------------ 用户 bbmodel 资源

    private static final class BakedElem {
        String name;
        /** 每顶点 8 float：x,y,z,u,v,nx,ny,nz（每 4 个顶点一个面） */
        float[] verts;
    }

    private static BakedElem[] BAKED = new BakedElem[0];

    private static ResourceLocation texFor(String name) {
        if (name.contains("bezel") || name.contains("back") || name.contains("ribs")) return DARK_TEX;
        return METAL_TEX;
    }

    /** [minX, minY, minZ, maxX, maxY, maxZ] */
    private static float[] boundsOf(BakedElem e) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        float[] a = e.verts;
        for (int i = 0; i + 7 < a.length; i += 8) {
            b[0] = Math.min(b[0], a[i]); b[1] = Math.min(b[1], a[i + 1]); b[2] = Math.min(b[2], a[i + 2]);
            b[3] = Math.max(b[3], a[i]); b[4] = Math.max(b[4], a[i + 1]); b[5] = Math.max(b[5], a[i + 2]);
        }
        return b;
    }

    private static void loadBaked() {
        try (InputStream in = HighwayInfoScreenRenderer.class
                .getResourceAsStream("/assets/lupai/models/sign/info_screen_user.json")) {
            if (in == null) {
                Lupai.LOG.error("信息屏模型资源缺失 info_screen_user.json");
                return;
            }
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            com.google.gson.JsonArray arr = root.getAsJsonArray("elements");
            java.util.List<BakedElem> list = new java.util.ArrayList<>();
            for (com.google.gson.JsonElement el : arr) {
                com.google.gson.JsonObject o = el.getAsJsonObject();
                String name = o.get("name").getAsString();
                com.google.gson.JsonArray vj = o.getAsJsonArray("v");
                com.google.gson.JsonArray fj = o.getAsJsonArray("f");
                int n = vj.size() / 3;
                float[] vp = new float[n * 3];
                for (int i = 0; i < n * 3; i++) vp[i] = vj.get(i).getAsFloat();
                float cx = 0, cy = 0, cz = 0;
                for (int i = 0; i < n; i++) {
                    cx += vp[i * 3]; cy += vp[i * 3 + 1]; cz += vp[i * 3 + 2];
                }
                cx /= n; cy /= n; cz /= n;

                java.util.List<float[]> out = new java.util.ArrayList<>();
                for (com.google.gson.JsonElement fe : fj) {
                    com.google.gson.JsonArray fa = fe.getAsJsonArray();
                    int i0 = fa.get(0).getAsInt(), i1 = fa.get(1).getAsInt();
                    int i2 = fa.get(2).getAsInt(), i3 = fa.get(3).getAsInt();
                    float[][] ps = new float[4][3];
                    int[] ii = {i0, i1, i2, i3};
                    for (int k = 0; k < 4; k++) {
                        ps[k][0] = vp[ii[k] * 3]; ps[k][1] = vp[ii[k] * 3 + 1]; ps[k][2] = vp[ii[k] * 3 + 2];
                    }
                    float ax = ps[1][0] - ps[0][0], ay = ps[1][1] - ps[0][1], az = ps[1][2] - ps[0][2];
                    float bx = ps[2][0] - ps[0][0], by = ps[2][1] - ps[0][1], bz = ps[2][2] - ps[0][2];
                    float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                    float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (nl < 1e-9f) { nx = 0; ny = 0; nz = 1; } else { nx /= nl; ny /= nl; nz /= nl; }
                    float fx = (ps[0][0] + ps[1][0] + ps[2][0] + ps[3][0]) / 4f - cx;
                    float fy = (ps[0][1] + ps[1][1] + ps[2][1] + ps[3][1]) / 4f - cy;
                    float fz = (ps[0][2] + ps[1][2] + ps[2][2] + ps[3][2]) / 4f - cz;
                    float dot = nx * fx + ny * fy + nz * fz;
                    if (dot < 0) { nx = -nx; ny = -ny; nz = -nz; }
                    if (Math.abs(dot) < 1e-6f && name.contains("screen_back")) { nx = 0; ny = 0; nz = -1; }
                    float[][] uvs = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
                    for (int k = 0; k < 4; k++) {
                        out.add(new float[]{ps[k][0], ps[k][1], ps[k][2], uvs[k][0], uvs[k][1], nx, ny, nz});
                    }
                }
                float[] flat = new float[out.size() * 8];
                for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, flat, i * 8, 8);
                BakedElem b = new BakedElem();
                b.name = name;
                b.verts = flat;
                list.add(b);
            }
            BAKED = list.toArray(new BakedElem[0]);
            Lupai.LOG.info("[lupai] 信息屏用户模型元素: {}", BAKED.length);
        } catch (Exception e) {
            Lupai.LOG.error("信息屏用户模型加载失败", e);
        }
    }

'''
    s = s[:start] + new_render + s[end:]
    io.open(P, 'w', encoding='utf-8').write(s)
    print('渲染器: 已改为读取 info_screen_user.json')
else:
    print('渲染器: 已改过')
