package com.hzy.lupai.client;

import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.block.RoadSignLayout;
import com.hzy.lupai.net.PosterNet;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * 道路标牌双槽编辑器：既有圆形/三角/八角标志，也支持任意宽高矩形与路牌编辑器自定义牌面。
 * 左侧实时预览直接调用世界渲染器，能看到遮挡避让后的真实高度、延长竖杆与扣件。
 */
public class RoadSignEditScreen extends Screen {
    private final BlockPos pos;
    private int slot;
    private EditBox widthBox, heightBox;
    private Button bTop, bBot, bIcon, bOn, bApply, bEditor, bFont, bClearPoster;
    private final Button[] bShapes = new Button[RoadSignBlockEntity.SHAPE_COUNT];
    private int pvX, pvY, pvW, pvH;
    private int panelX, panelY, panelW;
    private int sizeLabelY, hintY, layoutMsgY;
    private float tiltX, tiltY;
    private String hint = "选择形状与图案；矩形可输入任意宽高并打开路牌编辑器";
    private boolean hintError;

    public RoadSignEditScreen(BlockPos pos) {
        this(pos, 0);
    }

    public RoadSignEditScreen(BlockPos pos, int initialSlot) {
        super(Component.literal("道路标牌"));
        this.pos = pos;
        this.slot = initialSlot == 1 ? 1 : 0;
    }

