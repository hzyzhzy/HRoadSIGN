package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** 牌面编辑器的「读取模板」列表（Apple 风格自绘列表 + 胶囊翻页按钮）。 */
public class GantryTemplatePickerScreen extends Screen {

    private static final int PER = 8;
    private final Screen parent;
    private final Path dir;
    private final Consumer<Path> onPick;
    private final List<Path> files = new ArrayList<>();
    private int page = 0;

    private final class Btn {
        int x, y, w, h; String label; Runnable act; boolean primary;
        Btn(int x, int y, int w, int h, String label, Runnable act) { this.x = x; this.y = y; this.w = w; this.h = h; this.label = label; this.act = act; }
    }
    private final List<Btn> btns = new ArrayList<>();
    private int rowX, rowY, rowW, rowH;

    public GantryTemplatePickerScreen(Screen parent, Path dir, Consumer<Path> onPick) {
        super(Component.literal("读取模板"));
        this.parent = parent;
        this.dir = dir;
        this.onPick = onPick;
    }

    private int pages() { return Math.max(1, (files.size() + PER - 1) / PER); }

    @Override
    protected void init() {
        btns.clear();
        files.clear();
        try (var st = Files.list(dir)) {
            st.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().endsWith(".lupai.txt"))
                    .sorted(Comparator.comparingLong((Path p) -> {
                        try { return Files.getLastModifiedTime(p).toMillis(); } catch (Throwable t) { return 0L; }
                    }).reversed())
                    .forEach(files::add);
        } catch (Throwable ignored) {
        }
        rowW = Math.min(this.width - 40, 360);
        rowX = (this.width - rowW) / 2;
        rowY = 40;
        rowH = 22;
        int cx = this.width / 2, by = this.height - 28;
        btns.add(new Btn(cx - 122, by, 56, 20, "上一页", () -> page = Math.max(0, page - 1)));
        btns.add(new Btn(cx + 66, by, 56, 20, "下一页", () -> page = Math.min(pages() - 1, page + 1)));
        btns.add(new Btn(cx - 60, by, 120, 20, "返回编辑器", () -> Minecraft.getInstance().setScreen(parent)));
        btns.get(2).primary = true;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xF2141416);
        g.drawString(this.font, "读取模板", 14, 11, 0xFFFFFF);
        g.drawString(this.font, "共 " + files.size() + " 个 · 第 " + (page + 1) + "/" + pages() + " 页 · 点击载入", 14 + this.font.width("读取模板") + 10, 14, LupaiUi.SUB);
        if (files.isEmpty()) {
            g.drawCenteredString(this.font, "§7还没有保存过模板（在编辑器顶栏点「存模板」）", this.width / 2, this.height / 2, 0xFFFFFF);
        }
        int base = page * PER;
        for (int k = 0; k < PER && base + k < files.size(); k++) {
            int idx = base + k;
            int y = rowY + k * (rowH + 4);
            boolean hover = LupaiUi.hit(mouseX, mouseY, rowX, y, rowW, rowH);
            LupaiUi.rr(g, rowX, y, rowX + rowW, y + rowH, rowH / 2, hover ? LupaiUi.ELEV_HOVER : LupaiUi.CARD);
            if (hover) LupaiUi.outline(g, rowX, y, rowX + rowW, y + rowH, rowH / 2, LupaiUi.BLUE);
            String nm = files.get(idx).getFileName().toString();
            g.drawString(this.font, nm, rowX + 12, y + (rowH - 8) / 2, 0xFFFFFFFF);
        }
        for (Btn b : btns) {
            boolean hov = LupaiUi.hit(mouseX, mouseY, b.x, b.y, b.w, b.h);
            LupaiUi.pillBg(g, b.x, b.y, b.w, b.h, hov, b.primary, true, false);
            int tw = this.font.width(b.label);
            g.drawString(this.font, b.label, b.x + (b.w - tw) / 2, b.y + (b.h - 8) / 2, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (Btn b : btns) {
            if (LupaiUi.hit(mx, my, b.x, b.y, b.w, b.h)) { b.act.run(); return true; }
        }
        int base = page * PER;
        for (int k = 0; k < PER && base + k < files.size(); k++) {
            int y = rowY + k * (rowH + 4);
            if (LupaiUi.hit(mx, my, rowX, y, rowW, rowH)) {
                if (onPick != null) onPick.accept(files.get(base + k));
                Minecraft.getInstance().setScreen(parent);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
