# -*- coding: utf-8 -*-
"""1) 输入「中文|English」没被拆分：xxx_en 的旧值把拆分结果又盖回去了
   2) 小牌预览正反面反了：smallYaw=0 时模型转到背面去了"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) | 拆分优先
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

old = '''            int bar = cn.indexOf('|');
            if (bar >= 0) {
                // 有竖线：后面那截就是英文行
                en = cn.substring(bar + 1).trim();
                cn = cn.substring(0, bar).trim();
            } else if (hasChinese(cn)) {
                // 没有竖线但输入了中文：英文行要按新的中文重新转写，
                // 否则中文变了英文还是旧路名，看起来就像「只改了一半」。
                en = com.hzy.lupai.data.SignContent.en(cn);
            }
            if (overEn != null && !overEn.isEmpty()) en = overEn;'''
new = '''            int bar = cn.indexOf('|');
            if (bar >= 0) {
                // 有竖线：后面那截就是英文行（用户显式写的，优先级最高）
                en = cn.substring(bar + 1).trim();
                cn = cn.substring(0, bar).trim();
            } else if (hasChinese(cn)) {
                // 没有竖线但输入了中文：英文行按新中文重新转写
                en = com.hzy.lupai.data.SignContent.en(cn);
                // ⚠ 只有「没写竖线」时旧的 xxx_en 才允许兜底；
                //    否则用户写了 中文|English 会被旧值盖回去，显示成原文。
                if (overEn != null && !overEn.isEmpty()) en = overEn;
            }'''
assert old in s, 'split priority'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('| 拆分优先 ok')

# ---------------------------------------------------------------- 2) 小牌正反面
p = ROOT + r'\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

old2 = '''    private float smallZoom = 1f, smallZoomTo = 1f;
    private float smallYaw, smallYawTo;'''
new2 = '''    private float smallZoom = 1f, smallZoomTo = 1f;
    /** 180° = 看正面（渲染时是 180 + smallYaw，所以这个值要反过来配） */
    private float smallYaw = 180f, smallYawTo = 180f;'''
assert old2 in s, 'yaw field'
s = s.replace(old2, new2, 1)

old3 = '''                                smallYawTo = smallSide == 0 ? 0f : 180f;'''
new3 = '''                                // 渲染时角度是 180 + smallYaw：正面要 180（合起来 360=0），
                                // 背面要 0（合起来 180）。原来写反了，正反面正好颠倒。
                                smallYawTo = smallSide == 0 ? 180f : 0f;'''
assert old3 in s, 'yaw target'
s = s.replace(old3, new3, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('小牌正反面 ok')
