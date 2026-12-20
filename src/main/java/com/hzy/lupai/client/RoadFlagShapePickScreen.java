package com.hzy.lupai.client;

import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * 灯杆槽位选「标志牌」第一步：选形状（圆形 / 正三角 / 倒三角 / 八角形），
 * 第二步进入对应形状的图标库选图案；选中后挂到该槽位（背部竖杆 + 扣件由 TrafficLightRenderer.drawRoundSign 绘制）。
 */
public class RoadFlagShapePickScreen extends Screen {
    private final Screen parent;
    private final BlockPos pos;
    private final int slot;

    public RoadFlagShapePickScreen(Screen parent, BlockPos pos, int slot) {
        super(Component.literal("选择标志形状"));
        this.parent = parent;
        this.pos = pos;
        this.slot = slot;
    }

    @Override
    protected void init() {
        int w = 160, h = 22;
        int cx = this.width / 2;
        int y = this.height / 2 - 78;
        for (int i = 0; i < RoadSignBlockEntity.SHAPE_COUNT; i++) {
            final int shape = i;
            addRenderableWidget(Button.builder(Component.literal(RoadSignBlockEntity.SHAPE_NAMES[i]), b -> {
                Minecraft.getInstance().setScreen(new OcelotIconPickerScreen(parent, shape, idx -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.level != null && mc.level.getBlockEntity(pos) instanceof TrafficLightBlockEntity tbe) {
                        tbe.setSlotRoundIcon(slot, idx);
                    }
                }));
            }).bounds(cx - w / 2, y + i * 28, w, h).build());
        }
        addRenderableWidget(Button.builder(Component.literal("返回"), b -> Minecraft.getInstance().setScreen(parent))
                .bounds(cx - 60, y + RoadSignBlockEntity.SHAPE_COUNT * 28 + 10, 120, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xF2141416);
        g.drawCenteredString(this.font, "§f选择标志形状（下一步选该形状的标志）", this.width / 2, this.height / 2 - 116, 0xFFFFFF);
        g.drawCenteredString(this.font, "§7圆形 / 正三角 / 倒三角 / 八角形", this.width / 2, this.height / 2 - 102, 0xFFFFFF);
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
