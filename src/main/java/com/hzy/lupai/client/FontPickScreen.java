package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 字体选择界面：列出这台电脑上装的所有字体，可搜索、可滚动。
 * <p>
 * 选中后回调 {@code onPick}，由调用方写进方块实体并发包 —— 这样字体名会跟着方块实体
 * 同步给服务端和其他玩家，而不是只在本机生效。
 * <p>
 * 系统字体动辄几百个，所以：搜索框实时过滤、滚轮翻行、并且用
 * {@link FontLibrary#warmUp()} 在打开编辑器时就后台预热，不会等字体列表。
 */
public class FontPickScreen extends Screen {

    private static final int ROW_H = 13;
    private static final int VISIBLE = 15;
    private static final int PANEL_W = 300;
    /** 列表区相对面板顶部的偏移（标题 + 搜索框占掉的高度） */
    private static final int LIST_TOP = 46;
    /** 面板总高 = 列表 + 下面两行状态文字 + 按钮行 */
    private static final int PANEL_H = LIST_TOP + VISIBLE * ROW_H + 60;

    private final Screen parent;
    private final String current;
    private final Consumer<String> onPick;

    private EditBox search;
    private String query = "";
    private final List<String> shown = new ArrayList<>();
    /** 选中的字体名（存名字而不是下标，避免过滤后下标错位） */
    private String selectedName;
    private int scroll;

    public FontPickScreen(Screen parent, String current, Consumer<String> onPick) {
        super(Component.literal("选择字体"));
        this.parent = parent;
        this.current = current;
        this.onPick = onPick;
        this.selectedName = (current == null || current.isBlank())
                ? FontLibrary.BUILTIN : current;
    }

    private int left() {
        return (this.width - PANEL_W) / 2;
    }

    private int top() {
        return (this.height - PANEL_H) / 2;
    }

    @Override
    protected void init() {
        FontLibrary.warmUp();
        int l = left();
        int t = top();

        this.search = new EditBox(this.font, l + 8, t + 26, PANEL_W - 16, 16,
                Component.literal("搜索字体"));
        this.search.setMaxLength(64);
        this.search.setResponder(s -> {
            this.query = s == null ? "" : s.trim();
            rebuild();
        });
        this.addRenderableWidget(this.search);

        int by = t + LIST_TOP + VISIBLE * ROW_H + 28;
        this.addRenderableWidget(Button.builder(Component.literal("确定"), b -> confirm())
                .bounds(l + 8, by, 80, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(l + PANEL_W - 88, by, 80, 20).build());

        rebuild();
    }

    private void rebuild() {
        shown.clear();
        String q = query.toLowerCase(Locale.ROOT);
        for (String f : FontLibrary.families()) {
            if (q.isEmpty() || f.toLowerCase(Locale.ROOT).contains(q)) shown.add(f);
        }
        int max = Math.max(0, shown.size() - VISIBLE);
        scroll = Math.max(0, Math.min(scroll, max));
    }

    private void confirm() {
        String pick = selectedName == null ? FontLibrary.BUILTIN : selectedName;
        onPick.accept(pick);
        onClose();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    private int indexAt(double mx, double my) {
        int l = left() + 8;
        int t = top() + 46;
        if (mx < l || mx >= l + PANEL_W - 16) return -1;
        if (my < t || my >= t + VISIBLE * ROW_H) return -1;
        int row = (int) ((my - t) / ROW_H);
        int idx = scroll + row;
        return idx >= 0 && idx < shown.size() ? idx : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int idx = indexAt(mx, my);
        if (idx >= 0) {
            selectedName = shown.get(idx);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int max = Math.max(0, shown.size() - VISIBLE);
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(delta)));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 257 || key == 335) {
            confirm();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partial);

        int l = left();
        int t = top();
        int h = PANEL_H;

        g.fillGradient(l - 8, t - 8, l + PANEL_W + 8, t + h + 8, 0x44000000, 0x88000000);
        g.fill(l - 6, t - 6, l + PANEL_W + 6, t + h + 6, 0xE0101014);
        g.fill(l - 6, t - 6, l + PANEL_W + 6, t - 5, 0x66FFFFFF);

        g.drawString(this.font, "§f选择牌面字体", l + 8, t + 8, 0xFFFFFF);

        if (!FontLibrary.ready()) {
            g.drawString(this.font, "§7正在读取系统字体…", l + 8, t + 50, 0xAAAAAA);
            return;
        }

        int listY = t + 46;
        for (int i = 0; i < VISIBLE && i + scroll < shown.size(); i++) {
            int idx = scroll + i;
            String name = shown.get(idx);
            int y = listY + i * ROW_H;
            boolean isSel = name.equals(selectedName);
            boolean hover = mouseX >= l + 8 && mouseX < l + PANEL_W - 8
                    && mouseY >= y && mouseY < y + ROW_H;
            if (isSel) {
                g.fill(l + 8, y, l + PANEL_W - 8, y + ROW_H - 1, 0xFF3A5FA8);
            } else if (hover) {
                g.fill(l + 8, y, l + PANEL_W - 8, y + ROW_H - 1, 0x33FFFFFF);
            }
            // 本机没有的字体标出来：别的玩家选的字体，自己没装就是这样
            boolean avail = FontLibrary.exists(name);
            g.drawString(this.font, (avail ? "§f" : "§8") + name, l + 11, y + 3,
                    avail ? 0xFFFFFF : 0x808080);
            if (isSel) {
                g.drawString(this.font, "§e●", l + PANEL_W - 20, y + 3, 0xFFFF00);
            }
        }

        g.drawString(this.font, "§7共 " + shown.size() + " 个（滚轮翻页）",
                l + 8, listY + VISIBLE * ROW_H + 4, 0x909090);
        String sel = selectedName == null ? FontLibrary.BUILTIN : selectedName;
        boolean ok = FontLibrary.exists(sel);
        g.drawString(this.font, ok ? "§a当前：" + sel : "§c当前：" + sel + "（本机没有，会回退内置）",
                l + 8, listY + VISIBLE * ROW_H + 18, ok ? 0x66FF66 : 0xFF6666);
    }
}
