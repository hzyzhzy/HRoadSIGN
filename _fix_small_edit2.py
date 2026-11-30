# -*- coding: utf-8 -*-
"""小牌：不再画大牌的 9 个槽位框，改成「正面 / 背面」两档，用一个切换按钮。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 字段
old = '''    private EditBox input;
    private Button modeButton;'''
new = '''    private EditBox input;
    private Button modeButton;
    /** 小牌当前编辑哪一面：0 = 正面（朝 facing），1 = 背面 */
    private int smallSide = 0;'''
assert old in s
s = s.replace(old, new, 1)

# init：小牌加切换按钮
old2 = '''        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())
                .bounds(pvX() + previewW - 80, barY, 80, 20).build());'''
new2 = '''        if (isSmall()) {
            addRenderableWidget(Button.builder(
                            Component.literal(smallSide == 0 ? "编辑：正面" : "编辑：背面"),
                            b -> {
                                smallSide = 1 - smallSide;
                                SignBlockEntity s2 = be();
                                String cur = s2 == null ? null
                                        : s2.getCustomText().get(smallSide == 0 ? "small_front" : "small_back");
                                if (input != null) input.setValue(cur == null ? "" : cur);
                                rebuildWidgets();
                            })
                    .bounds(pvX() + previewW - 170, barY, 86, 20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("应用"), b -> applyInput())
                .bounds(pvX() + previewW - 80, barY, 80, 20).build());'''
assert old2 in s
s = s.replace(old2, new2, 1)

# render：小牌跳过槽位循环
old3 = '''        for (Map.Entry<String, String> en : LABELS.entrySet()) {
            LargeSignPainter.Slot sl = slotOf(en.getKey());
            if (sl == null) continue;
            int[] r = screenRect(sl, vp);
            int sx = r[0] - x, sy = r[1] - y, sw = r[2], sh = r[3];'''
new3 = '''        for (Map.Entry<String, String> en : LABELS.entrySet()) {
            if (isSmall()) break;      // 小牌没有大牌那套槽位，别乱画框
            LargeSignPainter.Slot sl = slotOf(en.getKey());
            if (sl == null) continue;
            int[] r = screenRect(sl, vp);
            int sx = r[0] - x, sy = r[1] - y, sw = r[2], sh = r[3];'''
assert old3 in s
s = s.replace(old3, new3, 1)

# hover 选择也跳过
old4 = '''        if (inPv) {
            for (Map.Entry<String, String> en : LABELS.entrySet()) {'''
new4 = '''        if (inPv && !isSmall()) {
            for (Map.Entry<String, String> en : LABELS.entrySet()) {'''
assert old4 in s
s = s.replace(old4, new4, 1)

# applyInput：小牌写 small_front / small_back
old5 = '''    private void applyInput() {
        if (selected == null) {
            say("先点一下牌面上的文字框，再输入");
            return;
        }
        send(selected, input.getValue(), true);
        uploadedFor = Integer.MIN_VALUE;
        say("已应用：" + LABELS.get(selected));
    }'''
new5 = '''    private void applyInput() {
        if (isSmall()) {
            String slot = smallSide == 0 ? "small_front" : "small_back";
            send(slot, input.getValue(), true);
            uploadedFor = Integer.MIN_VALUE;
            say("已应用：" + (smallSide == 0 ? "正面路名" : "背面路名"));
            return;
        }
        if (selected == null) {
            say("先点一下牌面上的文字框，再输入");
            return;
        }
        send(selected, input.getValue(), true);
        uploadedFor = Integer.MIN_VALUE;
        say("已应用：" + LABELS.get(selected));
    }'''
assert old5 in s
s = s.replace(old5, new5, 1)

# 选中提示：小牌显示当前面
old6 = '''        String tip = selected == null ? "点牌面上的文字框选中槽位"
                : "已选中：" + LABELS.get(selected) + "   （点空白处取消）";'''
new6 = '''        String tip;
        if (isSmall()) {
            tip = "小牌：先切「正面 / 背面」，再在下面输入（可写 中文|English）";
        } else {
            tip = selected == null ? "点牌面上的文字框选中槽位"
                    : "已选中：" + LABELS.get(selected) + "   （点空白处取消）";
        }'''
assert old6 in s
s = s.replace(old6, new6, 1)

# 点击：小牌不处理槽位
old7 = '''        boolean inPreview = ux >= pvX() && ux < pvX() + previewW
                && uy >= pvY() && uy < pvY() + previewH;
        if (inPreview) {'''
new7 = '''        boolean inPreview = ux >= pvX() && ux < pvX() + previewW
                && uy >= pvY() && uy < pvY() + previewH;
        if (inPreview && !isSmall()) {'''
assert old7 in s
s = s.replace(old7, new7, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('小牌编辑模式 ok')
