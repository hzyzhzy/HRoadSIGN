package com.hzy.lupai.client;

import com.hzy.lupai.block.DecorBlockEntity;
import com.hzy.lupai.net.ChevronNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
  * 线形诱导标旋转角度调节界面（手持扳手右击打开）。
  * <p>
  * 用一个 0~360°（每 1° 一档，共 360 个节点）的滑杆无级调节；
  * 绕杆脚固定点的竖直轴旋转，改动实时生效（本地先改 + 发包到服务端同步）。
 */
public class ChevronAngleEditScreen extends Screen {

    private static final int NODES = 360;

    private final BlockPos pos;
    private int angle = 0;          // 0..359 度
    private boolean loaded = false;
    private AngleSlider slider;

    public ChevronAngleEditScreen(BlockPos pos) {
        super(Component.literal("线形诱导标 · 旋转角度"));
        this.pos = pos;
    }

    private static int norm(int a) {
        a = a % NODES;
        if (a < 0) a += NODES;
        return a;
    }

    @Override
    protected void init() {
        if (!loaded) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.level.getBlockEntity(pos) instanceof DecorBlockEntity be) {
                angle = Math.round(be.getAngle());
            }
            angle = norm(angle);
            loaded = true;
        }
        int W = this.width, H = this.height;
        int sw = Math.min(360, W - 30);
        int sx = (W - sw) / 2;
        int sy = H - 52;
        slider = new AngleSlider(sx, sy, sw, 20, angle / (double) NODES, this);
        this.addRenderableWidget(slider);

        int bw = 70, gap = 6;
        int bx = (W - (bw * 2 + gap)) / 2;
        this.addRenderableWidget(Button.builder(Component.literal("重置 0°"), b -> {
            angle = 0;
            slider.setValueFromAngle(0);
            push();
        }).bounds(bx, H - 26, bw, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("完成"), b -> onClose())
                .bounds(bx + bw + gap, H - 26, bw, 20).build());
    }

    /** 滑杆回调：value ∈ [0,1] → 四舍五入到最近的 1° 节点 */
    private void onSlider(double value) {
        int a = norm((int) Math.round(value * NODES));
        if (a == angle) return;
        angle = a;
        push();
    }

    private void push() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getBlockEntity(pos) instanceof DecorBlockEntity be) {
            be.setAngle(angle);
        }
        ChevronNet.CHANNEL.sendToServer(new ChevronNet.SetAngle(pos, angle));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawString(this.font, "§f线形诱导标 · 旋转角度", 6, 6, 0xFFFFFF);
        g.drawString(this.font, "§7当前角度 §e" + angle + "° §8（0~360°，每 1° 一档；绕杆脚固定点竖直轴旋转）",
                6, 18, 0xAAAAAA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 0~360 节点滑杆 */
    private static final class AngleSlider extends AbstractSliderButton {
        private final ChevronAngleEditScreen owner;
        private boolean syncing = false;

        AngleSlider(int x, int y, int w, int h, double value, ChevronAngleEditScreen owner) {
            super(x, y, w, h, Component.empty(), value);
            this.owner = owner;
            this.updateMessage();
        }

        void setValueFromAngle(int deg) {
            syncing = true;
            this.value = deg / (double) NODES;
            this.updateMessage();
            syncing = false;
        }

        @Override
        protected void updateMessage() {
            int deg = (int) Math.round(this.value * NODES);
            this.setMessage(Component.literal("角度 " + deg + "°"));
        }

        @Override
        protected void applyValue() {
            if (syncing) return;
            owner.onSlider(this.value);
        }
    }
}
