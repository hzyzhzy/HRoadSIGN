# -*- coding: utf-8 -*-
"""发光道钉 road_stud：注册 + 渲染分支（钉体金属 / 透镜琥珀发光） + lang。"""
import io, json

# ---------- ModBlocks ----------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
if '"road_stud"' not in s:
    old = '''            "chevron_straight_left_s", "chevron_straight_right_s",
            "street_lamp",
    };'''
    new = '''            "chevron_straight_left_s", "chevron_straight_right_s",
            "road_stud",
            "street_lamp",
    };'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ModBlocks: road_stud 已加')

# ---------- DecorBlock DIMS ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
if '"road_stud"' not in s:
    old = '''            java.util.Map.entry("street_lamp", new float[]{0.35f, 0.35f, 3.0f}),'''
    new = old + '''
            java.util.Map.entry("road_stud", new float[]{0.30f, 0.30f, 0.085f}),'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorBlock: road_stud DIMS 已加')

# ---------- DecorRenderer ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'ROAD_STUD_LENS' not in s:
    old = '''            Map.entry("street_lamp", "ludeng1"),'''
    new = '''            Map.entry("street_lamp", "ludeng1"),
            Map.entry("road_stud", "road_stud_body"),'''
    assert old in s
    s = s.replace(old, new, 1)
    old = '''    private static final ResourceLocation MIKU_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan7_e.png");'''
    new = old + '''
    /** 发光道钉：琥珀反光透镜 + 自发光 */
    private static final ResourceLocation ROAD_STUD_LENS = new ResourceLocation(Lupai.MOD_ID, "textures/decor/road_stud_lens.png");
    private static final ResourceLocation ROAD_STUD_LENS_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/road_stud_lens_e.png");'''
    assert old in s
    s = s.replace(old, new, 1)
    old = '''        } else if ("street_lamp".equals(id)) {'''
    new = '''        } else if ("road_stud".equals(id)) {
            // 发光道钉：钉体金属 + 琥珀透镜（透镜自发光叠加）
            m.render(pose, buf, 1.0f, light, mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS : tex(id));
            m.renderEmissiveOverlay(pose, buf, 1.0f,
                    mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS_E : null);
        } else if ("street_lamp".equals(id)) {'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: road_stud 分支已加')

# ---------- lang ----------
for fn, nm in (('zh_cn.json', '发光道钉'), ('en_us.json', 'Glowing Road Stud')):
    p = r'src\main\resources\assets\lupai\lang' + '\\' + fn
    d = json.loads(io.open(p, encoding='utf-8-sig').read())
    d['block.lupai.road_stud'] = nm
    io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2))
print('lang road_stud 已加')
