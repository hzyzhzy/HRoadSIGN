# -*- coding: utf-8 -*-
"""把 7 个线形诱导标注册进装饰方块：ModBlocks / DecorRenderer / DecorBlock / lang / 资源。"""
import io, json

NEW = [
    ('chevron_bent_left', 'lupai1', '弯杆线形诱导标（左）', 'Chevron Sign (Curved Pole, Left)', 0.93, 0.11, 3.43),
    ('chevron_bent_right', 'lupai1', '弯杆线形诱导标（右）', 'Chevron Sign (Curved Pole, Right)', 0.99, 0.11, 2.43),
    ('chevron_straight_right', 'lupai1', '直杆线形诱导标（右）', 'Chevron Sign (Straight Pole, Right)', 0.48, 0.11, 4.38),
    ('chevron_straight_left', 'lupai1', '直杆线形诱导标（左）', 'Chevron Sign (Straight Pole, Left)', 0.48, 0.11, 4.38),
    ('chevron_bent_right_rev', 'lupai1', '弯杆线形诱导标（右·反向）', 'Chevron Sign (Curved Pole, Right Reversed)', 0.93, 0.11, 3.43),
    ('chevron_straight_left_s', 'lupai2', '直杆线形诱导标（左·短）', 'Chevron Sign (Straight Pole, Left, Short)', 0.35, 0.11, 3.26),
    ('chevron_straight_right_s', 'lupai2', '直杆线形诱导标（右·短）', 'Chevron Sign (Straight Pole, Right, Short)', 0.35, 0.11, 3.26),
]

# ---------- ModBlocks ----------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
if 'chevron_bent_left' not in s:
    old = '''            "divider_barrier_miku",
            "street_lamp",
    };'''
    new = '''            "divider_barrier_miku",
            "chevron_bent_left", "chevron_bent_right", "chevron_bent_right_rev",
            "chevron_straight_left", "chevron_straight_right",
            "chevron_straight_left_s", "chevron_straight_right_s",
            "street_lamp",
    };'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ModBlocks: chevrons 已加')

# ---------- DecorRenderer TEX_OF ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'chevron_bent_left' not in s:
    old = '''            Map.entry("street_lamp", "ludeng1"));'''
    new = '''            Map.entry("street_lamp", "ludeng1"),
            Map.entry("chevron_bent_left", "lupai1"),
            Map.entry("chevron_bent_right", "lupai1"),
            Map.entry("chevron_bent_right_rev", "lupai1"),
            Map.entry("chevron_straight_left", "lupai1"),
            Map.entry("chevron_straight_right", "lupai1"),
            Map.entry("chevron_straight_left_s", "lupai2"),
            Map.entry("chevron_straight_right_s", "lupai2"));'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: chevrons TEX_OF 已加')

# ---------- DecorBlock DIMS ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
if 'chevron_bent_left' not in s:
    old = '''            java.util.Map.entry("street_lamp", new float[]{0.35f, 0.35f, 3.0f}));'''
    entries = ',\n'.join('            java.util.Map.entry("%s", new float[]{%sf, %sf, %sf})' % (i, a, b, c) for i, _, _, _, a, b, c in NEW)
    new = '''            java.util.Map.entry("street_lamp", new float[]{0.35f, 0.35f, 3.0f}),
''' + entries + ');'
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorBlock: chevrons DIMS 已加')

# ---------- 生成 blockstate / block model / item model / 图标（复用 gen_decor_resources 的 ITEMS 列表） ----------
P = r'tools\gen_decor_resources.py'
s = io.open(P, encoding='utf-8').read()
if 'chevron_bent_left' not in s:
    old = "    ('street_lamp', 'ludeng1'),\n]"
    add = ''.join("    ('%s', '%s'),\n" % (i, t) for i, t, *_ in NEW)
    new = "    ('street_lamp', 'ludeng1'),\n" + add + "]"
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('gen_decor_resources: chevrons 已加')

# ---------- normals: 把 lupai1/lupai2 加进重做法线的名单 ----------
P = r'tools\regen_normals_decor.py'
s = io.open(P, encoding='utf-8').read()
if "'lupai1'" not in s:
    s = s.replace("'langan5', 'langan6', 'langan10', 'langan11', 'langan7', 'ludeng1']",
                  "'langan5', 'langan6', 'langan10', 'langan11', 'langan7', 'ludeng1', 'lupai1', 'lupai2']")
    io.open(P, 'w', encoding='utf-8').write(s)
    print('regen_normals_decor: lupai 已加')

# ---------- lang ----------
for fn, idx in (('zh_cn.json', 2), ('en_us.json', 3)):
    p = r'src\main\resources\assets\lupai\lang' + '\\' + fn
    d = json.loads(io.open(p, encoding='utf-8-sig').read())
    for row in NEW:
        d['block.lupai.' + row[0]] = row[idx]
    io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2))
print('lang chevrons 已加')
