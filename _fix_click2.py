# -*- coding: utf-8 -*-
"""修两件事：放大后点下面按钮会误触槽位；没选中槽位就点应用毫无反应（看起来像"没保存"）。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignEditScreen.java'
s = io.open(p, encoding='utf-8').read()

# 1) 鼠标点击：先限制在预览区内，槽位矩形再外扩 3px 容错
old = '''    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        double[] mapped = untransform(mx, my);
        mx = mapped[0];
        my = mapped[1];
        double[] vp = viewport();
        for (Map.Entry<String, String> en : LABELS.entrySet()) {
            LargeSignPainter.Slot s = slotOf(en.getKey());
            if (s == null) continue;
            int[] r = screenRect(s, vp);
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                selected = en.getKey();
                // 镜头非线性放大 2 倍并聚焦到槽位中心
                flyTo(s.L + s.W / 2.0, s.T + s.H / 2.0, ZOOM_MAX);
                SignBlockEntity sbe = be();
                String cur = sbe != null ? sbe.getCustomText().get(selected) : null;
                input.setValue(cur == null ? "" : cur);
                setFocused(input);
                return true;
            }
        }
        // 点空白：取消选中并拉回全牌面
        if (mx >= pvX() && mx < pvX() + previewW && my >= pvY() && my < pvY() + previewH) {
            release();
            setFocused(null);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }'''
new = '''    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        double[] mapped = untransform(mx, my);
        double ux = mapped[0], uy = mapped[1];

        // ⚠ 只有落在预览区里才去判槽位 —— 否则放大后槽位的屏幕矩形会伸到
        // 下面的按钮条上，点「应用 / 关闭」会被槽位先吃掉（实测就是这么误触的）。
        boolean inPreview = ux >= pvX() && ux < pvX() + previewW
                && uy >= pvY() && uy < pvY() + previewH;
        if (inPreview) {
            double[] vp = viewport();
            for (Map.Entry<String, String> en : LABELS.entrySet()) {
                LargeSignPainter.Slot s = slotOf(en.getKey());
                if (s == null) continue;
                int[] r = screenRect(s, vp);
                // 外扩 3px 容错，免得差一点点就选不中
                if (ux >= r[0] - 3 && ux < r[0] + r[2] + 3
                        && uy >= r[1] - 3 && uy < r[1] + r[3] + 3) {
                    selected = en.getKey();
                    flyTo(s.L + s.W / 2.0, s.T + s.H / 2.0, ZOOM_MAX);
                    SignBlockEntity sbe = be();
                    String cur = sbe != null ? sbe.getCustomText().get(selected) : null;
                    input.setValue(cur == null ? "" : cur);
                    setFocused(input);
                    return true;
                }
            }
            // 预览区里的空白：取消选中并拉回全牌面
            release();
            setFocused(null);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }'''
assert old in s
s = s.replace(old, new, 1)

# 2) 应用时若没选中槽位 → 在界面上提示，别再静默失败
old2 = '''    private void applyInput() {
        if (selected == null) return;
        send(selected, input.getValue(), true);
        uploadedFor = Integer.MIN_VALUE;
    }'''
new2 = '''    /** 提示文字（几秒后自动消失），用来解释"为什么没反应" */
    private String flash = "";
    private long flashUntil = 0;

    private void say(String msg) {
        flash = msg;
        flashUntil = System.currentTimeMillis() + 2500;
    }

    private void applyInput() {
        if (selected == null) {
            say("先点一下牌面上的文字框，再输入");
            return;
        }
        send(selected, input.getValue(), true);
        uploadedFor = Integer.MIN_VALUE;
        say("已应用：" + LABELS.get(selected));
    }'''
assert old2 in s
s = s.replace(old2, new2, 1)

# 3) 渲染提示
old3 = '''        String tip = selected == null ? "点牌面上的文字框选中槽位"
                : "已选中：" + LABELS.get(selected) + "   （点空白处取消）";'''
new3 = '''        if (flashUntil > System.currentTimeMillis() && !flash.isEmpty()) {
            int w = this.font.width(flash);
            g.fill(x - 12, barTop + 26, x + previewW + 12, barTop + 42, 0xB0102030);
            g.drawString(this.font, flash, x + (previewW - w) / 2, barTop + 30, 0x9EFF9E);
        }

        String tip = selected == null ? "点牌面上的文字框选中槽位"
                : "已选中：" + LABELS.get(selected) + "   （点空白处取消）";'''
assert old3 in s
s = s.replace(old3, new3, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SignEditScreen click/apply fixed')
