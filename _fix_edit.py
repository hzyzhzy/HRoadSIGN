# -*- coding: utf-8 -*-
"""1) 背景回退到最初的 renderBackground  2) 世界牌子随自定义文字刷新  3) 支持编辑英文行"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) 背景回退
for p in [ROOT + r'\client\SignEditScreen.java', ROOT + r'\client\PosterSelectScreen.java']:
    s = io.open(p, encoding='utf-8').read()
    s = s.replace('        GuiBlur.apply(g, this.width, this.height);\n',
                  '        renderBackground(g);\n')
    io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
    print(p.split('\\')[-1], 'background reverted:', 'renderBackground(g)' in s)

# ---------------------------------------------------------------- 2) SIG 带上自定义文字
p = ROOT + r'\client\SignRenderer.java'
s = io.open(p, encoding='utf-8').read()
old = '''                + "|p" + be.getPosterIndex() + "|" + be.getPosterName();
        net.minecraft.core.BlockPos bp = be.getBlockPos();'''
new = '''                + "|p" + be.getPosterIndex() + "|" + be.getPosterName()
                + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode();
        net.minecraft.core.BlockPos bp = be.getBlockPos();'''
assert old in s, 'sig pattern missing'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SignRenderer sig ok')

# ---------------------------------------------------------------- 3) 英文行可编辑
p = ROOT + r'\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

old2 = '''        LABELS.put("top_name", "顶部主路名");'''
new2 = '''        LABELS.put("top_name", "顶部主路名（中文）");
        LABELS.put("top_name_en", "顶部路名（英文）");'''
assert old2 in s
s = s.replace(old2, new2, 1)

old3 = '''        LABELS.put("left_name", "左侧路名");
        LABELS.put("left_dist", "左侧距离");
        LABELS.put("right_name", "右侧路名");'''
new3 = '''        LABELS.put("left_name", "左侧路名（中文）");
        LABELS.put("left_name_en", "左侧路名（英文）");
        LABELS.put("left_dist", "左侧距离");
        LABELS.put("right_name", "右侧路名（中文）");
        LABELS.put("right_name_en", "右侧路名（英文）");'''
assert old3 in s
s = s.replace(old3, new3, 1)

# 英文槽位复用同一个矩形热区（画在同一块位置）
old4 = '''            LargeSignPainter.Slot sl = LargeSignPainter.SLOTS.get(en.getKey());
            if (sl == null) continue;
            int[] r = screenRect(sl, vp);
            int sx = r[0] - x, sy = r[1] - y, sw = r[2], sh = r[3];'''
new4 = '''            LargeSignPainter.Slot sl = slotOf(en.getKey());
            if (sl == null) continue;
            int[] r = screenRect(sl, vp);
            int sx = r[0] - x, sy = r[1] - y, sw = r[2], sh = r[3];'''
assert old4 in s
s = s.replace(old4, new4, 1)

old5 = '''            LargeSignPainter.Slot s = LargeSignPainter.SLOTS.get(en.getKey());
            if (s == null) continue;
            int[] r = screenRect(s, vp);
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                selected = en.getKey();'''
new5 = '''            LargeSignPainter.Slot s = slotOf(en.getKey());
            if (s == null) continue;
            int[] r = screenRect(s, vp);
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                selected = en.getKey();'''
assert old5 in s
s = s.replace(old5, new5, 1)

# 加 slotOf 帮助方法
old6 = '''    private int[] screenRect(LargeSignPainter.Slot s, double[] vp) {'''
new6 = '''    /** 英文槽位（xxx_en）复用中文槽位的矩形 */
    private static LargeSignPainter.Slot slotOf(String key) {
        String base = key.endsWith("_en") ? key.substring(0, key.length() - 3) : key;
        return LargeSignPainter.SLOTS.get(base);
    }

    private int[] screenRect(LargeSignPainter.Slot s, double[] vp) {'''
assert old6 in s
s = s.replace(old6, new6, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SignEditScreen en slots ok')

# ---------------------------------------------------------------- 4) Provider 支持 _en
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()
old7 = '''        for (LargeSignPainter.Text t : in) {
            used.add(t.slot);
            String over = ct.get(t.slot);
            out.add(over != null && !over.isEmpty()
                    ? new LargeSignPainter.Text(t.slot, over, t.en)
                    : t);
        }'''
new7 = '''        for (LargeSignPainter.Text t : in) {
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
assert old7 in s
s = s.replace(old7, new7, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('Provider en override ok')
