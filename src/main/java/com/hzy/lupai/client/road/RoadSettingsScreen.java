package com.hzy.lupai.client.road;

import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import com.hzy.lupai.road.RoadReplaceMode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;

/** 工具连线的默认参数；只改客户端配置，取消或切走工具不提交。 */
final class RoadSettingsScreen extends Screen {
    private static final int PANEL_HEIGHT = 236;
    private final Snapshot snapshot;
    private int template, left, top, w;
    private EditBox bank, radius, gradeA, gradeB;
    private Button choose, save, replaceButton;
    private RoadReplaceMode replace = RoadReplaceMode.ALL;

    RoadSettingsScreen(Snapshot snapshot) {
        super(Component.literal("道路建设设置"));
        this.snapshot = snapshot;
    }

    private String name() {
        return template == 0 ? "" : snapshot.templates().get(template - 1).name();
    }

    private static String decimal(double value) {
        return Double.isFinite(value) ? BigDecimal.valueOf(value).stripTrailingZeros().toPlainString() : "0";
    }

    @Override
    protected void init() {
        w = Math.min(286, width - 12);
        left = width - w - 6;
        top = (height - PANEL_HEIGHT) / 2;
        int x = left + 99, field = w - 111;
        boolean initial = bank == null;
        choose = addRenderableWidget(Button.builder(Component.empty(), b ->
                minecraft.setScreen(new RoadTemplateBrowserScreen(this, snapshot, picked -> {
                    template = 0;
                    for (int i = 0; i < snapshot.templates().size(); i++)
                        if (snapshot.templates().get(i).name().equals(picked)) {
                            template = i + 1;
                            break;
                        }
                    label();
                }, name()))
        ).bounds(x, top + 28, field, 20).build());
        bank = input(bank, x, top + 53, field, "外侧超高（度）");
        radius = input(radius, x, top + 78, field, "纵曲线半径（格）");
        gradeA = input(gradeA, x, top + 103, field, "起点坡度（%）");
        gradeB = input(gradeB, x, top + 128, field, "终点坡度（%）");
        replaceButton = addRenderableWidget(Button.builder(Component.empty(), b -> {
            replace = replace.next();
            label();
        }).bounds(x, top + 153, field, 20).build());
        int half = (w - 30) / 2;
        addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(left + 12, top + 205, half, 20).build());
        save = addRenderableWidget(Button.builder(Component.literal("保存"), b -> submit())
                .bounds(left + 18 + half, top + 205, half, 20).build());
        if (initial) load(); else label();
        refresh();
    }

    private EditBox input(EditBox old, int x, int y, int size, String narration) {
        EditBox box = new EditBox(font, x + 1, y + 1, size - 2, 18, Component.literal(narration));
        box.setMaxLength(12);
        if (old != null) box.setValue(old.getValue());
        box.setResponder(s -> refresh());
        return addRenderableWidget(box);
    }

    private void load() {
        template = 0;
        String selected = RoadClient.selected;
        for (int i = 0; i < snapshot.templates().size(); i++)
            if (snapshot.templates().get(i).name().equals(selected)) {
                template = i + 1;
                break;
            }
        bank.setValue(decimal(RoadClient.toolBank));
        radius.setValue(decimal(RoadClient.toolRadius));
        gradeA.setValue(decimal(RoadClient.toolGradeA));
        gradeB.setValue(decimal(RoadClient.toolGradeB));
        replace = RoadClient.toolReplace;
    }

    private void label() {
        String caption = "仅显示走向";
        if (template > 0) {
            Template t = snapshot.templates().get(template - 1);
            caption = t.name() + "  " + t.width() + "×" + t.height() + "×" + t.length()
                    + "  朝" + RoadClient.directionName(t.forward());
        }
        choose.setMessage(Component.literal(font.plainSubstrByWidth(caption, w - 122)));
        if (replaceButton != null) replaceButton.setMessage(Component.literal(replace.label));
    }

    private static double number(EditBox box, double min, double max) {
        try {
            double value = Double.parseDouble(box.getValue().trim());
            return Double.isFinite(value) && value >= min && value <= max ? value : Double.NaN;
        } catch (NumberFormatException invalid) {
            return Double.NaN;
        }
    }

    private String issue() {
        if (!Double.isFinite(number(bank, -360, 360))) return "外侧超高应为 −360 到 360 度";
        if (!Double.isFinite(number(radius, 0, 10000))) return "纵曲线半径应为 0 到 10000 格";
        if (!Double.isFinite(number(gradeA, -360, 360))) return "起点坡度应为 −360% 到 360%";
        if (!Double.isFinite(number(gradeB, -360, 360))) return "终点坡度应为 −360% 到 360%";
        return "";
    }

    private String hint() {
        if (getFocused() == bank) return "外侧超高范围 0 到 15 度，0 为不设超高";
        if (getFocused() == radius) return "纵曲线半径 0 到 10000 格，0 表示自动";
        if (getFocused() == gradeA) return "起点坡度范围 −30% 到 30%，沿走向上坡为正";
        if (getFocused() == gradeB) return "终点坡度范围 −30% 到 30%，沿走向上坡为正";
        return "仅影响之后连接的默认值，回车保存";
    }

    private void refresh() {
        if (save != null) save.active = issue().isEmpty();
    }

    private void submit() {
        if (!issue().isEmpty()) return;
        RoadClient.saveToolSettings(name(), number(bank, -360, 360), number(radius, 0, 10000),
                number(gradeA, -360, 360), number(gradeB, -360, 360), replace);
        onClose();
    }

    @Override
    public void tick() {
        if (!RoadClient.held(minecraft)) {
            onClose();
            return;
        }
        bank.tick();
        radius.tick();
        gradeA.tick();
        gradeB.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(left, top, left + w, top + PANEL_HEIGHT, 0xF0131B22);
        g.renderOutline(left, top, w, PANEL_HEIGHT, 0xFF56717B);
        g.drawString(font, title, left + 12, top + 10, 0xFFFFFF);
        String scope = "连线默认值";
        g.drawString(font, scope, left + w - 12 - font.width(scope), top + 10, 0xFFCC75);
        g.drawString(font, "道路模板", left + 12, top + 34, 0xE2EDF2);
        g.drawString(font, "外侧超高  °", left + 12, top + 59, 0xE2EDF2);
        g.drawString(font, "纵曲线半径  格", left + 12, top + 84, 0xE2EDF2);
        g.drawString(font, "起点坡度  %", left + 12, top + 109, 0xE2EDF2);
        g.drawString(font, "终点坡度  %", left + 12, top + 134, 0xE2EDF2);
        g.drawString(font, "区域替换", left + 12, top + 159, 0xE2EDF2);
        String problem = issue();
        save.active = problem.isEmpty();
        String status = problem.isEmpty() ? hint() : problem;
        g.drawString(font, font.plainSubstrByWidth(status, w - 24), left + 12, top + 180,
                problem.isEmpty() ? 0xA4E6E3 : 0xFFAD90);
        super.render(g, mouseX, mouseY, partialTick);
    }
}
