# -*- coding: utf-8 -*-
"""小牌 3D 预览：按模型包围盒自动铺满、居中；预览区改成竖版；翻面/推近统一走同一套平滑。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 1) 预览区：小牌用竖版
old = '''        int maxW = (int) (this.width * 0.72);
        previewW = maxW;
        previewH = (int) (maxW * canvasH() / canvasW());
        if (pvY() + previewH > this.height - 60) {
            previewH = this.height - 60 - pvY();
            previewW = (int) (previewH * canvasW() / canvasH());
        }'''
new = '''        int maxW = (int) (this.width * 0.72);
        previewW = maxW;
        if (isSmall()) {
            // 小牌是竖的（2.7 高 × 1.8 宽），预览区也给竖版，别用正方形浪费屏幕
            previewH = (int) (maxW * 1.35);
        } else {
            previewH = (int) (maxW * canvasH() / canvasW());
        }
        if (pvY() + previewH > this.height - 60) {
            previewH = this.height - 60 - pvY();
            previewW = isSmall()
                    ? (int) (previewH / 1.35)
                    : (int) (previewH * canvasW() / canvasH());
        }'''
assert old in s, 'preview size'
s = s.replace(old, new, 1)

# 2) 3D：按包围盒铺满 + 居中（小牌模型：x ±0.9、y -0.5~2.7 → 中心 (0,1.1)、高 3.2）
old2 = '''        Minecraft mc = Minecraft.getInstance();
        float scale = (float) (previewH / 13.0) * smallZoom;

        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH * 0.58, 200.0);
        pose.scale(scale, -scale, scale);'''
new2 = '''        Minecraft mc = Minecraft.getInstance();
        // 小牌模型包围盒：宽 1.8、高 3.2（含底座）、深 0.4 —— 按高度铺满 85% 的预览区
        float scale = (float) (previewH * 0.85 / 3.2) * smallZoom;

        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x + previewW / 2.0, y + previewH / 2.0, 200.0);
        pose.scale(scale, -scale, scale);'''
assert old2 in s, 'scale block'
s = s.replace(old2, new2, 1)

# 3) 居中：模型中心 (0, 1.1, 0) 挪到原点
old3 = '''        // 模型原点在方块中心：把「牌面 + 立柱」的视觉中心挪到原点
        pose.translate(3.2f, -5.4f, 0f);'''
new3 = '''        // 小牌模型原点在底部中心：把包围盒中心 (0, 1.1, 0) 挪到原点
        pose.translate(0f, -1.1f, 0f);'''
assert old3 in s, 'center block'
s = s.replace(old3, new3, 1)

# 4) 切面时也重置缩放目标（确保从当前值平滑推近，不会卡在 1.0）
old4 = '''                                smallZoomTo = 1.3f;
                                smallYawTo = smallSide == 0 ? 0f : 180f;'''
new4 = '''                                smallZoomTo = 1.25f;
                                smallYawTo = smallSide == 0 ? 0f : 180f;'''
assert old4 in s
s = s.replace(old4, new4, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('小牌 3D 布局修正 ok:', '3.2' in s and '-1.1f' in s)
