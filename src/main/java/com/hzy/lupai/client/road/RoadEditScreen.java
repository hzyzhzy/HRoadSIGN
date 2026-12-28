package com.hzy.lupai.client.road;

import com.hzy.lupai.road.RoadData.Segment;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import com.hzy.lupai.road.RoadNet;
import com.hzy.lupai.road.RoadReplaceMode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.util.List;

/** 路段参数使用本地草稿，切换目标或关闭前不会改变服务器数据。 */
final class RoadEditScreen extends Screen {
    private final BlockPos node, hit;
    private final List<Segment> roads;
    private final Snapshot snapshot;
    private int index, template, left, top, w, sent;
    private EditBox bank, radius, grade;
    private Button save, target, choose, replaceButton;
    private RoadReplaceMode replace = RoadReplaceMode.ALL;
    private String error = "";

    RoadEditScreen(BlockPos node, List<Segment> roads, Snapshot snapshot, BlockPos hit) {
        super(Component.literal("道路参数"));
        this.node = node;
        this.hit = hit.immutable();
        this.roads = roads;
        this.snapshot = snapshot;
    }

    private Segment road() { return roads.get(index); }
    private boolean atStart() { return node.equals(road().a()); }
    private String name() { return template == 0 ? "" : snapshot.templates().get(template - 1).name(); }
    private static String decimal(double v) { return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString(); }

