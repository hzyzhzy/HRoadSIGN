# -*- coding: utf-8 -*-
"""小牌 3D 预览两处修正：
   1) 回到负 Y 缩放（显示正确、文字不镜像），垂直居中用 +1.1
   2) 用 scissor 把模型裁在预览区内，绝不会盖到下面的按钮
"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

old = '''        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH / 2.0, 200.0);
        // ⚠ 不能用 scale(s, -s, s)：那是镜像（行列式 -1），法线会朝里，
        //    一转起来光照就翻，肉眼看到的就是"亮度一直在变"。
        //    改成纯旋转（绕 X 转 180°），Y 照样翻转，法线却是对的。
        pose.scale(scale, scale, scale);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(180f));'''
new = '''        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH / 2.0, 200.0);
        // 用负 Y 缩放把「Y 朝上」的模型塞进「Y 朝下」的界面。
        // ⚠ 别改成 rotateX(180)：那是纯旋转，会把牌子的正面转到背面去，文字就镜像了。
        pose.scale(scale, -scale, scale);'''
assert old in s, 'scale block'
s = s.replace(old, new, 1)

old2 = '''        pose.translate(0f, -1.1f, 0f);'''
new2 = '''        // 模型 y 范围 -0.5~2.7，中心 1.1；负缩放后要加回 1.1 才在预览区正中
        pose.translate(0f, 1.1f, 0f);'''
assert old2 in s, 'center block'
s = s.replace(old2, new2, 1)

# scissor 裁剪：模型出不了预览区
old3 = '''        try {
            // 关键：先把 GUI 已经提交的面板绘制刷出去，否则模型会盖住下面的按钮
            g.flush();
            var buf = mc.renderBuffers().bufferSource();
            model.render(pose, buf, 1.0f, 0xF000F0,
                    mat -> (mat != null && mat.contains("metal")) ? metal : panel);
            buf.endBatch();
        } catch (Throwable ignored) {
        }'''
new3 = '''        // 关键：把模型裁在预览区里，否则它会盖到下面的按钮条上
        g.enableScissor(x, y, x + previewW, y + previewH);
        try {
            var buf = mc.renderBuffers().bufferSource();
            model.render(pose, buf, 1.0f, 0xF000F0,
                    mat -> (mat != null && mat.contains("metal")) ? metal : panel);
            buf.endBatch();
        } catch (Throwable ignored) {
        } finally {
            g.disableScissor();
        }'''
assert old3 in s, 'render block'
s = s.replace(old3, new3, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('负缩放 + scissor ok:', '-scale' in s and 'enableScissor' in s)
