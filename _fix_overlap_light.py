# -*- coding: utf-8 -*-
"""1) 模型盖住按钮：3D 用的是 renderBuffers 的 buffer、立即 endBatch，和 GUI 自己的批次顺序错乱。
      -> 画之前先 g.flush()，让已完成的面板绘制落到屏幕上，模型就不会压住按钮。
   2) 旋转时亮度变：pose.scale(s,-s,s) 是镜像，行列式 -1，法线朝里 -> 光照跟着翻。
      -> 改成纯旋转（scale 全正 + 绕 X 转 180），Y 还是翻转了，但法线是对的。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 调用处传 g
s = s.replace('            renderSmall3D(sbe, x, y, mouseX, mouseY);',
              '            renderSmall3D(g, sbe, x, y, mouseX, mouseY);', 1)

# 方法签名
s = s.replace('    private void renderSmall3D(SignBlockEntity sbe, int x, int y, int mouseX, int mouseY) {',
              '    private void renderSmall3D(GuiGraphics g, SignBlockEntity sbe, int x, int y,\n'
              '                               int mouseX, int mouseY) {', 1)

# 渲染前 flush
old_call = '''        try {
            var buf = mc.renderBuffers().bufferSource();'''
new_call = '''        try {
            // 关键：先把 GUI 已经提交的面板绘制刷出去，否则模型会盖住下面的按钮
            g.flush();
            var buf = mc.renderBuffers().bufferSource();'''
assert old_call in s
s = s.replace(old_call, new_call, 1)

# 缩放改成纯旋转
old = '''        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH / 2.0, 200.0);
        pose.scale(scale, -scale, scale);'''
new = '''        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH / 2.0, 200.0);
        // ⚠ 不能用 scale(s, -s, s)：那是镜像（行列式 -1），法线会朝里，
        //    一转起来光照就翻，肉眼看到的就是"亮度一直在变"。
        //    改成纯旋转（绕 X 转 180°），Y 照样翻转，法线却是对的。
        pose.scale(scale, scale, scale);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(180f));'''
assert old in s, 'scale block'
s = s.replace(old, new, 1)

# 旋转 180 后 Y 轴方向反了，居中偏移取反
s = s.replace('        pose.translate(0f, -1.1f, 0f);',
              '        pose.translate(0f, 1.1f, 0f);', 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('flush + 纯旋转 ok:', 'g.flush()' in s and 'XP.rotationDegrees(180f)' in s)
