# -*- coding: utf-8 -*-
"""发光道钉尺寸改为 3/16 x 3/16 x 1/16 格；修 DecorRenderer 分支插入。"""
import io

# ---- gen_road_stud.py 尺寸 ----
P = r'tools\gen_road_stud.py'
s = io.open(P, encoding='utf-8').read()
reps = [
    ("b = [vtx(-0.30, 0, -0.30), vtx(0.30, 0, -0.30), vtx(0.30, 0, 0.30), vtx(-0.30, 0, 0.30)]",
     "b = [vtx(-0.09375, 0, -0.09375), vtx(0.09375, 0, -0.09375), vtx(0.09375, 0, 0.09375), vtx(-0.09375, 0, 0.09375)]"),
    ("t = [vtx(-0.24, 0.085, -0.24), vtx(0.24, 0.085, -0.24), vtx(0.24, 0.085, 0.24), vtx(-0.24, 0.085, 0.24)]",
     "t = [vtx(-0.068, 0.0625, -0.068), vtx(0.068, 0.0625, -0.068), vtx(0.068, 0.0625, 0.068), vtx(-0.068, 0.0625, 0.068)]"),
    ("    ys = [0.018, 0.072]\n    xs = [-0.17, 0.17]\n    def zof(y):\n        return zsign * (0.30 - (0.30 - 0.24) * (y / 0.085) + 0.004)",
     "    ys = [0.010, 0.052]\n    xs = [-0.055, 0.055]\n    def zof(y):\n        return zsign * (0.09375 - (0.09375 - 0.068) * (y / 0.0625) + 0.0025)"),
]
for o, n in reps:
    assert o in s, o[:40]
    s = s.replace(o, n, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('gen_road_stud.py 尺寸已改')

# ---- DecorBlock DIMS ----
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
old = 'java.util.Map.entry("road_stud", new float[]{0.30f, 0.30f, 0.085f})'
new = 'java.util.Map.entry("road_stud", new float[]{0.09375f, 0.09375f, 0.0625f})'
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('DecorBlock DIMS road_stud 改为 3/16 x 3/16 x 1/16')

# ---- DecorRenderer：插 road_stud 分支 ----
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if '"road_stud".equals(id)' not in s:
    old = '''        if ("street_lamp".equals(id)) {
            // 路灯：灯头（glow 材质）满亮自发暖白光'''
    new = '''        if ("road_stud".equals(id)) {
            // 发光道钉：钉体金属 + 琥珀透镜（透镜自发光叠加）
            m.render(pose, buf, 1.0f, light, mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS : tex(id));
            m.renderEmissiveOverlay(pose, buf, 1.0f,
                    mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS_E : null);
        } else if ("street_lamp".equals(id)) {
            // 路灯：灯头（glow 材质）满亮自发暖白光'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: road_stud 分支已插入')
else:
    print('DecorRenderer: 已有 road_stud 分支')
