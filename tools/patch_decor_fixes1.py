# -*- coding: utf-8 -*-
"""鱼骨线方向翻转、初音式自发光叠加、四个隔离栏放大到端杆重合。"""
import io

# ---------- ObjModel: 自发光叠加层 ----------
P = r'src\main\java\com\hzy\lupai\render\ObjModel.java'
s = io.open(P, encoding='utf-8').read()
if 'renderEmissiveOverlay' not in s:
    method = '''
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
}
'''
    s = s.rstrip()
    s = s[:s.rfind('}')].rstrip() + '\n' + method
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ObjModel: renderEmissiveOverlay 已加')

# ---------- DecorRenderer ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'renderEmissiveOverlay' not in s:
    old = '''    private static final Map<String, ObjModel> MODELS = new HashMap<>();'''
    new = '''    /**
     * 部分隔离栏的放大倍率：每隔 3 格摆放时，相邻两段端部竖杆重合为一体。
     * 目标半长 1.51（1.5 再略大一点点 → 两段竖杆略微互相包住，不共面所以不会闪烁）。
     */
    private static final Map<String, Float> SCALE = Map.of(
            "divider_barrier_1", 1.208f,      // langan2：半长 1.25 → 1.51
            "divider_barrier_2", 1.0486f,     // langan5：半长 1.44 → 1.51
            "divider_barrier_3", 1.1353f,     // langan6：半长 1.33 → 1.51
            "divider_barrier_miku", 1.1353f); // langan7：半长 1.33 → 1.51

    /** 初音式隔离栏的发光贴图（中间的青绿色部分会亮） */
    private static final ResourceLocation MIKU_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan7_e.png");

    private static final Map<String, ObjModel> MODELS = new HashMap<>();'''
    assert old in s
    s = s.replace(old, new, 1)

    old = '''        Direction dir = st.getValue(DecorBlock.FACING);
        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180f - dir.toYRot()));
        if ("street_lamp".equals(id)) {
            // 路灯：灯头（glow 材质）满亮自发暖白光
            m.renderWithEmissive(pose, buf, 1.0f, light, mat -> tex(id),
                    mat -> mat.startsWith("glow"));
        } else {
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
        }
        pose.popPose();'''
    new = '''        Direction dir = st.getValue(DecorBlock.FACING);
        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        // 鱼骨线：放置方向的反面才是开口方向 —— 额外转 180° 让开口背对玩家
        float yaw = 180f - dir.toYRot() + (db.isMarking() ? 180f : 0f);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        float sc = SCALE.getOrDefault(id, 1f);
        if (sc != 1f) pose.scale(sc, sc, sc);
        if ("street_lamp".equals(id)) {
            // 路灯：灯头（glow 材质）满亮自发暖白光
            m.renderWithEmissive(pose, buf, 1.0f, light, mat -> tex(id),
                    mat -> mat.startsWith("glow"));
        } else if ("divider_barrier_miku".equals(id)) {
            // 初音式隔离栏：本体 + 自发光叠加层（中间的青绿色发光）
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
            m.renderEmissiveOverlay(pose, buf, 1.0f, mat -> MIKU_E);
        } else {
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
        }
        pose.popPose();'''
    assert old in s, 'DecorRenderer render 锚点未匹配'
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: 鱼骨线翻转 / miku 自发光 / 隔离栏放大')

# ---------- DecorBlock: DIMS 跟着放大 ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
for old, new in [
    ('java.util.Map.entry("divider_barrier_1", new float[]{0.16f, 1.50f, 1.58f})',
     'java.util.Map.entry("divider_barrier_1", new float[]{0.193f, 1.812f, 1.909f})'),
    ('java.util.Map.entry("divider_barrier_2", new float[]{0.12f, 1.50f, 1.28f})',
     'java.util.Map.entry("divider_barrier_2", new float[]{0.126f, 1.573f, 1.342f})'),
    ('java.util.Map.entry("divider_barrier_3", new float[]{0.15f, 1.53f, 1.28f})',
     'java.util.Map.entry("divider_barrier_3", new float[]{0.170f, 1.737f, 1.453f})'),
    ('java.util.Map.entry("divider_barrier_miku", new float[]{0.15f, 1.53f, 1.41f})',
     'java.util.Map.entry("divider_barrier_miku", new float[]{0.170f, 1.737f, 1.601f})'),
]:
    if old in s:
        s = s.replace(old, new, 1)
        print('DIMS updated:', new.split('"')[3])
io.open(P, 'w', encoding='utf-8').write(s)
