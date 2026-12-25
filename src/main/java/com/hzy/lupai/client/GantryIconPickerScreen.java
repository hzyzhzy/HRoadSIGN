package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 图标选择器（只在点击「＋ 图标」时打开；选中后添加为新元素）。支持导入本地图标到 config/lupai/custom_icons。 */
public class GantryIconPickerScreen extends Screen {

    private static final int COLS = 9, ROWS = 6, PER = COLS * ROWS;
    private final Screen parent;
    private final java.util.function.IntConsumer onPick;
    /** 可选过滤（null=全部图标可选），如道路标牌的「按形状只显示对应标志」 */
    private final java.util.function.IntPredicate filter;
    private int page = 0;
    private int pickColor = 0;
    private int gridX, gridY, cell;
    private int hoverIdx = -1;

    private final class Btn {
        int x, y, w, h; Supplier<String> label; Runnable act; boolean primary;
        Btn(int x, int y, int w, int h, Supplier<String> label, Runnable act) { this.x = x; this.y = y; this.w = w; this.h = h; this.label = label; this.act = act; }
    }
    private final List<Btn> btns = new ArrayList<>();

    public GantryIconPickerScreen(Screen parent, java.util.function.IntConsumer onPick) {
        this(parent, onPick, null);
    }

    public GantryIconPickerScreen(Screen parent, java.util.function.IntConsumer onPick, java.util.function.IntPredicate filter) {
        super(Component.literal("图标库"));
        this.parent = parent;
        this.onPick = onPick;
        this.filter = filter;
    }

    private int pages() { return Math.max(1, (GantryIconLibrary.visibleSize() + PER - 1) / PER); }

    @Override
    protected void init() {
        btns.clear();
        cell = Math.max(30, Math.min(46, (this.width - 36) / COLS));
        gridX = (this.width - COLS * cell) / 2;
        gridY = 38;
        int cx = this.width / 2, by = this.height - 30;
        btns.add(new Btn(cx - 192, by, 52, 20, () -> "上一页", () -> page = Math.max(0, page - 1)));
        btns.add(new Btn(cx - 136, by, 52, 20, () -> "下一页", () -> page = Math.min(pages() - 1, page + 1)));
        btns.add(new Btn(cx - 80, by, 100, 20, () -> "返回编辑器", () -> Minecraft.getInstance().setScreen(parent)));
        btns.get(2).primary = true;
        btns.add(new Btn(cx + 24, by, 86, 20,
                () -> "颜色：" + GantryIconLibrary.COLOR_NAMES[pickColor],
                () -> pickColor = (pickColor + 1) % GantryIconLibrary.COLOR_NAMES.length));
        btns.add(new Btn(cx + 114, by, 76, 20, () -> "导入图标…", this::openImport));
    }

    private void openImport() {
        Minecraft.getInstance().setScreen(new PosterSelectScreen(net.minecraft.core.BlockPos.ZERO, this, name -> {
            try {
                if (name == null || name.isEmpty() || name.startsWith("http")) return;
                java.nio.file.Path src = com.hzy.lupai.poster.PosterLibrary.dir().resolve(name);
                java.nio.file.Path dir = GantryIconLibrary.customDir();
                java.nio.file.Files.createDirectories(dir);
                java.nio.file.Files.copy(src, dir.resolve(name), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                GantryIconLibrary.reloadCustom();
            } catch (Throwable t) {
                com.hzy.lupai.Lupai.LOG.warn("[lupai] 导入图标失败: {}", t.toString());
            }
            // pick() 之后 PosterSelectScreen 会 onClose()→setScreen(null)，所以下一 tick 再回到选择器
            Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreen(new GantryIconPickerScreen(parent, onPick)));
        }));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xF2141416);
        int n = GantryIconLibrary.visibleSize();
        hoverIdx = -1;
        g.drawString(this.font, "图标库", 14, 11, 0xFFFFFF);
        g.drawString(this.font, "共 " + n + " 个基础图标 · 第 " + (page + 1) + " / " + pages() + " 页 · 颜色单独选择，点击选用后添加", 14 + this.font.width("图标库") + 10, 14, LupaiUi.SUB);
        int base = page * PER;
        for (int k = 0; k < PER; k++) {
            int idx = GantryIconLibrary.visibleAt(base + k);
            if (idx < 0) break;
            int col = k % COLS, row = k / COLS;
            int x = gridX + col * cell, y = gridY + row * cell;
            int s = cell - 4;
            if (filter != null && !filter.test(idx)) {
                LupaiUi.rr(g, x, y, x + s, y + s, 7, 0xFF1B1B1E);
                continue;
            }
            boolean hover = mouseX >= x && mouseX < x + s && mouseY >= y && mouseY < y + s;
            if (hover) hoverIdx = idx;
            LupaiUi.rr(g, x, y, x + s, y + s, 7, hover ? LupaiUi.ELEV_HOVER : LupaiUi.CARD);
            if (hover) LupaiUi.outline(g, x, y, x + s, y + s, 7, LupaiUi.BLUE);
            GantryIconLibrary.Icon ic = GantryIconLibrary.at(idx);
            if (ic == null) continue;
            if (GantryIconLibrary.isCustom(idx)) {
                // 自定义图标：用文字显示名字前两字（绘制时用真实图）
                String lab = ic.label;
                g.drawCenteredString(this.font, "§f" + (lab.length() > 2 ? lab.substring(0, 2) : lab), x + s / 2, y + s / 2 - 4, 0xFFFFFF);
            } else {
                float sc = Math.min((s - 10f) / Math.max(1, ic.w), (s - 10f) / Math.max(1, ic.h));
                int dw = Math.max(1, Math.round(ic.w * sc)), dh = Math.max(1, Math.round(ic.h * sc));
                int drawColor = GantryIconLibrary.isRecolorable(idx) ? pickColor : 0;
                g.blit(GantryIconLibrary.rl(idx, drawColor), x + (s - dw) / 2, y + (s - dh) / 2, dw, dh, 0f, 0f, ic.w, ic.h, ic.w, ic.h);
            }
        }
        String tip = hoverIdx >= 0 ? GantryIconLibrary.label(hoverIdx) : "把鼠标移到图标上看名称";
        g.drawCenteredString(this.font, "§f" + tip, this.width / 2, this.height - 46, 0xFFFFFF);
        for (Btn b : btns) {
            boolean hov = LupaiUi.hit(mouseX, mouseY, b.x, b.y, b.w, b.h);
            LupaiUi.pillBg(g, b.x, b.y, b.w, b.h, hov, b.primary, true, false);
            String lab = b.label.get();
            int tw = this.font.width(lab);
            g.drawString(this.font, lab, b.x + (b.w - tw) / 2, b.y + (b.h - 8) / 2, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (Btn b : btns) {
            if (LupaiUi.hit(mx, my, b.x, b.y, b.w, b.h)) { b.act.run(); return true; }
        }
        int n = GantryIconLibrary.visibleSize();
        int base = page * PER;
        for (int k = 0; k < PER; k++) {
            int idx = GantryIconLibrary.visibleAt(base + k);
            if (idx < 0) break;
            if (filter != null && !filter.test(idx)) continue;
            int col = k % COLS, row = k / COLS;
            int x = gridX + col * cell, y = gridY + row * cell, s = cell - 4;
            if (LupaiUi.hit(mx, my, x, y, s, s)) {
                GantryIconLibrary.rememberChosenColor(GantryIconLibrary.isRecolorable(idx) ? pickColor : 0);
                if (onPick != null) onPick.accept(idx);
                Minecraft.getInstance().setScreen(parent);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
