# -*- coding: utf-8 -*-
"""信息屏修正：剔除包围盒 + 两端竖杆 + 点阵字体变细 + 模型细化。"""
import io

# ---------------- 1) BE: getRenderBoundingBox ----------------
P = r'src\main\java\com\hzy\lupai\block\HighwayInfoScreenBlockEntity.java'
s = io.open(P, encoding='utf-8').read()
if 'getRenderBoundingBox' not in s:
    old = '    // ------------------------------------------------------------------ NBT / 同步'
    new = '''    /**
     * 渲染包围盒：主杆 + 横杆 + 屏幕。默认的 1×1 方块盒会让整个屏幕在视野边缘被整块剔除，
     * 必须撑开（和灯杆 BE 同口径）。
     */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        BlockPos p = getBlockPos();
        double r = MAX_ARM + 2.0;
        return new net.minecraft.world.phys.AABB(
                p.getX() - r, p.getY() - 2.0, p.getZ() - r,
                p.getX() + 1.0 + r, p.getY() + 12.0, p.getZ() + 1.0 + r);
    }

    // ------------------------------------------------------------------ NBT / 同步'''
    assert old in s, 'BE 锚点未匹配'
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('BE: getRenderBoundingBox 已加')
else:
    print('BE: 已有包围盒')

# ---------------- 2) 渲染器改动 ----------------
P2 = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s2 = io.open(P2, encoding='utf-8').read()

# 2a) 点阵字体变细：阈值 90 -> 130
old = '                boolean lit = sum > (long) (DOT * DOT) * 90;'
new = '                boolean lit = sum > (long) (DOT * DOT) * 130;   // 阈值调高 → 笔画变细'
assert old in s2, 'led 阈值锚点未匹配'
s2 = s2.replace(old, new, 1)

# 2b) 竖杆放到屏幕两端 + 加下弦桁架/边框/背档
old = '''        // 3) 屏幕盒子（正面 LED 点阵，其余暗色）
        float[] r = screenRect(len);
        float x0 = r[0], x1 = r[1], y0 = r[2], y1 = r[3];
        float zf = 0.20f, zb = 0.12f;

        VertexConsumer vcDark = buf.getBuffer(cutout(DARK_TEX));
        // 背面
        faceZ(p, vcDark, zb, x0, y0, x1, y1, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f, light, false);
        // 上下左右侧面
        faceY(p, vcDark, y1, x0, x1, zb, zf, 1f, light, true);
        faceY(p, vcDark, y0, x0, x1, zb, zf, 1f, light, false);
        faceX(p, vcDark, x0, y0, y1, zb, zf, 1f, light, false);
        faceX(p, vcDark, x1, y0, y1, zb, zf, 1f, light, true);

        // 4) 屏幕到横杆的支撑（短竖杆，暗色）
        for (float tx : new float[]{x0 + (x1 - x0) * 0.22f, x0 + (x1 - x0) * 0.78f}) {
            box(p, vcDark, tx - 0.06f, ARM_Y, zb, tx + 0.06f, y0 + 0.02f, zf, light);
        }

        // 5) 正面 LED 点阵（emissive）
        drawLedFace(be, pose, buf, x0, x1, y0, y1, zf, partialTick);'''

new = '''        // ---- 细化：下弦杆（与上横杆平行的桁架下弦，Y=7.95）----
        VertexConsumer vcM2 = buf.getBuffer(cutout(METAL_TEX));
        coneX(p, vcM2, JOINT_RIGHT_X, -len + ARM_ROOT_X, 7.95f, 0.12f, 0.10f, light);
        // 桁架竖腹杆：上下弦之间的短竖杆，每 1.6 格一根
        for (float tx = 0.4f; tx > ax1 + 0.4f; tx -= 1.6f) {
            box(p, vcM2, tx - 0.035f, 7.95f, -0.035f, tx + 0.035f, ARM_Y, 0.035f, light);
        }
        // 横杆接头座两侧斜撑（从主杆向外的三角撑）
        box(p, vcM2, -0.95f, 8.25f, -0.20f, 0.60f, 8.85f, 0.20f, light);

        // 3) 屏幕盒子（正面 LED 点阵，其余暗色）
        float[] r = screenRect(len);
        float x0 = r[0], x1 = r[1], y0 = r[2], y1 = r[3];
        float zf = 0.20f, zb = 0.12f;

        VertexConsumer vcDark = buf.getBuffer(cutout(DARK_TEX));
        // 屏幕外框（比 LED 面大一圈的深色边框，形成 bezel）
        float fx0 = x0 - 0.06f, fx1 = x1 + 0.06f, fy0 = y0 - 0.06f, fy1 = y1 + 0.06f;
        box(p, vcDark, fx0, fy0, zb - 0.01f, fx1, fy1, zf + 0.004f, light);
        // 屏幕背面（暗色）
        faceZ(p, vcDark, zb, x0, y0, x1, y1, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f, light, false);

        // 4) 屏幕到横杆的竖杆：**两端各一根**，远端的随长度移动
        for (float tx : new float[]{x0 + 0.35f, x1 - 0.35f}) {
            // 竖杆（暗色金属），从横杆顶面一直到屏幕底
            box(p, vcM2, tx - 0.055f, ARM_Y, zb - 0.02f, tx + 0.055f, y0 - 0.06f, zf, light);
        }
        // 屏幕背面横档（加强筋，暗色）
        box(p, vcDark, x0 + 0.15f, y0 + 0.25f, zb - 0.05f, x1 - 0.15f, y0 + 0.33f, zb, light);
        box(p, vcDark, x0 + 0.15f, y1 - 0.35f, zb - 0.05f, x1 - 0.15f, y1 - 0.27f, zb, light);

        // 5) 正面 LED 点阵（emissive）
        drawLedFace(be, pose, buf, x0, x1, y0, y1, zf + 0.008f, partialTick);'''
assert old in s2, 'screen 段落锚点未匹配'
s2 = s2.replace(old, new, 1)

io.open(P2, 'w', encoding='utf-8').write(s2)
print('渲染器: 字体变细 + 两端竖杆 + 桁架/边框/背档细化')
