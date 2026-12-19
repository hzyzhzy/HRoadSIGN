# -*- coding: utf-8 -*-
"""信息屏长度变化：超过默认 9 时「在中间复制一截」，而不是整体均匀拉伸。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

start = s.index('        // 用户精修过的 bbmodel（info_screen_user.json），默认长度 9；长度变化时按比例缩放 X')
end = s.index('        // LED 点阵面：按 screen_bezel 的包围盒内缩 0.06 得到屏幕区域')

new_block = '''        // 用户精修过的 bbmodel（info_screen_user.json），默认长度 9
        float f = (len + 0.9f) / 9.9f;
        float dx = Math.max(0f, len - 9f);
        boolean longer = len > 9;

        float[] bezel = null;
        for (BakedElem e : BAKED) {
            if ("screen_bezel".equals(e.name)) { bezel = boundsOf(e); break; }
        }

        for (BakedElem e : BAKED) {
            String nm = e.name;
            float[] b = boundsOf(e);
            float cx = (b[0] + b[3]) * 0.5f;

            if (longer) {
                // ---- 加长：不拉伸，中间复制增加一截 ----
                if (nm.startsWith("screen_")) {                 // 屏幕组合：保持大小，居中随长度移动
                    drawElem(p, buf, e, -dx * 0.5f, 1f, light);
                    continue;
                }
                if (nm.startsWith("pole_far") || nm.equals("brace_far")
                        || (nm.startsWith("collar_near") && cx < -5f)) {  // 远端主杆一组：跟着往外走
                    drawElem(p, buf, e, -dx, 1f, light);
                    continue;
                }
                if (nm.equals("arm") || nm.equals("chord_lower")) {  // 长杆延长
                    drawElem(p, buf, e, 0f, f, light);
                    continue;
                }
                if (nm.startsWith("truss_vertical")) {          // 竖腹杆：每 1.6 复制一节
                    drawElem(p, buf, e, 0f, 1f, light);
                    int k = (int) Math.ceil(dx / 1.6f);
                    for (int j = 1; j <= k; j++) drawElem(p, buf, e, -1.6f * j, 1f, light);
                    continue;
                }
                if (nm.startsWith("truss_diagonal")) {          // 斜腹杆：每 3.2（一个完整来回）复制一节
                    drawElem(p, buf, e, 0f, 1f, light);
                    int k = (int) Math.ceil(dx / 3.2f);
                    for (int j = 1; j <= k; j++) drawElem(p, buf, e, -3.2f * j, 1f, light);
                    continue;
                }
                if (nm.startsWith("railing_")) {                // 扶手：按每段 2.07 复制
                    boolean farSide = cx < -8f;
                    float baseShift = farSide ? -dx : 0f;
                    drawElem(p, buf, e, baseShift, 1f, light);
                    int k = (int) Math.ceil(dx / 2.07f / 2f);
                    for (int j = 1; j <= k; j++) drawElem(p, buf, e, baseShift - 2.07f * j, 1f, light);
                    continue;
                }
                // 其余（近侧主杆 / 近侧抱箍）：不动
                drawElem(p, buf, e, 0f, 1f, light);
                continue;
            }

            // ---- 长度 <= 9：保持原样（等比收缩） ----
            boolean far = nm.startsWith("pole_far");
            boolean nearStatic = nm.startsWith("pole_near") || nm.startsWith("collar_near")
                    || nm.startsWith("brace_far");
            if (far) drawElem(p, buf, e, -(len - 9f), 1f, light);
            else if (nearStatic) drawElem(p, buf, e, 0f, 1f, light);
            else drawElem(p, buf, e, 0f, f, light);
        }

'''
s = s[:start] + new_block + s[end:]

# 加 drawElem 助手（在 boundsOf 之前）
anchor = '    /** [minX, minY, minZ, maxX, maxY, maxZ] */'
helper = '''    /** 画一个元素：shiftX 平移；sx 为 X 缩放（仅长杆用） */
    private static void drawElem(PoseStack.Pose p, MultiBufferSource buf, BakedElem e, float shiftX, float sx, int light) {
        VertexConsumer vc = buf.getBuffer(cutout(texFor(e.name)));
        float[] a = e.verts;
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

''' + anchor
assert anchor in s, 'boundsOf 锚点未匹配'
s = s.replace(anchor, helper, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('渲染器: 已改为「加长时中间复制一截」')
