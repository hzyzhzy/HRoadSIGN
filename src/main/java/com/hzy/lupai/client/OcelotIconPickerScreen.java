package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** 道路标牌图案选择器：只显示与当前形状对应的 Ocelotsign 预制标志（圆/三角/倒三角/八角）。 */
public class OcelotIconPickerScreen extends Screen {
    private static final int COLS = 9, ROWS = 6, PER = COLS * ROWS;
    private final Screen parent;
    private final int shape;
    private final IntConsumer onPick;
    private final List<Integer> list = new ArrayList<>();
    private int page = 0, gridX, gridY, cell, hovered = -1;

    private final class Btn {
        int x, y, w, h; String label; Runnable act; boolean primary;
        Btn(int x, int y, int w, int h, String label, Runnable act) { this.x = x; this.y = y; this.w = w; this.h = h; this.label = label; this.act = act; }
    }
    private final List<Btn> btns = new ArrayList<>();

    public OcelotIconPickerScreen(Screen parent, int shape, IntConsumer onPick) {
        super(Component.literal("标志图案"));
        this.parent = parent;
        this.shape = shape;
        this.onPick = onPick;
    }

    private int pages() { return Math.max(1, (list.size() + PER - 1) / PER); }

    @Override
    protected void init() {
        list.clear();
        OcelotSignLibrary.ensure();
        for (int i = 0; i < OcelotSignLibrary.size(); i++) {
            OcelotSignLibrary.Entry e = OcelotSignLibrary.at(i);
            if (e != null && e.shape == shape) list.add(i);
        }
        btns.clear();
        cell = Math.max(30, Math.min(46, (this.width - 36) / COLS));
        gridX = (this.width - COLS * cell) / 2;
        gridY = 38;
        int cx = this.width / 2, by = this.height - 30;
        btns.add(new Btn(cx - 138, by, 52, 20, "上一页", () -> page = Math.max(0, page - 1)));
        btns.add(new Btn(cx + 86, by, 52, 20, "下一页", () -> page = Math.min(pages() - 1, page + 1)));
        Btn back = new Btn(cx - 80, by, 100, 20, "返回编辑器", () -> Minecraft.getInstance().setScreen(parent));
        back.primary = true;
        btns.add(back);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xF2141416);
        hovered = -1;
        String title = "图标库 · " + (shape >= 0 && shape < com.hzy.lupai.block.RoadSignBlockEntity.SHAPE_NAMES.length
                ? com.hzy.lupai.block.RoadSignBlockEntity.SHAPE_NAMES[shape] : "");
        g.drawString(this.font, title, 14, 11, 0xFFFFFF);
        g.drawString(this.font, "共 " + list.size() + " 个 · 第 " + (page + 1) + " / " + pages() + " 页 · 点击选用", 14 + this.font.width(title) + 10, 14, LupaiUi.SUB);
        int base = page * PER;
        for (int k = 0; k < PER && base + k < list.size(); k++) {
            int gi = list.get(base + k);
            int col = k % COLS, row = k / COLS;
            int x = gridX + col * cell, y = gridY + row * cell, s = cell - 4;
            boolean hover = mouseX >= x && mouseX < x + s && mouseY >= y && mouseY < y + s;
            if (hover) hovered = gi;
            LupaiUi.rr(g, x, y, x + s, y + s, 7, hover ? LupaiUi.ELEV_HOVER : LupaiUi.CARD);
            if (hover) LupaiUi.outline(g, x, y, x + s, y + s, 7, LupaiUi.BLUE);
            OcelotSignLibrary.Entry e = OcelotSignLibrary.at(gi);
            ResourceLocation rl = OcelotSignLibrary.thumb(gi);
            if (rl != null && e != null) {
                float sc = Math.min((s - 8f) / Math.max(1, e.w), (s - 8f) / Math.max(1, e.h));
                int dw = Math.max(1, Math.round(e.w * sc)), dh = Math.max(1, Math.round(e.h * sc));
                g.blit(rl, x + (s - dw) / 2, y + (s - dh) / 2, dw, dh, 0f, 0f, e.w, e.h, e.w, e.h);
            }
        }
        String tip = hovered >= 0 ? OcelotSignLibrary.label(hovered) : "把鼠标移到图案上看名称";
        g.drawCenteredString(this.font, "§f" + tip, this.width / 2, this.height - 46, 0xFFFFFF);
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
        for (int k = 0; k < PER && base + k < list.size(); k++) {
            int col = k % COLS, row = k / COLS;
            int x = gridX + col * cell, y = gridY + row * cell, s = cell - 4;
            if (LupaiUi.hit(mx, my, x, y, s, s)) {
                if (onPick != null) onPick.accept(list.get(base + k));
                Minecraft.getInstance().setScreen(parent);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
