# -*- coding: utf-8 -*-
"""编辑界面：牌面做 3D 倾斜（跟随鼠标，正弦平滑），槽位框跟同一矩阵走。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 1) 加倾斜字段
old = '''    private float animT = 1f;'''
new = '''    private float animT = 1f;

    // ---- 3D 倾斜（跟随鼠标）
    private float tiltX, tiltY;          // 当前角度
    private float tiltXTo, tiltYTo;      // 目标角度
    /** 最大倾斜角（度） */
    private static final float TILT_MAX = 5.0f;'''
assert old in s
s = s.replace(old, new, 1)

# 2) 渲染：把预览 + 槽位框包进倾斜矩阵
old2 = '''        g.fill(x - 3, y - 3, x + previewW + 3, y + previewH + 3, 0xFF202020);
        if (previewTex != null) {
            // 按视口裁 UV：放大 2 倍时只画画布的 1/4
            g.blit(previewTex, x, y, previewW, previewH,
                    (float) vp[0], (float) vp[1], (int) vp[2], (int) vp[3],
                    (int) CANVAS_W, (int) CANVAS_H);
        }

        for (Map.Entry<String, String> en : LABELS.entrySet()) {
            LargeSignPainter.Slot s = LargeSignPainter.SLOTS.get(en.getKey());
            if (s == null) continue;
            int[] r = screenRect(s, vp);
            int sx = r[0], sy = r[1], sw = r[2], sh = r[3];
            if (sx + sw < x || sx > x + previewW || sy + sh < y || sy > y + previewH) continue;

            boolean hover = mouseX >= sx && mouseX < sx + sw && mouseY >= sy && mouseY < sy + sh;
            boolean sel = en.getKey().equals(selected);
            int color = sel ? 0xFFFF8000 : (hover ? 0xFFFFFF00 : 0x40FFFFFF);
            if (sel || hover) g.fill(sx, sy, sx + sw, sy + sh, 0x30FFFFFF);
            g.fill(sx, sy, sx + sw, sy + 1, color);
            g.fill(sx, sy + sh - 1, sx + sw, sy + sh, color);
            g.fill(sx, sy, sx + 1, sy + sh, color);
            g.fill(sx + sw - 1, sy, sx + sw, sy + sh, color);

            if (hover) {
                g.drawString(this.font, en.getValue(), sx, Math.max(4, sy - 10), 0xFFFF80);
            }
        }'''

new2 = '''        // 鼠标位置 → 目标倾斜角（牌子朝鼠标方向转一点）
        tiltYTo = (float) ((mouseX - (x + previewW / 2.0)) / (previewW / 2.0)) * TILT_MAX;
        tiltXTo = (float) (-(mouseY - (y + previewH / 2.0)) / (previewH / 2.0)) * TILT_MAX;
        tiltXTo = Math.max(-TILT_MAX, Math.min(TILT_MAX, tiltXTo));
        tiltYTo = Math.max(-TILT_MAX, Math.min(TILT_MAX, tiltYTo));
        tiltX += (tiltXTo - tiltX) * 0.22f;
        tiltY += (tiltYTo - tiltY) * 0.22f;

        float rx = (float) Math.toRadians(tiltX);
        float ry = (float) Math.toRadians(tiltY);
        // 正交投影下的 3D 旋转（GUI 没有透视，用仿射矩阵近似出倾斜感）
        org.joml.Matrix4f tilt = new org.joml.Matrix4f(
                (float) Math.cos(ry), (float) (Math.sin(rx) * Math.sin(ry)), 0f, 0f,
                0f, (float) Math.cos(rx), 0f, 0f,
                (float) Math.sin(ry), (float) (-Math.sin(rx) * Math.cos(ry)), 1f, 0f,
                0f, 0f, 0f, 1f);

        var ps = g.pose();
        ps.pushPose();
        ps.translate(x + previewW / 2.0, y + previewH / 2.0, 0);
        ps.mulPoseMatrix(tilt);
        ps.translate(-previewW / 2.0, -previewH / 2.0, 0);

        // 牌面衬底（做出一点厚度感）
        g.fill(-5, -5, previewW + 5, previewH + 5, 0xFF141414);
        if (previewTex != null) {
            // 按视口裁 UV：放大 2 倍时只画画布的 1/4
            g.blit(previewTex, 0, 0, previewW, previewH,
                    (float) vp[0], (float) vp[1], (int) vp[2], (int) vp[3],
                    (int) CANVAS_W, (int) CANVAS_H);
        }

        for (Map.Entry<String, String> en : LABELS.entrySet()) {
            LargeSignPainter.Slot sl = LargeSignPainter.SLOTS.get(en.getKey());
            if (sl == null) continue;
            int[] r = screenRect(sl, vp);
            int sx = r[0] - x, sy = r[1] - y, sw = r[2], sh = r[3];
            if (sx + sw < 0 || sx > previewW || sy + sh < 0 || sy > previewH) continue;

            boolean hover = mouseX >= r[0] && mouseX < r[0] + sw
                    && mouseY >= r[1] && mouseY < r[1] + sh;
            boolean sel = en.getKey().equals(selected);
            int color = sel ? 0xFFFF8000 : (hover ? 0xFFFFFF00 : 0x40FFFFFF);
            if (sel || hover) g.fill(sx, sy, sx + sw, sy + sh, 0x30FFFFFF);
            g.fill(sx, sy, sx + sw, sy + 1, color);
            g.fill(sx, sy + sh - 1, sx + sw, sy + sh, color);
            g.fill(sx, sy, sx + 1, sy + sh, color);
            g.fill(sx + sw - 1, sy, sx + sw, sy + sh, color);

            if (hover) {
                g.drawString(this.font, en.getValue(), r[0], Math.max(4, r[1] - 10), 0xFFFF80);
            }
        }
        ps.popPose();'''
assert old2 in s
s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('3D tilt ok:', 'TILT_MAX' in s)
