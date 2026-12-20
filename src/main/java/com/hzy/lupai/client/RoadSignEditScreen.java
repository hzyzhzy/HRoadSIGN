package com.hzy.lupai.client;

import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.net.PosterNet;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * 道路标牌方块的路牌扳手编辑界面（参考小路牌界面的实时 3D 预览）：
 * 单面、没有正反面切换；上下两个槽位（槽 0 上、槽 1 下），每槽可选：
 * 形状（无牌 / 圆形 / 正三角 / 倒三角 / 菱形 / 矩形 / 八角形，形状参考 Ocelotsign）、
 * 图案（复用图标库 69 个道路标志）、底色（蓝/黄/红/白/绿）。
 * 左侧 GUI 内直接把 ylupai2.obj 整根标牌模型 + 上下牌面实时画出来，改动立刻生效。
 */
public class RoadSignEditScreen extends Screen {
    private final BlockPos pos;
    private int slot = 0;

    private int pvX, pvY, pvW, pvH;
    private int panelX, panelY, panelW;
    private int chipY, chipS = 22, chipGap = 6;
    private float tiltX, tiltY;

    private Button bTop, bBot, bIcon, bOn;
    private final Button[] bShapes = new Button[RoadSignBlockEntity.SHAPE_COUNT];

    public RoadSignEditScreen(BlockPos pos) {
        super(Component.literal("道路标牌"));
        this.pos = pos;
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
                b.isEnabled(0), b.isEnabled(1)));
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
                e.setShape(slot, s);
                // 换形状后：原来的图案若不属于这个形状，就清掉
                if (e.getIcon(slot) >= 0 && !RoadSignTextures.allowedForShape(s, e.getIcon(slot))) e.setIcon(slot, -1);
                send();
                refreshLabels();
            }).bounds(panelX + col * (bw + 6), y + row * 23, bw, 20).build());
        }
        y += ((RoadSignBlockEntity.SHAPE_COUNT + 1) / 2) * 23 + 4;
        bIcon = addRenderableWidget(Button.builder(Component.literal("图案"), b -> {
            Minecraft.getInstance().setScreen(new GantryIconPickerScreen(this, idx -> {
                RoadSignBlockEntity e = be();
                if (e == null) return;
                e.setIcon(slot, idx);
                send();
            }, idx -> {
                RoadSignBlockEntity e = be();
                return e != null && RoadSignTextures.allowedForShape(e.getShape(slot), idx);
            }));
        }).bounds(panelX, y, panelW, 20).build());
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
        y += 28;
        chipY = y;
        chipS = 22;
        chipGap = Math.max(4, (panelW - 5 * chipS) / 5);
        addRenderableWidget(Button.builder(Component.literal("完成"), b -> onClose())
                .bounds(this.width / 2 - 44, this.height - 28, 88, 20).build());
        refreshLabels();
    }

    private void refreshLabels() {
        RoadSignBlockEntity e = be();
        if (e == null) return;
        if (bTop != null) bTop.setMessage(Component.literal((slot == 0 ? "▶ " : "") + "上槽位"));
        if (bBot != null) bBot.setMessage(Component.literal((slot == 1 ? "▶ " : "") + "下槽位"));
        for (int i = 0; i < bShapes.length; i++) {
            if (bShapes[i] != null) bShapes[i].setMessage(Component.literal((e.getShape(slot) == i ? "▶ " : "") + RoadSignBlockEntity.SHAPE_NAMES[i]));
        }
        if (bOn != null) bOn.setMessage(Component.literal("本槽显示：" + (e.isEnabled(slot) ? "开" : "关")));
        if (bIcon != null) {
            int ic = e.getIcon(slot);
            bIcon.setMessage(Component.literal("图案：" + (ic >= 0 ? GantryIconLibrary.label(ic) : "无") + " →"));
        }
    }

    /** GUI 内的实时 3D 预览：把整根 ylupai2 标牌模型 + 上下牌面直接画进界面（同小路牌 renderSmall3D 的做法） */
    private void renderPreview(GuiGraphics g, int mouseX, int mouseY) {
        RoadSignBlockEntity b = be();
        if (b == null) return;
        float tyTo = (float) ((mouseX - (pvX + pvW / 2.0)) / (pvW / 2.0)) * 0.42f;
        float txTo = (float) (-(mouseY - (pvY + pvH / 2.0)) / (pvH / 2.0)) * 0.28f;
        tiltY += (Math.max(-0.42f, Math.min(0.42f, tyTo)) - tiltY) * 0.22f;
        tiltX += (Math.max(-0.28f, Math.min(0.28f, txTo)) - tiltX) * 0.22f;

        // 模型 y ∈ [-1.044, 3.5] → 高约 4.54，中心 y≈1.23
        float scale = (float) (pvH * 0.86 / 4.6);
        PoseStack pose = new PoseStack();
        pose.translate(pvX + pvW / 2.0, pvY + pvH / 2.0, 200.0);
        pose.scale(scale, -scale, scale);
        org.joml.Quaternionf rot = new org.joml.Quaternionf();
        rot.rotationY((float) Math.toRadians(180.0) + tiltY);
        rot.mul(new org.joml.Quaternionf().rotationX(tiltX));
        pose.mulPose(rot);
        pose.translate(0f, -1.23f, 0f);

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
        g.drawString(this.font, "扳手编辑 · 上/下双槽各自独立 · 单面（无正反面）· 形状/图案按槽选择", 14 + this.font.width("道路标牌") + 10, 16, LupaiUi.SUB);
        LupaiUi.rr(g, pvX - 8, pvY - 8, pvX + pvW + 8, pvY + pvH + 8, 12, LupaiUi.CARD);
        LupaiUi.rr(g, panelX - 8, panelY - 8, panelX + panelW + 8, panelY + pvH + 8, 12, LupaiUi.CARD);
        renderPreview(g, mouseX, mouseY);
        RoadSignBlockEntity e = be();
        g.drawString(this.font, "编辑：" + (slot == 0 ? "上槽位" : "下槽位"), panelX, panelY + 14, LupaiUi.TXT);
        int selColor = e == null ? 0 : e.getColor(slot);
        g.drawString(this.font, "底色：" + RoadSignBlockEntity.COLOR_NAMES[selColor] + "（点色块改）", panelX, chipY - 12, LupaiUi.SUB);
        for (int i = 0; i < RoadSignBlockEntity.COLORS.length; i++) {
            int x = panelX + i * (chipS + chipGap);
            boolean sel = i == selColor;
            boolean hov = LupaiUi.hit(mouseX, mouseY, x, chipY, chipS, chipS);
            if (sel) LupaiUi.rr(g, x - 3, chipY - 3, x + chipS + 3, chipY + chipS + 3, 7, 0xFFFF9F0A);
            else if (hov) LupaiUi.rr(g, x - 3, chipY - 3, x + chipS + 3, chipY + chipS + 3, 7, 0x66FFFFFF);
            LupaiUi.rr(g, x, chipY, x + chipS, chipY + chipS, 5, RoadSignBlockEntity.COLORS[i]);
            if (RoadSignBlockEntity.COLORS[i] == 0xFFFFFFFF) LupaiUi.outline(g, x, chipY, x + chipS, chipY + chipS, 5, 0x55000000);
        }
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (int i = 0; i < RoadSignBlockEntity.COLORS.length; i++) {
            int x = panelX + i * (chipS + chipGap);
            if (LupaiUi.hit(mx, my, x, chipY, chipS, chipS)) {
                RoadSignBlockEntity e = be();
                if (e != null) { e.setColor(slot, i); send(); }
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void onClose() {
        send();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
