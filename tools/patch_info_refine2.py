# -*- coding: utf-8 -*-
"""信息屏细化 2：下弦下移+腹杆跟随、删上部斜撑、抱箍封口、两侧扶手、屏幕连接细化。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

if 'LOWER_Y' not in s:
    # 1) 下弦 7.95 -> LOWER_Y=7.15，竖腹杆/锯齿斜腹杆跟着变
    old = '''        // ---- 下弦杆（桁架下弦，Y=7.95）
        coneX(p, vcM, ax0, ax1, 7.95f, 0.12f, 0.10f, light);
        // 桁架竖腹杆
        for (float tx = ax0 - 0.6f; tx > ax1 + 0.4f; tx -= 1.6f) {
            box(p, vcM, tx - 0.035f, 7.95f, -0.035f, tx + 0.035f, ARM_Y, 0.035f, light);
        }
        // 桁架锯齿斜腹杆（真正的斜杆）
        boolean down = true;
        for (float tx = ax0 - 0.6f; tx > ax1 + 0.4f + 1.6f; tx -= 1.6f) {
            float nx2 = tx - 1.6f;
            float y1a = down ? ARM_Y : 7.95f;
            float y2a = down ? 7.95f : ARM_Y;
            beam(p, vcM, tx, y1a, 0f, nx2, y2a, 0f, 0.035f, light);
            down = !down;
        }
        // 主杆侧斜拉杆：从主杆伸到桁架
        beam(p, vcM, -0.10f, 7.20f, 0f, -2.0f, ARM_Y, 0f, 0.04f, light);
        beam(p, vcM, -0.10f, 9.00f, 0f, -2.0f, 7.95f, 0f, 0.04f, light);
        beam(p, vcM, farPoleX + 0.10f, 7.20f, 0f, farPoleX + 2.0f, ARM_Y, 0f, 0.04f, light);
        beam(p, vcM, farPoleX + 0.10f, 9.00f, 0f, farPoleX + 2.0f, 7.95f, 0f, 0.04f, light);'''
    new = '''        // ---- 下弦杆（桁架下弦，Y=7.15 —— 与上横杆 8.5 拉开距离，参照图2的桁架高度）
        final float LOWER_Y = 7.15f;
        coneX(p, vcM, ax0, ax1, LOWER_Y, 0.12f, 0.10f, light);
        // 桁架竖腹杆
        for (float tx = ax0 - 0.6f; tx > ax1 + 0.4f; tx -= 1.6f) {
            box(p, vcM, tx - 0.035f, LOWER_Y, -0.035f, tx + 0.035f, ARM_Y, 0.035f, light);
        }
        // 桁架锯齿斜腹杆（跟随下弦下移）
        boolean down = true;
        for (float tx = ax0 - 0.6f; tx > ax1 + 0.4f + 1.6f; tx -= 1.6f) {
            float nx2 = tx - 1.6f;
            float y1a = down ? ARM_Y : LOWER_Y;
            float y2a = down ? LOWER_Y : ARM_Y;
            beam(p, vcM, tx, y1a, 0f, nx2, y2a, 0f, 0.035f, light);
            down = !down;
        }
        // 主杆侧斜拉杆：只保留下方那根（原来从 9.0 出发的上部斜撑已随柱顶降到 8.7 删掉）
        beam(p, vcM, -0.10f, LOWER_Y, 0f, -2.0f, ARM_Y, 0f, 0.04f, light);
        beam(p, vcM, farPoleX + 0.10f, LOWER_Y, 0f, farPoleX + 2.0f, ARM_Y, 0f, 0.04f, light);'''
    assert old in s, '桁架段锚点未匹配'
    s = s.replace(old, new, 1)

    # 2) 屏幕到横杆的连接细化 + 两侧细扶手
    old = '''        // 屏幕到横杆的竖杆：两端各一根（远端随长度移动）
        for (float tx : new float[]{x0 + 0.35f, x1 - 0.35f}) {
            box(p, vcM, tx - 0.055f, ARM_Y, zb - 0.02f, tx + 0.055f, y0 - 0.06f, zf, light);
        }'''
    new = '''        // 屏幕到横杆的连接：下沿横梁 + 两端竖杆（带横杆抱箍）+ 斜撑
        box(p, vcM, x0 - 0.02f, y0 - 0.12f, zb - 0.03f, x1 + 0.02f, y0 - 0.02f, zf, light);
        for (float tx : new float[]{x0 + 0.35f, x1 - 0.35f}) {
            // 横杆上的抱箍
            box(p, vcM, tx - 0.055f, ARM_Y - 0.16f, -0.17f, tx + 0.055f, ARM_Y + 0.16f, 0.17f, light);
            // 竖杆（从抱箍到屏幕底）
            box(p, vcM, tx - 0.045f, ARM_Y + 0.16f, zb - 0.01f, tx + 0.045f, y0 - 0.10f, zf, light);
        }
        // 竖杆两侧斜撑
        beam(p, vcM, x0 + 0.35f, ARM_Y + 0.12f, 0.14f, x0 + 1.15f, y0 - 0.08f, 0.14f, 0.025f, light);
        beam(p, vcM, x1 - 0.35f, ARM_Y + 0.12f, 0.14f, x1 - 1.15f, y0 - 0.08f, 0.14f, 0.025f, light);

        // ---- 屏幕两侧的细扶手（参照图2：横杆上方两侧的护栏）
        railing(p, vcM, farPoleX + 0.35f, x0 - 0.10f, light);
        railing(p, vcM, x1 + 0.10f, -0.35f, light);'''
    assert old in s, '连接段锚点未匹配'
    s = s.replace(old, new, 1)

    # 3) railing 方法（加在 beam 之前）
    anchor = '''    /** 方截面斜杆：从 A 到 B，半宽 r */'''
    add = '''    /** 屏幕两侧的细扶手：两根横管 + 一排立柱 */
    private static void railing(PoseStack.Pose p, VertexConsumer vc, float xa, float xb, int light) {
        if (xb - xa < 0.25f) return;
        float top = 9.55f, mid = 9.10f, bot = 8.72f;
        beam(p, vc, xa, top, 0f, xb, top, 0f, 0.025f, light);
        beam(p, vc, xa, mid, 0f, xb, mid, 0f, 0.02f, light);
        int n = Math.max(1, Math.round((xb - xa) / 0.8f));
        for (int i = 0; i <= n; i++) {
            float x = xa + (xb - xa) * i / n;
            box(p, vc, x - 0.02f, bot, -0.02f, x + 0.02f, top, 0.02f, light);
        }
    }

''' + anchor
    assert anchor in s, 'beam 锚点未匹配'
    s = s.replace(anchor, add, 1)

    # 4) coneY 加顶/底封口
    old = '''            vtx(p, vc, xc + r * c1, y0, zc + r * s1, u1, 1f, c1, 0f, s1, light);
        }
    }'''
    new = '''            vtx(p, vc, xc + r * c1, y0, zc + r * s1, u1, 1f, c1, 0f, s1, light);
        }
        // 上下封口（否则柱顶看到环形的空洞）
        for (int i = 0; i < SIDES; i++) {
            double a0 = i * 2.0 * Math.PI / SIDES, a1 = (i + 1) * 2.0 * Math.PI / SIDES;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            // 顶盖（法线 +Y）
            vtx(p, vc, xc, y1, zc, 0.5f, 0.5f, 0f, 1f, 0f, light);
            vtx(p, vc, xc + r * c0, y1, zc + r * s0, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, 1f, 0f, light);
            vtx(p, vc, xc + r * c1, y1, zc + r * s1, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, 1f, 0f, light);
            vtx(p, vc, xc + r * c1, y1, zc + r * s1, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, 1f, 0f, light);
            // 底盖（法线 -Y）
            vtx(p, vc, xc, y0, zc, 0.5f, 0.5f, 0f, -1f, 0f, light);
            vtx(p, vc, xc + r * c1, y0, zc + r * s1, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0f, -1f, 0f, light);
            vtx(p, vc, xc + r * c0, y0, zc + r * s0, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, -1f, 0f, light);
            vtx(p, vc, xc + r * c0, y0, zc + r * s0, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0f, -1f, 0f, light);
        }
    }'''
    assert old in s, 'coneY 锚点未匹配'
    s = s.replace(old, new, 1)

    io.open(P, 'w', encoding='utf-8').write(s)
    print('渲染器: 下弦下移/删上部斜撑/抱箍封口/扶手/连接细化 已改')
else:
    print('渲染器: 已改过')
