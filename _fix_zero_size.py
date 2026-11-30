# -*- coding: utf-8 -*-
"""真因（用户观察到的规律直接指向它）：
   自动获取时没有数据的槽位（left_name / right_name 这类），texts 里本来就不生成它；
   用户手动输入后走的是 applyCustomText 的「补槽位」分支，那里把 en 设成了 null，
   于是 paint() 走「单行」分支，用 s.sizePt 当字号 —— 而这些 name 槽位的 sizePt 是 0
   （它们只有 cnPt/enPt 两个字号），字号 0 画出来就是空白。

   两处都修：
   1) 补槽位时给 name 类槽位补上英文（走正常的两行排版，用 cnPt）
   2) paint() 的单行分支在 sizePt == 0 时回退到 cnPt，避免字号 0
"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) 补槽位时给 name 类补 en
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

old = '''        for (java.util.Map.Entry<String, String> e : ct.entrySet()) {
            if (used.contains(e.getKey()) || e.getValue() == null || e.getValue().isEmpty()) continue;
            out.add(new LargeSignPainter.Text(e.getKey(), e.getValue(), null));
        }'''
new = '''        for (java.util.Map.Entry<String, String> e : ct.entrySet()) {
            if (used.contains(e.getKey()) || e.getValue() == null || e.getValue().isEmpty()) continue;
            // ⚠ name 类槽位的排版字号在 cnPt 上（sizePt 是 0），必须给它一个非 null 的 en
            //    才会走 drawBlock；否则会掉进 paint() 的单行分支、用 0 号字画成空白。
            String key = e.getKey();
            String val = e.getValue();
            boolean nameSlot = key.endsWith("_name");
            String en = nameSlot ? com.hzy.lupai.data.SignContent.en(val) : null;
            out.add(new LargeSignPainter.Text(key, val, en));
        }'''
assert old in s, 'patch slot'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('补槽位补 en ok')

# ---------------------------------------------------------------- 2) 单行分支字号兜底
p = ROOT + r'\render\LargeSignPainter.java'
s = io.open(p, encoding='utf-8').read()

old2 = '''                // 单行（距离 / 中央标签）—— 超宽压窄字形，左对齐的不动左边界
                double size = s.sizePt * PT;'''
new2 = '''                // 单行（距离 / 中央标签）—— 超宽压窄字形，左对齐的不动左边界
                // ⚠ sizePt 为 0 的双行槽位（*_name）在 en 为空时会掉到这里，字号不能取 0，
                //    否则画出来是空白（用户看到的就是"这个槽位什么都显示不出来"）。
                double size = (s.sizePt > 0 ? s.sizePt : s.cnPt) * PT;'''
assert old2 in s, 'single line'
s = s.replace(old2, new2, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('单行字号兜底 ok')
