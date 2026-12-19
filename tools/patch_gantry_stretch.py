# -*- coding: utf-8 -*-
"""GantryRenderer：横杆拉长时的变化（复制节段/端点平移/标牌随长度均布）。"""
import io

P = r'src\main\java\com\hzy\lupai\client\GantryRenderer.java'
s = io.open(P, encoding='utf-8').read()
i = s.find('        float f = (len + 0.9f) / 9.9f;')
j = s.find('        // 槽位标牌')
assert i > 0 and j > i, 'render anchor not found'
new = '''        float f = (len + 0.9f) / 9.9f;
        float dx = Math.max(0f, len - 9f);
        float dxFar = -(len - 9f);
        float kArm = (10.38f + dx) / 10.38f;
        if (ELEMS != null) {
            VertexConsumer vc = buf.getBuffer(cut(METAL));
            for (Elem e : ELEMS) {
                String nm = e.name;
                float[] a = e.v;
                boolean far = "pole_far_shaft".equals(nm) || "brace_far".equals(nm);
                boolean collar = "collar_near".equals(nm);
                float cxEl = 0;
                if (collar) { float mn = 1e9f; for (int i2 = 0; i2 < a.length; i2 += 8) mn = Math.min(mn, a[i2]); cxEl = mn; }
                boolean collarFar = collar && cxEl < -5f;
                if ("truss_vertical".equals(nm)) {
                    drawElem(p, vc, a, 0f, 1f, light);
                    int k = len > 9 ? (int) Math.floor((1.56f + dx) / 1.6f) : 0;
                    for (int j2 = 1; j2 <= k; j2++) drawElem(p, vc, a, -1.6f * j2, 1f, light);
                } else if ("truss_diagonal".equals(nm)) {
                    drawElem(p, vc, a, 0f, 1f, light);
                    int k = len > 9 ? (int) Math.floor((1.58f + dx) / 3.2f) : 0;
                    for (int j2 = 1; j2 <= k; j2++) drawElem(p, vc, a, -3.2f * j2, 1f, light);
                } else if ("arm".equals(nm) || "chord_lower".equals(nm)) {
                    if (len > 9) drawElem(p, vc, a, 0.24f * (1f - kArm), kArm, light);
                    else drawElem(p, vc, a, 0f, f, light);
                } else if (far || collarFar) {
                    drawElem(p, vc, a, dxFar, 1f, light);
                } else if ("pole_near_shaft".equals(nm) || collar) {
                    drawElem(p, vc, a, 0f, 1f, light);
                } else {
                    drawElem(p, vc, a, 0f, f, light);
                }
            }
        }

'''
s = s[:i] + new + s[j:]

old = '''            float xc = -(1.5f + i * 1.0f);'''
new2 = '''            float spacing = (len - 0.3f) / GantryBlockEntity.MAX_SLOTS;
            float xc = -(1.0f + (i + 0.5f) * spacing);'''
assert old in s
s = s.replace(old, new2, 1)

# drawElem helper
if 'private static void drawElem' not in s:
    k = s.find('    private static RenderType cut(ResourceLocation tex) {')
    helper = '''    private static void drawElem(PoseStack.Pose p, VertexConsumer vc, float[] a, float shiftX, float sx, int light) {
        for (int i = 0; i + 7 < a.length; i += 8) {
            float x = a[i] * sx + shiftX;
            float nx = a[i + 5], ny = a[i + 6], nz = a[i + 7];
            if (sx != 1f) {
                nx /= sx;
                float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (nl > 1e-6f) { nx /= nl; ny /= nl; nz /= nl; }
            }
            vtx(p, vc, x, a[i + 1], a[i + 2], a[i + 3], a[i + 4], nx, ny, nz, light);
        }
    }

'''
    assert k > 0
    s = s[:k] + helper + s[k:]
io.open(P, 'w', encoding='utf-8').write(s)
print('GantryRenderer: 拉长逻辑已完善')
