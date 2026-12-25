package com.hzy.lupai.client;

import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.hzy.lupai.net.ArmNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
  * 灯杆路名牌的文字编辑。
  * <p>
  * 两行分开填：中文在上、拼音/英文在下。留空的那行就不画。
  * 保存时同时写进客户端方块实体并发包 —— 服务端落进 NBT 再广播，
  * 这样别的玩家看到的是同一份文字，而不是只有编辑者自己看得到。
  * <p>
  * 中文输入法在 MC 的 EditBox 里打不出字（IME 逐字变 ?），所以和路牌编辑界面一样
  * 提供一个「粘贴到中文」按钮走剪贴板。
 */
public class RoadNameEditScreen extends Screen {

    private final Screen parent;
    private final BlockPos pos;
    private final int slot;

    private EditBox cnBox;
    private EditBox enBox;
    private String hint = "";
    /** 自定义方向图（海报库文件名），空 = 自动 */
    private String dirImage = "";

    public RoadNameEditScreen(Screen parent, BlockPos pos) {
        this(parent, pos, -1);
    }

    public RoadNameEditScreen(Screen parent, BlockPos pos, int slot) {
        super(Component.literal("路名牌文字"));
        this.parent = parent;
        this.pos = pos;
        this.slot = slot;
    }

    private TrafficLightBlockEntity be() {
        if (minecraft == null || minecraft.level == null) return null;
        return minecraft.level.getBlockEntity(pos) instanceof TrafficLightBlockEntity t ? t : null;
    }

    private int left() {
        return this.width / 2 - 160;
    }

    private int top() {
        return this.height / 2 - 70;
    }

    @Override
    protected void init() {
        int l = left();
        int t = top();

        this.cnBox = new EditBox(this.font, l, t + 34, 320, 18, Component.literal("中文路名"));
        this.cnBox.setMaxLength(64);
        this.cnBox.setHint(Component.literal("中文路名"));
        this.addRenderableWidget(this.cnBox);

        this.enBox = new EditBox(this.font, l, t + 62, 320, 18, Component.literal("English"));
        this.enBox.setMaxLength(96);
        this.enBox.setHint(Component.literal("English / Pinyin"));
        this.addRenderableWidget(this.enBox);

        TrafficLightBlockEntity tbe = be();
        if (tbe != null) {
            this.cnBox.setValue(tbe.getRoadCn());
            this.enBox.setValue(tbe.getRoadEn());
            this.dirImage = tbe.getDirImage();
        }

        this.addRenderableWidget(Button.builder(Component.literal("粘贴到中文"), b -> {
            try {
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
                if (clip != null && !clip.isEmpty()) {
                    this.cnBox.setValue(clip);
                    this.cnBox.setFocused(true);
                    setFocused(this.cnBox);
                }
            } catch (Throwable ignored) {
            }
        }).bounds(l, t + 86, 100, 18).build());

        // 方向图：走海报库那个文件浏览器，只取文件名（彩蛋优先，其次这张，最后内置箭头）
        this.addRenderableWidget(Button.builder(dirImageText(), b ->
                Minecraft.getInstance().setScreen(
                        new PosterSelectScreen(this.pos, this, name -> {
                            this.dirImage = name;
                            b.setMessage(dirImageText());
                        })))
                .bounds(l + 106, t + 86, 108, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("清除方向图"), b -> {
            this.dirImage = "";
        }).bounds(l + 220, t + 86, 100, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("确定"), b -> save())
                .bounds(l + 106, t + 118, 100, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
                .bounds(l + 214, t + 118, 100, 20).build());
    }

    /** 「选方向图」按钮上的字：显示当前用的是自定义图还是自动 */
    private Component dirImageText() {
        if (dirImage == null || dirImage.isEmpty()) {
            return Component.literal("方向图：自动");
        }
        String n = dirImage.length() > 7 ? dirImage.substring(0, 7) + "…" : dirImage;
        return Component.literal("方向图：" + n);
    }

    private void save() {
        String cn = this.cnBox == null ? "" : this.cnBox.getValue().trim();
        String en = this.enBox == null ? "" : this.enBox.getValue().trim();
        try {
            TrafficLightBlockEntity tbe = be();
            if (tbe != null) {
                tbe.setRoadCn(cn);
                tbe.setRoadEn(en);
                tbe.setDirImage(this.dirImage);
                // 手动填过内容 → 标记为「手动」，复制灯杆时会跟着搬；
                // 两个都清空 → 退回自动，复制时不搬、到新位置重算。
                tbe.setRoadManual(!(cn.isEmpty() && en.isEmpty()));
            }
            ArmNet.CHANNEL.sendToServer(
                    new ArmNet.SetRoadName(pos, cn, en, this.dirImage, slot));
            com.hzy.lupai.Lupai.LOG.info("[lupai] 路名保存 cn='{}' en='{}' dir='{}'", cn, en, this.dirImage);
        } catch (Throwable t) {
            // 不能抛异常后就不关界面：之前一发错，玩家只看到「点确定没反应，只能取消」。
            com.hzy.lupai.Lupai.LOG.error("[lupai] 路名保存失败", t);
        }
        onClose();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 257 || key == 335) {
            save();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partial);

        int l = left();
        int t = top();
        int w = 320;

        g.fillGradient(l - 10, t - 10, l + w + 10, t + 150, 0x44000000, 0x88000000);
        g.fill(l - 8, t - 8, l + w + 8, t + 148, 0xE0101014);
        g.fill(l - 8, t - 8, l + w + 8, t - 7, 0x66FFFFFF);

        g.drawString(this.font, "§f路名牌文字", l, t + 2, 0xFFFFFF);
        g.drawString(this.font, "§7留空的那行不显示；中文/英文各自在安全区内居中",
                l, t + 14, 0x909090);
        g.drawString(this.font, "§8中文", l, t + 24, 0x808080);
        g.drawString(this.font, "§8英文", l, t + 52, 0x808080);
        g.drawString(this.font, hint.isEmpty() ? "§8回车=确定 · Esc=取消" : "§c" + hint,
                l, t + 140, 0x808080);
    }
}
