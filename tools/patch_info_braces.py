# -*- coding: utf-8 -*-
"""信息屏模型细化：真正的斜撑（桁架锯齿斜腹杆 + 主杆侧斜拉杆）。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

if 'private static void beam(' not in s:
    # 1) 替换占位方块为真正的斜撑
    old = '''        // 横杆接头座两侧斜撑（从主杆向外的三角撑）
        box(p, vcM2, -0.95f, 8.25f, -0.20f, 0.60f, 8.85f, 0.20f, light);'''
    new = '''        // 桁架锯齿斜腹杆：上下弦之间交替斜杆
        boolean down = true;
        for (float tx = 0.4f; tx > ax1 + 0.4f + 1.6f; tx -= 1.6f) {
            float nx2 = tx - 1.6f;
            float y1a = down ? ARM_Y : 7.95f;
            float y2a = down ? 7.95f : ARM_Y;
            beam(p, vcM2, tx, y1a, 0f, nx2, y2a, 0f, 0.035f, light);
            down = !down;
        }
        // 主杆侧斜拉杆（两根交叉，从主杆伸到横杆/下弦）
        beam(p, vcM2, -0.15f, 7.15f, 0f, -2.30f, ARM_Y, 0f, 0.045f, light);
        beam(p, vcM2, -0.15f, 9.05f, 0f, -2.30f, 7.95f, 0f, 0.045f, light);'''
    assert old in s, '占位方块锚点未匹配'
    s = s.replace(old, new, 1)

    # 2) 在 box 方法前加 beam 方法
    anchor = '''    private static void box(PoseStack.Pose p, VertexConsumer vc,'''
    add = '''    /**
     * 方截面斜杆：从 A 到 B，半宽 r。
     * 用与方向正交的两个轴构造 4 个侧面（与 box 不同的地方是它沿任意方向）。
     */
    private static void beam(PoseStack.Pose p, VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float r, int light) {
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) return;
        dx /= len; dy /= len; dz /= len;
        // 参考轴：方向接近 Z 时改用 Y
        float rx = 0f, ry = 0f, rz = 1f;
        if (Math.abs(dz) > 0.9f) { ry = 1f; rz = 0f; }
        float sx = dy * rz - dz * ry;
        float sy = dz * rx - dx * rz;
        float sz = dx * ry - dy * rx;
        float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl < 1e-5f) return;
        sx /= sl; sy /= sl; sz /= sl;
        float tx = dy * sz - dz * sy;
        float ty = dz * sx - dx * sz;
        float tz = dx * sy - dy * sx;

        float[][] a = new float[4][3];
        float[][] b = new float[4][3];
        for (int i = 0; i < 4; i++) {
            float sgS = (i == 0 || i == 3) ? 1f : -1f;
            float sgT = (i < 2) ? 1f : -1f;
            a[i][0] = ax + sx * r * sgS + tx * r * sgT;
            a[i][1] = ay + sy * r * sgS + ty * r * sgT;
            a[i][2] = az + sz * r * sgS + tz * r * sgT;
            b[i][0] = bx + sx * r * sgS + tx * r * sgT;
            b[i][1] = by + sy * r * sgS + ty * r * sgT;
            b[i][2] = bz + sz * r * sgS + tz * r * sgT;
        }
        float mx = (ax + bx) * 0.5f, my = (ay + by) * 0.5f, mz = (az + bz) * 0.5f;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            float nx = (a[i][0] + a[j][0]) * 0.5f - mx;
            float ny = (a[i][1] + a[j][1]) * 0.5f - my;
            float nz = (a[i][2] + a[j][2]) * 0.5f - mz;
            float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl > 1e-6f) { nx /= nl; ny /= nl; nz /= nl; }
            vtx(p, vc, a[i][0], a[i][1], a[i][2], 0f, 1f, nx, ny, nz, light);
            vtx(p, vc, b[i][0], b[i][1], b[i][2], 0f, 0f, nx, ny, nz, light);
            vtx(p, vc, b[j][0], b[j][1], b[j][2], 1f, 0f, nx, ny, nz, light);
            vtx(p, vc, a[j][0], a[j][1], a[j][2], 1f, 1f, nx, ny, nz, light);
        }
    }

''' + anchor
    assert anchor in s, 'box 锚点未匹配'
    s = s.replace(anchor, add, 1)

    io.open(P, 'w', encoding='utf-8').write(s)
    print('渲染器: 真正斜撑已加')
else:
    print('渲染器: 已有 beam')
