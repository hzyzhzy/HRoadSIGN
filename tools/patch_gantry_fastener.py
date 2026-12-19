# -*- coding: utf-8 -*-
"""GantryRenderer：每个占用槽位加一根竖杆 + 横梁上的扣件（抱箍方块），与灯杆固定方式一致。"""
import io

P = r'src\main\java\com\hzy\lupai\client\GantryRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'drawBox' not in s:
    old = '''            float y1 = 8.25f, y0 = y1 - h, z = 0.30f;'''
    new = '''            float y1 = 8.25f, y0 = y1 - h, z = 0.30f;
            // 竖杆 + 横梁扣件（抱箍）
            {
                VertexConsumer vcm = buf.getBuffer(cut(METAL));
                drawBox(p, vcm, xc - 0.045f, y1 - 0.02f, 0.06f, xc + 0.045f, 8.52f, 0.16f, light);
                drawBox(p, vcm, xc - 0.085f, 8.34f, 0.02f, xc + 0.085f, 8.64f, 0.20f, light);
            }'''
    assert old in s
    s = s.replace(old, new, 1)
    k = s.find('    private static RenderType cut(ResourceLocation tex) {')
    helper = '''    private static void drawBox(PoseStack.Pose p, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, int light) {
        quad(p, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, light);
        quad(p, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1, light);
        quad(p, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, light);
        quad(p, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0, light);
        quad(p, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0, light);
        quad(p, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0, light);
    }

    private static void quad(PoseStack.Pose p, VertexConsumer vc, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, float nx, float ny, float nz, int light) {
        vtx(p, vc, ax, ay, az, 0f, 1f, nx, ny, nz, light);
        vtx(p, vc, bx, by, bz, 1f, 1f, nx, ny, nz, light);
        vtx(p, vc, cx, cy, cz, 1f, 0f, nx, ny, nz, light);
        vtx(p, vc, dx, dy, dz, 0f, 0f, nx, ny, nz, light);
    }

'''
    assert k > 0
    s = s[:k] + helper + s[k:]
    io.open(P, 'w', encoding='utf-8').write(s)
    print('GantryRenderer: 竖杆+扣件 已加')
else:
    print('已有')