    @Override protected void init() {
        w = Math.min(286, width - 12);
        left = width - w - 6;
        top = (height - 236) / 2;
        int x = left + 99, field = w - 111;
        target = addRenderableWidget(Button.builder(Component.empty(), b -> {
            index = (index + 1) % roads.size();
            load();
        }).bounds(left + 12, top + 28, w - 24, 20).build());
        choose = addRenderableWidget(Button.builder(Component.empty(), b -> {
            minecraft.setScreen(new RoadTemplateBrowserScreen(this, snapshot, picked -> {
                template = 0;
                for (int i = 0; i < snapshot.templates().size(); i++) {
                    if (snapshot.templates().get(i).name().equals(picked)) {
                        template = i + 1;
                        break;
                    }
                }
                label();
            }));
        }).bounds(x, top + 55, field, 20).build());
        boolean initial = bank == null;
        bank = input(bank, x, 81, field, "外侧超高（度）");
        radius = input(radius, x, 106, field, "纵曲线半径（格）");
        grade = input(grade, x, 131, field, "当前节点坡度（百分比）");
        replaceButton = addRenderableWidget(Button.builder(Component.empty(), b -> {
            replace = replace.next();
            label();
        }).bounds(x, top + 155, field, 20).build());
        int half = (w - 30) / 2;
        addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(left + 12, top + 205, half, 20).build());
        save = addRenderableWidget(Button.builder(Component.literal("保存"), b -> submit())
                .bounds(left + 18 + half, top + 205, half, 20).build());
        if (initial) load(); else label();
        enable();
    }
    private EditBox input(EditBox old, int x, int y, int size, String text) {
        EditBox box = new EditBox(font, x + 1, top + y + 1, size - 2, 18, Component.literal(text));
        box.setMaxLength(12);
        if (old != null) box.setValue(old.getValue());
        box.setResponder(s -> error = "");
        return addRenderableWidget(box);
    }
    private void load() {
        Segment s = road();
        template = 0;
        for (int i = 0; i < snapshot.templates().size(); i++)
            if (snapshot.templates().get(i).name().equals(s.template())) template = i + 1;
        bank.setValue(decimal(s.bank()));
        radius.setValue(decimal(s.radius()));
        grade.setValue(decimal(atStart() ? s.gradeA() : s.gradeB()));
        replace = s.replace();
        error = "";
        label();
    }
    private void label() {
        String prefix = roads.size() == 1 ? (atStart() ? "编辑起点 " : "编辑终点 ") + node.toShortString() + " → " : "换段 " + (index + 1) + "/" + roads.size() + "   通往 ";
        target.setMessage(Component.literal(font.plainSubstrByWidth(prefix + RoadDraft.other(road(), node).toShortString(), w - 34)));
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
        } catch (NumberFormatException invalid) { return Double.NaN; }
    }
    private String issue() {
        if (RoadClient.data.version() != snapshot.version()) return "道路数据已更新，请关闭后重新选择";
        if (!Double.isFinite(number(bank, -360, 360))) return "外侧超高应为 −360 到 360 度";
        if (!Double.isFinite(number(radius, 0, 10000))) return "半径应为 0 到 10000 格，0 表示自动";
        if (!Double.isFinite(number(grade, -360, 360))) return "节点坡度应为 −360% 到 360%";
        return "";
    }
    Segment preview() {
        Segment s = road();
        if (!issue().isEmpty()) return s;
        double g = number(grade, -360, 360);
        return new Segment(s.a(), s.b(), s.dirA(), s.dirB(), name(), number(bank, -360, 360),
                number(radius, 0, 10000), atStart() ? g : s.gradeA(), atStart() ? s.gradeB() : g,
                s.singleCells(),s.reserved(),s.rail(),replace,s.projectedDeck(),s.gridAligned());
    }
    Segment original() { return road(); }
    private void enable() {
        target.active = sent == 0 && roads.size() > 1;
        choose.active = sent == 0 && !snapshot.templates().isEmpty();
        bank.setEditable(sent == 0);
        radius.setEditable(sent == 0);
        grade.setEditable(sent == 0);
        replaceButton.active = sent == 0;
        save.active = sent == 0 && issue().isEmpty();
    }
    private void submit() {
        if (sent != 0 || !issue().isEmpty()) return;
        Segment s = preview();
        sent = 160;
        enable();
        RoadNet.edit(node, RoadDraft.other(s, node), name(), s.bank(), s.radius(),
                atStart() ? s.gradeA() : s.gradeB(), snapshot.version(), hit, replace);
    }
    void saved() { if (sent != 0) onClose(); }
    void failed(String reason) { sent = 0; error = reason; enable(); }
    @Override public void tick() {
        if (!RoadClient.held(minecraft)) { onClose(); return; }
        if (sent > 0 && --sent == 0) { failed("保存超时，请重新核对"); RoadNet.request(); }
        bank.tick(); radius.tick(); grade.tick();
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && getFocused() instanceof EditBox) {
            submit(); return true;
        }
        return super.keyPressed(key, scan, mods);
    }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(left, top, left + w, top + 236, 0xF0131B22);
        g.renderOutline(left, top, w, 236, 0xFF56717B);
        g.drawString(font, title, left + 12, top + 10, 0xFFFFFF);
        String dir = "本节点方向 " + (atStart() ? road().dirA() : road().dirB()) * 15 + "°";
        g.drawString(font, dir, left + w - 12 - font.width(dir), top + 10, 0xFFCC75);
        g.drawString(font, "道路模板", left + 12, top + 61, 0xE2EDF2);
        g.drawString(font, "外侧超高  °", left + 12, top + 87, 0xE2EDF2);
        g.drawString(font, "纵曲线半径  格", left + 12, top + 112, 0xE2EDF2);
        g.drawString(font, "本节点坡度  %", left + 12, top + 137, 0xE2EDF2);
        g.drawString(font, "区域替换", left + 12, top + 161, 0xE2EDF2);
        String problem = issue();
        save.active = sent == 0 && problem.isEmpty();
        String hint = sent > 0 ? "正在保存…" : !problem.isEmpty() ? problem : error;
        boolean normal = hint.isEmpty();
        if (normal) hint = snapshot.templates().isEmpty() ? "还没有模板，可先用工具框选并按回车保存" : "半径 0 为自动，坡度沿本节点方向计算";
        g.drawString(font, font.plainSubstrByWidth(hint, w - 24), left + 12, top + 182,
                normal || sent > 0 ? 0xA4E6E3 : 0xFFAD90);
        super.render(g, mx, my, partial);
    }
}
