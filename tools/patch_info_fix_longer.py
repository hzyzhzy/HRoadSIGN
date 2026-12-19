# -*- coding: utf-8 -*-
"""修信息屏加长时的三个问题：扶手不动、斜腹杆超出、横杆端超出。"""
import io

P = r'src\main\java\com\hzy\lupai\client\HighwayInfoScreenRenderer.java'
s = io.open(P, encoding='utf-8').read()

old = '''                if (nm.equals("arm") || nm.equals("chord_lower")) {  // 长杆延长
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
                // 其余（近侧主杆 / 近侧抱箍）：不动
                drawElem(p, buf, e, 0f, 1f, light);
                continue;'''

new = '''                if (nm.equals("arm") || nm.equals("chord_lower")) {
                    // 长杆：以右端 0.24 为锚点缩放，左端正好落在远杆外侧 0.24（与默认一致，不穿出）
                    float kk = (10.38f + dx) / 10.38f;
                    drawElem(p, buf, e, 0.24f * (1f - kk), kk, light);
                    continue;
                }
                if (nm.startsWith("railing_")) {                // 扶手：跟屏幕一起按 f 缩放（覆盖范围对齐）
                    drawElem(p, buf, e, 0f, f, light);
                    continue;
                }
                if (nm.startsWith("truss_vertical")) {          // 竖腹杆：每 1.6 复制一节，限制不越过远杆
                    drawElem(p, buf, e, 0f, 1f, light);
                    int k = (int) Math.floor((1.56f + dx) / 1.6f);
                    for (int j = 1; j <= k; j++) drawElem(p, buf, e, -1.6f * j, 1f, light);
                    continue;
                }
                if (nm.startsWith("truss_diagonal")) {          // 斜腹杆：每 3.2 复制一节，限制不越过远杆
                    drawElem(p, buf, e, 0f, 1f, light);
                    int k = (int) Math.floor((1.58f + dx) / 3.2f);
                    for (int j = 1; j <= k; j++) drawElem(p, buf, e, -3.2f * j, 1f, light);
                    continue;
                }
                // 其余（近侧主杆 / 近侧抱箍）：不动
                drawElem(p, buf, e, 0f, 1f, light);
                continue;'''

assert old in s, 'longer 分支锚点未匹配'
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('longer 分支已修：扶手按 f 缩放 / 斜腹杆限制不越过远杆 / 横杆锚定右端')
