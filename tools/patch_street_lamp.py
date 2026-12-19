# -*- coding: utf-8 -*-
"""把路灯 street_lamp 接入装饰方块系统，并让 glow 材质灯头自发光。"""
import io

# ---------- ObjModel: 加 renderWithEmissive ----------
P = r'src\main\java\com\hzy\lupai\render\ObjModel.java'
s = io.open(P, encoding='utf-8').read()
if 'renderWithEmissive' not in s:
    method = '''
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
}
'''
    assert s.rstrip().endswith('}')
    s = s.rstrip()
    s = s[:s.rfind('}')].rstrip() + '\n' + method
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ObjModel: 已加 renderWithEmissive')

# ---------- DecorRenderer ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
s = s.replace('''            Map.entry("divider_barrier_miku", "langan7"));''',
              '''            Map.entry("divider_barrier_miku", "langan7"),
            Map.entry("street_lamp", "ludeng1"));''')
s = s.replace('''        m.render(pose, buf, 1.0f, light, mat -> tex(id));
        pose.popPose();''',
              '''        if ("street_lamp".equals(id)) {
            // 路灯：灯头（glow 材质）满亮自发暖白光
            m.renderWithEmissive(pose, buf, 1.0f, light, mat -> tex(id),
                    mat -> mat.startsWith("glow"));
        } else {
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
        }
        pose.popPose();''')
io.open(P, 'w', encoding='utf-8').write(s)
print('DecorRenderer: street_lamp 接入')

# ---------- ModBlocks: 加 street_lamp ----------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
s = s.replace('''            "divider_barrier_miku",
    };''', '''            "divider_barrier_miku",
            "street_lamp",
    };''')
io.open(P, 'w', encoding='utf-8').write(s)
print('ModBlocks: 加 street_lamp')

# ---------- DecorBlock: DIMS + 路灯碰撞形状 ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
s = s.replace('''            java.util.Map.entry("divider_barrier_miku", new float[]{0.15f, 1.53f, 1.41f}));''',
              '''            java.util.Map.entry("divider_barrier_miku", new float[]{0.15f, 1.53f, 1.41f}),
            java.util.Map.entry("street_lamp", new float[]{0.35f, 0.35f, 3.0f}));''')
old = '''        float[] d = DIMS.get(modelId);
        if (d == null) return Shapes.block();'''
new = '''        if ("street_lamp".equals(modelId)) {
            // 路灯：只给中间主杆一个碰撞柱（灯头/悬臂在高处，不挡路）
            return Shapes.box(0.5 - 0.3, 0.0, 0.5 - 0.3, 0.5 + 0.3, 3.0, 0.5 + 0.3);
        }
        float[] d = DIMS.get(modelId);
        if (d == null) return Shapes.block();'''
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('DecorBlock: street_lamp 形状')

# ---------- DecorBlockEntity: 包围盒 ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlockEntity.java'
s = io.open(P, encoding='utf-8').read()
old = '''        return new AABB(this.worldPosition).inflate(3.5, 3.0, 3.5);'''
new = '''        if (getBlockState().getBlock() instanceof DecorBlock db && "street_lamp".equals(db.getModelId())) {
            return new AABB(this.worldPosition).inflate(4.5, 17.0, 4.5);   // 路灯高 16 格、左右悬臂 ±4 格
        }
        return new AABB(this.worldPosition).inflate(3.5, 3.0, 3.5);'''
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('DecorBlockEntity: 包围盒')

# ---------- lang ----------
import json
for fn, nm in (('zh_cn.json', '道路路灯'), ('en_us.json', 'Road Street Lamp')):
    p = r'src\main\resources\assets\lupai\lang' + '\\' + fn
    d = json.loads(io.open(p, encoding='utf-8-sig').read())
    d['block.lupai.street_lamp'] = nm
    io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2))
print('lang street_lamp')
