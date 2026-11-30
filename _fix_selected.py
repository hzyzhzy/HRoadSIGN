# -*- coding: utf-8 -*-
"""子代理定位的大牌失效根因：
   mouseClicked 把「在预览区点到没有槽位覆盖的空白」当成取消选中 -> selected=null
   -> 点「应用」时 applyInput 直接 return，一个包都不发。
修复：
   1) 空白分支不再清 selected（只取消输入焦点），取消选中改 ESC/右键
   2) 没命中槽位时兜底选最近的，避免点偏一点就完全没反应
   3) applyInput 用 lastSelected 回退，别丢用户已经打好的字
   4) untransform 的反解公式和 render 的倾斜矩阵对不上，改成正确反解
"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 1) lastSelected 字段
old = '''    private String selected = null;'''
new = '''    private String selected = null;
    /** 最近一次真正选中的槽位：点空白/换焦点之后仍然记得，避免「应用」变成空操作 */
    private String lastSelected = null;'''
assert old in s
s = s.replace(old, new, 1)

# 2) 选中时同时记 lastSelected（大牌两处：槽位命中）
old2 = '''                    selected = en.getKey();
                    flyTo(s.L + s.W / 2.0, s.T + s.H / 2.0, ZOOM_MAX);'''
new2 = '''                    selected = en.getKey();
                    lastSelected = selected;
                    flyTo(s.L + s.W / 2.0, s.T + s.H / 2.0, ZOOM_MAX);'''
assert old2 in s, 'slot hit'
s = s.replace(old2, new2, 1)

# 3) 空白分支：不清 selected，兜底选最近的槽位
old3 = '''            // 预览区里的空白：取消选中并拉回全牌面
            release();
            setFocused(null);
            return true;'''
new3 = '''            // 点到没有槽位覆盖的空白：不能清掉选中 —— 之前就是这里把 selected 弄成 null，
            // 用户点完槽位再在牌面上点一下查看，接着点「应用」就什么都不会发生了。
            // 兜底选一个最近的槽位，点偏一点也有反应。
            String nearest = null;
            double best = Double.MAX_VALUE;
            for (Map.Entry<String, String> en : LABELS.entrySet()) {
                LargeSignPainter.Slot sl = slotOf(en.getKey());
                if (sl == null) continue;
                int[] r = screenRect(sl, vp);
                double dx = ux - (r[0] + r[2] / 2.0);
                double dy = uy - (r[1] + r[3] / 2.0);
                double d = dx * dx + dy * dy;
                if (d < best) {
                    best = d;
                    nearest = en.getKey();
                }
            }
            if (nearest != null) {
                selected = nearest;
                lastSelected = nearest;
                input.setValue(currentText(nearest));
                setFocused(input);
            } else {
                setFocused(null);
            }
            return true;'''
assert old3 in s, 'blank branch'
s = s.replace(old3, new3, 1)

# 4) applyInput 用 lastSelected 回退
old4 = '''    private void applyInput() {
        if (isSmall()) {'''
new4 = '''    private void applyInput() {
        if (!isSmall() && selected == null) selected = lastSelected;
        if (isSmall()) {'''
assert old4 in s, 'applyInput head'
s = s.replace(old4, new4, 1)

# 5) untransform 正确反解（render 里 x'=cos(ry)*dx+sin(rx)sin(ry)*dy, y'=cos(rx)*dy）
old5 = '''        double dx = xp / cosY;
        double cosX = Math.cos(rx);
        if (Math.abs(cosX) < 1e-4) cosX = 1e-4;
        double dy = (yp - Math.sin(rx) * Math.sin(ry) * dx) / cosX;
        return new double[]{ox + dx, oy + dy};'''
new5 = '''        double cosX = Math.cos(rx);
        if (Math.abs(cosX) < 1e-4) cosX = 1e-4;
        // 倾斜矩阵是 x' = cos(ry)·dx + sin(rx)sin(ry)·dy、y' = cos(rx)·dy
        // 反解必须先解 dy 再解 dx（之前把 dx 先算了，倾斜时命中框最多偏 9px）
        double dy = yp / cosX;
        double dx = (xp - Math.sin(rx) * Math.sin(ry) * dy) / cosY;
        return new double[]{ox + dx, oy + dy};'''
assert old5 in s, 'untransform'
s = s.replace(old5, new5, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('大牌选中/兜底/反解 ok:', 'lastSelected' in s and 'nearest' in s)
