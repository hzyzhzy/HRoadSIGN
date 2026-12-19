# -*- coding: utf-8 -*-
"""补上 DecorRenderer 的 TEX_OF/常量 与 lang（之前断言失败未写入）。"""
import io, json

P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if '"road_stud", "road_stud_body"' not in s:
    old = '''            Map.entry("street_lamp", "ludeng1"),'''
    new = '''            Map.entry("road_stud", "road_stud_body"),
            Map.entry("street_lamp", "ludeng1"),'''
    assert old in s
    s = s.replace(old, new, 1)
if 'ROAD_STUD_LENS' not in s:
    old = '''    private static final ResourceLocation MIKU_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/langan7_e.png");'''
    new = old + '''
    /** 发光道钉：琥珀反光透镜 + 自发光 */
    private static final ResourceLocation ROAD_STUD_LENS = new ResourceLocation(Lupai.MOD_ID, "textures/decor/road_stud_lens.png");
    private static final ResourceLocation ROAD_STUD_LENS_E = new ResourceLocation(Lupai.MOD_ID, "textures/decor/road_stud_lens_e.png");'''
    assert old in s
    s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('DecorRenderer 常量/TEX_OF 已补')

for fn, nm in (('zh_cn.json', '发光道钉'), ('en_us.json', 'Glowing Road Stud')):
    p = r'src\main\resources\assets\lupai\lang' + '\\' + fn
    d = json.loads(io.open(p, encoding='utf-8-sig').read())
    d['block.lupai.road_stud'] = nm
    io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2))
print('lang 已补')
