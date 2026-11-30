# -*- coding: utf-8 -*-
"""取消"中文槽位/英文槽位"的二分：一个位置一个框，随便输；想单独指定英文行就用 中文|English。"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) 界面：去掉 _en 槽位
p = ROOT + r'\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

s = s.replace('''        LABELS.put("top_name", "顶部主路名（中文）");
        LABELS.put("top_name_en", "顶部路名（英文）");''',
              '''        LABELS.put("top_name", "顶部主路名");''', 1)

s = s.replace('''        LABELS.put("left_name", "左侧路名（中文）");
        LABELS.put("left_name_en", "左侧路名（英文）");
        LABELS.put("left_dist", "左侧距离");
        LABELS.put("right_name", "右侧路名（中文）");
        LABELS.put("right_name_en", "右侧路名（英文）");''',
              '''        LABELS.put("left_name", "左侧路名");
        LABELS.put("left_dist", "左侧距离");
        LABELS.put("right_name", "右侧路名");''', 1)

# 输入框提示改成"随便输"
s = s.replace('input.setHint(Component.literal("点牌面文字框 → 在这里输入 → 回车生效"));',
              'input.setHint(Component.literal("点牌面文字框 → 随便输（中英都行）→ 回车生效"));', 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('LABELS 合并:', '_en' not in s.split('LABELS.put("bottom"')[0])

# ---------------------------------------------------------------- 2) Provider：支持 中文|English
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

old = '''        for (LargeSignPainter.Text t : in) {
            used.add(t.slot);
            String overCn = ct.get(t.slot);
            String overEn = ct.get(t.slot + "_en");
            boolean hasCn = overCn != null && !overCn.isEmpty();
            boolean hasEn = overEn != null && !overEn.isEmpty();
            if (!hasCn && !hasEn) {
                out.add(t);
            } else {
                out.add(new LargeSignPainter.Text(t.slot,
                        hasCn ? overCn : t.cn,
                        hasEn ? overEn : t.en));
            }
        }'''
new = '''        for (LargeSignPainter.Text t : in) {
            used.add(t.slot);
            String over = ct.get(t.slot);
            String overEn = ct.get(t.slot + "_en");    // 兼容旧数据
            if ((over == null || over.isEmpty()) && (overEn == null || overEn.isEmpty())) {
                out.add(t);
                continue;
            }
            // 输入框不限制语言：整串原样当中文行；
            // 想单独指定英文行就写成「中文|English」（竖线分隔，两个都能随便写）。
            String cn = (over == null || over.isEmpty()) ? t.cn : over;
            String en = t.en;
            int bar = cn.indexOf('|');
            if (bar >= 0) {
                en = cn.substring(bar + 1).trim();
                cn = cn.substring(0, bar).trim();
            }
            if (overEn != null && !overEn.isEmpty()) en = overEn;
            out.add(new LargeSignPainter.Text(t.slot, cn, en));
        }'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('Provider 单框 + 竖线分隔 ok')
