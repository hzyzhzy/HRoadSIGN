# -*- coding: utf-8 -*-
"""轮廓桩/诱导标翻 180°；三个护栏叠加黄色小灯自发光层。"""
import io

P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()

old = '''        // 鱼骨线：放置方向的反面才是开口方向 —— 额外转 180° 让开口背对玩家
        float yaw = 180f - dir.toYRot() + (db.isMarking() ? 180f : 0f);'''
new = '''        // 这些模型的原朝向与玩家放置朝向相反：再转 180°
        //   鱼骨线：开口背对玩家；轮廓桩：朝左；线形诱导标：画箭头的一面正对玩家
        boolean flip180 = db.isMarking() || db.isChevron() || "delineator_post".equals(id);
        float yaw = 180f - dir.toYRot() + (flip180 ? 180f : 0f);'''
assert old in s
s = s.replace(old, new, 1)

old = '''    /** 初音式隔离栏的发光贴图（中间的青绿色部分会亮） */
    private static final ResourceLocation MIKU_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan7_e.png");'''
new = '''    /** 初音式隔离栏的发光贴图（中间的青绿色部分会亮） */
    private static final ResourceLocation MIKU_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan7_e.png");
    /** 波形护栏的黄色小灯发光贴图（只有金色菱形灯像素亮） */
    private static final ResourceLocation LAMP_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan_e.png");'''
assert old in s
s = s.replace(old, new, 1)

old = '''        } else if ("divider_barrier_miku".equals(id)) {
            // 初音式隔离栏：本体 + 自发光叠加层（中间的青绿色发光）
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
            m.renderEmissiveOverlay(pose, buf, 1.0f, mat -> MIKU_E);
        } else {'''
new = '''        } else if ("divider_barrier_miku".equals(id)) {
            // 初音式隔离栏：本体 + 自发光叠加层（中间的青绿色发光）
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
            m.renderEmissiveOverlay(pose, buf, 1.0f, mat -> MIKU_E);
        } else if ("guardrail_double_wave".equals(id) || "guardrail_triple_wave".equals(id)
                || "highway_median".equals(id)) {
            // 波形护栏/高速隔离带：本体正常光照 + 只有金色小灯像素的自发光层
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
            m.renderEmissiveOverlay(pose, buf, 1.0f, mat -> LAMP_E);
        } else {'''
assert old in s
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('DecorRenderer: 翻转名单 + 黄灯自发光层 已加')
