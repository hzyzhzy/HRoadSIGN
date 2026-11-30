# -*- coding: utf-8 -*-
"""编辑时输入框要预填「这块牌此刻显示的文字」（自定义优先，否则按服务端存的内容算），
   这样点开一个槽位就能直接改，不用从空白开始重打。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 1) 加 currentText()
anchor = '''    private void applyInput() {'''
add = '''    /**
     * 某个槽位「此刻牌面上显示的文字」：自定义过就是自定义的，否则按服务端存的版面算出来。
     * 编辑时用它预填输入框，点开就能直接改。
     */
    private String currentText(String slot) {
        SignBlockEntity sbe = be();
        if (sbe == null) return "";
        String custom = sbe.getCustomText().get(slot);
        if (custom != null && !custom.isEmpty()) return custom;

        if (slot.startsWith("small_")) {
            double x = sbe.getBlockPos().getX() + 0.5;
            double z = sbe.getBlockPos().getZ() + 0.5;
            var sm = com.hzy.lupai.data.SignContent.smallAt(x, z, sbe.getFacing());
            return "small_front".equals(slot) ? sm.cn : sm.cnBack;
        }

        var panel = com.hzy.lupai.data.SignContent.decode(sbe.getLayoutJson());
        if (panel == null) return "";
        int dirIdx = Math.floorMod(sbe.getFacing() + 2, 4);
        switch (slot) {
            case "north":
                return com.hzy.lupai.data.SignContent.DIR_CN[dirIdx] + " "
                        + com.hzy.lupai.data.SignContent.DIR_EN[dirIdx];
            case "top_name":
                return panel.ahead.isEmpty() ? panel.cross : panel.ahead.get(0).name;
            case "top_dist":
                return panel.ahead.isEmpty() ? ""
                        : "(" + SignDataProvider.roundDist(panel.ahead.get(0).dist) + "m)";
            case "cross":
                return panel.cross;
            case "left_name":
                return panel.left.isEmpty() ? "" : panel.left.get(0).name;
            case "left_dist":
                return panel.left.isEmpty() ? ""
                        : "(" + SignDataProvider.roundDist(panel.left.get(0).dist) + "m)";
            case "right_name":
                return panel.right.isEmpty() ? "" : panel.right.get(0).name;
            case "right_dist":
                return panel.right.isEmpty() ? ""
                        : "(" + SignDataProvider.roundDist(panel.right.get(0).dist) + "m)";
            case "bottom": {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= 2 && i < panel.ahead.size(); i++) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(panel.ahead.get(i).name).append(' ')
                            .append(SignDataProvider.roundDist(panel.ahead.get(i).dist)).append('m');
                }
                return sb.toString();
            }
            default:
                return "";
        }
    }

    private void applyInput() {'''
assert anchor in s
s = s.replace(anchor, add, 1)

# 2) 点槽位时预填
old2 = '''                    SignBlockEntity sbe = be();
                    String cur = sbe != null ? sbe.getCustomText().get(selected) : null;
                    input.setValue(cur == null ? "" : cur);
                    setFocused(input);
                    return true;'''
new2 = '''                    input.setValue(currentText(selected));
                    setFocused(input);
                    return true;'''
assert old2 in s, 'slot click prefill'
s = s.replace(old2, new2, 1)

# 3) 小牌切面时预填
old3 = '''                                SignBlockEntity s2 = be();
                                String cur = s2 == null ? null : s2.getCustomText()
                                        .get(smallSide == 0 ? "small_front" : "small_back");
                                if (input != null) input.setValue(cur == null ? "" : cur);'''
new3 = '''                                if (input != null) {
                                    input.setValue(currentText(smallSide == 0 ? "small_front" : "small_back"));
                                }'''
assert old3 in s, 'small side prefill'
s = s.replace(old3, new3, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('输入框预填 ok:', 'currentText' in s)