    private RoadSignBlockEntity be() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getBlockEntity(pos) instanceof RoadSignBlockEntity b ? b : null;
    }

    private void send() {
        RoadSignBlockEntity b = be();
        if (b == null) return;
        PosterNet.CHANNEL.sendToServer(new PosterNet.RoadSignSet(pos,
                b.getShape(0), b.getShape(1), b.getIcon(0), b.getIcon(1), b.getColor(0), b.getColor(1),
                b.isEnabled(0), b.isEnabled(1), b.getRectW(0), b.getRectW(1), b.getRectH(0), b.getRectH(1),
                b.getPosterName(0), b.getPosterName(1)));
    }

    @Override
    protected void init() {
        int m = 14;
        pvX = m + 6; pvY = 36; pvW = Math.max(160, (int) (this.width * 0.56)); pvH = Math.max(120, this.height - pvY - m - 40);
        panelX = pvX + pvW + 14; panelW = Math.max(150, this.width - panelX - m - 6); panelY = 36;
        int bw = Math.max(64, (panelW - 6) / 2);
        int y = panelY + 34;
        bTop = addRenderableWidget(Button.builder(Component.literal("上槽位"), b -> { slot = 0; refreshLabels(); })
                .bounds(panelX, y, bw, 20).build());
        bBot = addRenderableWidget(Button.builder(Component.literal("下槽位"), b -> { slot = 1; refreshLabels(); })
                .bounds(panelX + bw + 6, y, bw, 20).build());
        y += 26;
        for (int i = 0; i < RoadSignBlockEntity.SHAPE_COUNT; i++) {
            final int s = i;
            int col = i % 2, row = i / 2;
            bShapes[i] = addRenderableWidget(Button.builder(Component.literal(RoadSignBlockEntity.SHAPE_NAMES[i]), b -> {
                RoadSignBlockEntity e = be();
                if (e == null) return;
                int old = e.getShape(slot);
                e.setShape(slot, s);
                if (s == RoadSignLayout.RECT_SHAPE) {
                    e.setIcon(slot, -1);
                    hint = "矩形牌面：输入宽高后点“应用尺寸”，或打开路牌编辑器";
                } else {
                    SignFlagLibrary.Entry cur = SignFlagLibrary.at(e.getIcon(slot));
                    if (old == RoadSignLayout.RECT_SHAPE || cur == null || cur.shape != s)
                        e.setIcon(slot, SignFlagLibrary.firstOfShape(s));
                }
                hintError = false;
                send();
                refreshLabels();
            }).bounds(panelX + col * (bw + 6), y + row * 23, bw, 20).build());
        }
        y += ((RoadSignBlockEntity.SHAPE_COUNT + 1) / 2) * 23 + 4;
        bIcon = addRenderableWidget(Button.builder(Component.literal("图案"), b -> openPatternPicker())
                .bounds(panelX, y, panelW, 20).build());
        y += 24;
        addRenderableWidget(Button.builder(Component.literal("清除图案"), b -> {
            RoadSignBlockEntity e = be();
            if (e == null) return;
            e.setIcon(slot, -1);
            send();
            refreshLabels();
        }).bounds(panelX, y, panelW, 20).build());
        y += 24;
        bOn = addRenderableWidget(Button.builder(Component.literal("显示"), b -> {
            RoadSignBlockEntity e = be();
            if (e == null) return;
            e.setEnabled(slot, !e.isEnabled(slot));
            send();
            refreshLabels();
        }).bounds(panelX, y, panelW, 20).build());
        y += 26;

        sizeLabelY = y;
        int boxY = y + 11;
        int boxW = Math.max(44, Math.min(64, (panelW - 84) / 2));
        widthBox = new EditBox(this.font, panelX, boxY, boxW, 18, Component.literal("宽（格）"));
        heightBox = new EditBox(this.font, panelX + boxW + 5, boxY, boxW, 18, Component.literal("高（格）"));
        widthBox.setMaxLength(8);
        heightBox.setMaxLength(8);
        addRenderableWidget(widthBox);
        addRenderableWidget(heightBox);
        int applyX = panelX + boxW * 2 + 10;
        bApply = addRenderableWidget(Button.builder(Component.literal("应用尺寸"), b -> applySize())
                .bounds(applyX, boxY - 1, Math.max(40, panelX + panelW - applyX), 20).build());
        y += 40;

        int fontWidth = Math.min(78, panelW / 3);
        bEditor = addRenderableWidget(Button.builder(Component.literal("使用路牌编辑器"), b -> openEditor(false))
                .bounds(panelX, y, panelW-fontWidth-5, 20).build());
        bFont = addRenderableWidget(Button.builder(Component.literal("选择字体"), b -> openEditor(true))
                .bounds(panelX+panelW-fontWidth, y, fontWidth, 20).build());
        y += 24;
        bClearPoster = addRenderableWidget(Button.builder(Component.literal("清除自定义牌面"), b -> {
            RoadSignBlockEntity e = be();
            if (e == null) return;
            e.setPosterName(slot, "");
            hint = "已清除自定义牌面；矩形恢复为空白底板";
            hintError = false;
            send();
            refreshLabels();
        }).bounds(panelX, y, panelW, 20).build());
        y += 24;
        hintY = y + 2;
        layoutMsgY = hintY + 14;

        addRenderableWidget(Button.builder(Component.literal("完成"), b -> onClose())
                .bounds(this.width / 2 - 44, this.height - 28, 88, 20).build());
        refreshLabels();
    }

    private void applySize() {
        RoadSignBlockEntity e = be();
        if (e == null) return;
        try {
            float w = Float.parseFloat(widthBox.getValue().trim().replace(',', '.'));
            float h = Float.parseFloat(heightBox.getValue().trim().replace(',', '.'));
            if (!Float.isFinite(w) || !Float.isFinite(h)
                    || w < RoadSignLayout.MIN_WIDTH || w > RoadSignLayout.MAX_WIDTH
                    || h < RoadSignLayout.MIN_HEIGHT || h > RoadSignLayout.MAX_HEIGHT) {
                hint = String.format(Locale.ROOT, "宽 %.1f–%.1f 格，高 %.1f–%.1f 格", RoadSignLayout.MIN_WIDTH,
                        RoadSignLayout.MAX_WIDTH, RoadSignLayout.MIN_HEIGHT, RoadSignLayout.MAX_HEIGHT);
                hintError = true;
                return;
            }
            e.setRectSize(slot, w, h);
            float actualAspect = e.getRectW(slot) / e.getRectH(slot);
            hint = String.format(Locale.ROOT, "矩形 %.2f × %.2f 格，宽高比 %.3f : 1", e.getRectW(slot), e.getRectH(slot), actualAspect);
            hintError = false;
            send();
            refreshLabels(true);
        } catch (NumberFormatException ex) {
            hint = "请输入格数，例如宽 1.6、高 0.9";
            hintError = true;
        }
    }

    private void openPatternPicker() {
        RoadSignBlockEntity e = be();
        if (e == null) return;
        if (e.getShape(slot) == RoadSignLayout.RECT_SHAPE) {
            Minecraft.getInstance().setScreen(new GantryIconPickerScreen(this, idx -> {
                RoadSignBlockEntity e2 = be();
                if (e2 == null) return;
                e2.setIcon(slot, idx);
                send();
            }, idx -> RoadSignTextures.allowedForShape(RoadSignLayout.RECT_SHAPE, idx)));
        } else {
            Minecraft.getInstance().setScreen(new SignFlagPickerScreen(this, e.getShape(slot), idx -> {
                RoadSignBlockEntity e2 = be();
                if (e2 == null) return;
                e2.setIcon(slot, idx);
                send();
            }));
        }
    }

    private void openEditor(boolean fonts) {
        RoadSignBlockEntity e = be();
        if (e == null) return;
        if (e.getShape(slot) != RoadSignLayout.RECT_SHAPE) {
            e.setShape(slot, RoadSignLayout.RECT_SHAPE);
            e.setIcon(slot, -1);
            send();
            refreshLabels();
        }
        float aspect = e.getRectW(slot) / e.getRectH(slot);
        String current = e.getPosterName(slot);
        final int editingSlot = slot;
        var editor = GantrySignEditorScreen.forRoadSign(pos, editingSlot, aspect, current, name -> {
            RoadSignBlockEntity b = be();
            if (b == null) return;
            b.setShape(editingSlot, RoadSignLayout.RECT_SHAPE);
            b.setPosterName(editingSlot, name);
            send();
        });
        Minecraft.getInstance().setScreen(fonts ? editor.fontPicker() : editor);
    }

    private void refreshLabels() {
        refreshLabels(false);
    }

    private void refreshLabels(boolean forceFields) {
        RoadSignBlockEntity e = be();
        if (e == null) return;
        if (bTop != null) bTop.setMessage(Component.literal((slot == 0 ? "▶ " : "") + "上槽位"));
        if (bBot != null) bBot.setMessage(Component.literal((slot == 1 ? "▶ " : "") + "下槽位"));
        boolean rect = e.getShape(slot) == RoadSignLayout.RECT_SHAPE;
        for (int i = 0; i < bShapes.length; i++) {
            if (bShapes[i] != null) bShapes[i].setMessage(Component.literal((e.getShape(slot) == i ? "▶ " : "") + RoadSignBlockEntity.SHAPE_NAMES[i]));
        }
        bFont.active = rect;
        if (bOn != null) bOn.setMessage(Component.literal("本槽显示：" + (e.isEnabled(slot) ? "开" : "关")));
        if (bIcon != null) {
            int ic = e.getIcon(slot);
            String nm;
            if (rect) {
                GantryIconLibrary.Icon gi = GantryIconLibrary.at(ic);
                nm = gi != null ? gi.label : "无（纯色矩形）";
            } else {
                nm = ic >= 0 && SignFlagLibrary.at(ic) != null ? SignFlagLibrary.label(ic) : "默认";
            }
            if (nm.length() > 14) nm = nm.substring(0, 13) + "…";
            bIcon.setMessage(Component.literal("图案：" + nm + " →"));
        }
        if (widthBox != null) {
            widthBox.setVisible(rect);
            widthBox.setEditable(rect);
            heightBox.setVisible(rect);
            heightBox.setEditable(rect);
            bApply.visible = rect;
            if (rect) {
                String w = String.format(Locale.ROOT, "%.2f", e.getRectW(slot));
                String h = String.format(Locale.ROOT, "%.2f", e.getRectH(slot));
                if (!w.equals(widthBox.getValue())) widthBox.setValue(w);
                if (!h.equals(heightBox.getValue())) heightBox.setValue(h);
            }
        }
        if (bEditor != null) {
            bEditor.setMessage(Component.literal(!e.getPosterName(slot).isEmpty() ? "路牌编辑器 · 重新编辑"
                    : "使用路牌编辑器 →"));
        }
        if (bClearPoster != null) bClearPoster.visible = rect && !e.getPosterName(slot).isEmpty();
    }

    private void renderPreview(GuiGraphics g, int mouseX, int mouseY) {
        RoadSignBlockEntity b = be();
        if (b == null) return;
        float tyTo = (float) ((mouseX - (pvX + pvW / 2.0)) / (pvW / 2.0)) * 0.42f;
        float txTo = (float) (-(mouseY - (pvY + pvH / 2.0)) / (pvH / 2.0)) * 0.28f;
        tiltY += (Math.max(-0.42f, Math.min(0.42f, tyTo)) - tiltY) * 0.22f;
        tiltX += (Math.max(-0.28f, Math.min(0.28f, txTo)) - tiltX) * 0.22f;
        RoadSignLayout.Layout layout = b.layout();
        float viewH = layout.dynamic ? Math.max(3.9f, layout.poleTop + 0.25f) : 3.6f;
        float centerY = layout.dynamic ? viewH / 2f : 1.75f;
        float scale = (float) (pvH * 0.86 / viewH);
        PoseStack pose = new PoseStack();
        pose.translate(pvX + pvW / 2.0, pvY + pvH / 2.0, 200.0);
        pose.scale(scale, -scale, scale);
        org.joml.Quaternionf rot = new org.joml.Quaternionf();
        rot.rotationY(tiltY);
        rot.mul(new org.joml.Quaternionf().rotationX(tiltX));
        pose.mulPose(rot);
        pose.translate(0f, -centerY, 0f);
        g.enableScissor(pvX, pvY, pvX + pvW, pvY + pvH);
        try {
            var buf = Minecraft.getInstance().renderBuffers().bufferSource();
            RoadSignRenderer.renderModel(pose, buf, 0xF000F0, b);
            buf.endBatch();
        } catch (Throwable ignored) {
        } finally {
            g.disableScissor();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xD8101012);
        g.drawString(this.font, "道路标牌", 14, 12, 0xFFFFFF);
        g.drawString(this.font, "扳手编辑 · 上下双槽独立 · 支持矩形与路牌编辑器", 14 + this.font.width("道路标牌") + 10, 16, LupaiUi.SUB);
        LupaiUi.rr(g, pvX - 8, pvY - 8, pvX + pvW + 8, pvY + pvH + 8, 12, LupaiUi.CARD);
        LupaiUi.rr(g, panelX - 8, panelY - 8, panelX + panelW + 8, panelY + pvH + 8, 12, LupaiUi.CARD);
        renderPreview(g, mouseX, mouseY);
        RoadSignBlockEntity e = be();
        g.drawString(this.font, "编辑：" + (slot == 0 ? "上槽位" : "下槽位"), panelX, panelY + 14, LupaiUi.TXT);
        if (e != null) {
            boolean rect = e.getShape(slot) == RoadSignLayout.RECT_SHAPE;
            if (rect) {
                g.drawString(this.font, "宽（格）", panelX, sizeLabelY, LupaiUi.SUB);
                g.drawString(this.font, "高（格）", panelX + widthBox.getWidth() + 5, sizeLabelY, LupaiUi.SUB);
            }
            g.drawString(this.font, hint, panelX, hintY, hintError ? 0xFFFF6B6B : LupaiUi.SUB);
            RoadSignLayout.Layout layout = e.layout();
            if (layout.moved()) {
                String msg = String.format(Locale.ROOT, "遮挡避让：上槽位已自动上移，底边 %.2f 格（≥3 格）", layout.top.bottom());
                g.drawString(this.font, msg, panelX, layoutMsgY, 0xFF7FE0B0);
            } else if (e.isEnabled(0) && e.isEnabled(1)) {
                g.drawString(this.font, "上下两槽无重叠，竖杆与扣件随牌面尺寸调整", panelX, layoutMsgY, LupaiUi.SUB);
            }
        }
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public void onClose() {
        CameraRig.leave();
        send();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
