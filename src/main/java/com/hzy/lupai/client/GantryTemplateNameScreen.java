package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** 保存模板前的取名字对话框（Apple 风格自绘）。 */
public class GantryTemplateNameScreen extends Screen {
    private final Screen parent;
    private final String defaultName;
    private final Consumer<String> onSave;
    private EditBox box;
    private int cx, cy;

    public GantryTemplateNameScreen(Screen parent, String defaultName, Consumer<String> onSave) {
        super(Component.literal("保存模板"));
        this.parent = parent;
        this.defaultName = defaultName == null ? "" : defaultName;
        this.onSave = onSave;
    }

    @Override
    protected void init() {
        cx = this.width / 2;
        cy = this.height / 2;
        box = new EditBox(this.font, cx - 110, cy - 8, 220, 20, Component.literal("模板名称"));
        box.setMaxLength(48);
        box.setValue(defaultName);
        box.setBordered(true);
        addRenderableWidget(box);
        box.setFocused(true);
    }

    private boolean hit(double mx, double my, int x, int y, int w, int h) { return LupaiUi.hit(mx, my, x, y, w, h); }
    private int bw = 72, bh = 22, by;

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xE0101012);
        LupaiUi.rr(g, cx - 140, cy - 50, cx + 140, cy + 50, 12, LupaiUi.CARD);
        g.drawCenteredString(this.font, "§f保存模板", cx, cy - 40, 0xFFFFFF);
        g.drawCenteredString(this.font, "§7输入模板名称（存到 templates 根目录）", cx, cy - 22, 0xFFFFFF);
        super.render(g, mouseX, mouseY, partial);
        by = cy + 24;
        boolean hs = hit(mouseX, mouseY, cx - bw - 6, by, bw, bh), hc = hit(mouseX, mouseY, cx + 6, by, bw, bh);
        LupaiUi.pillBg(g, cx - bw - 6, by, bw, bh, hs, true, true, false);
        LupaiUi.pillBg(g, cx + 6, by, bw, bh, hc, false, true, false);
        g.drawCenteredString(this.font, "保存", cx - bw / 2 - 6, by + 7, 0xFFFFFFFF);
        g.drawCenteredString(this.font, "取消", cx + bw / 2 + 6, by + 7, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (by == 0) by = cy + 24;
        if (hit(mx, my, cx - bw - 6, by, bw, bh)) {
            String name = box == null ? "" : box.getValue().trim();
            if (!name.isEmpty()) { if (onSave != null) onSave.accept(name); Minecraft.getInstance().setScreen(parent); }
            return true;
        }
        if (hit(mx, my, cx + 6, by, bw, bh)) { Minecraft.getInstance().setScreen(parent); return true; }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
