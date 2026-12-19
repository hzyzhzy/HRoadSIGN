# -*- coding: utf-8 -*-
"""ObjModel 加半透明叠加渲染；DecorRenderer：film 材质→film_overlay（透明膜，带 _n/_s）。"""
import io

# ---------- ObjModel ----------
P = r'src\main\java\com\hzy\lupai\render\ObjModel.java'
s = io.open(P, encoding='utf-8').read()
if 'renderTranslucentOverlay' not in s:
    method = '''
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
'''
    s = s.rstrip()
    s = s[:s.rfind('}')].rstrip() + '\n' + method
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ObjModel: renderTranslucentOverlay 已加')

# ---------- DecorRenderer ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'FILM_OVERLAY' not in s:
    anchor = '''    private static final Map<String, ObjModel> MODELS = new HashMap<>();'''
    add = '''    /** 诱导标正面的透明反光膜贴图（带同目录 film_overlay_n.png / film_overlay_s.png） */
    private static final ResourceLocation FILM_OVERLAY =
            new ResourceLocation(Lupai.MOD_ID, "textures/decor/film_overlay.png");

''' + anchor
    assert anchor in s
    s = s.replace(anchor, add, 1)

    old = '''        } else {
            m.render(pose, buf, 1.0f, light, mat -> "arrow".equals(mat) ? arrowTex(id) : tex(id));
        }
        pose.popPose();'''
    new = '''        } else if (db.isChevron()) {
            // 诱导标：原本体（原牌面颜色）+ 正面叠一层透明反光膜（film 材质，带法线/PBR）
            m.renderTranslucentOverlay(pose, buf, 1.0f, light,
                    mat -> "film".equals(mat) ? FILM_OVERLAY : tex(id),
                    mat -> "film".equals(mat));
        } else {
            m.render(pose, buf, 1.0f, light, mat -> "arrow".equals(mat) ? arrowTex(id) : tex(id));
        }
        pose.popPose();'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: chevron → 透明反光膜叠加 已加')
