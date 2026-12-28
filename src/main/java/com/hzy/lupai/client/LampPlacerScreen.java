package com.hzy.lupai.client;

import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.net.LampPlacerNet;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import org.joml.Quaternionf;

/** 路灯批量摆放设置：左侧实时 3D 预览，右侧款式/灯头方向/间距/清理/广告选项。 */
public class LampPlacerScreen extends Screen {
    private static final Direction[] HEAD_DIRS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static Saved lastSaved;

    private static final class Saved {
        String lampId = CityLampSpec.PLACER_LAMP_IDS[0];
        Direction headDir;
        int spacing = 8;
        int count = 8;
        boolean clearBox, hideAd;
        String poster = "";
        Saved copy() {
            Saved s = new Saved();
            s.lampId = lampId; s.headDir = headDir; s.spacing = spacing; s.count = count; s.clearBox = clearBox;
            s.hideAd = hideAd; s.poster = poster;
            return s;
        }
    }

    private final BlockPos anchor;
    private final Direction travelDir;
    private String lampId;
    private Direction headDir;
    private int spacing;
    private int count;
    private boolean clearBox, hideAd;
    private String poster;
    private String status = "";
    private boolean statusError;

    private int cardX, cardY, cardW, cardH, pvX, pvY, pvW, pvH, rx, rw;
    private EditBox spacingBox, countBox;
    private int lampRowY, dirRowY, spacingRowY, countRowY, posterRowY, undoRowY;
    private final Button[] directionButtons = new Button[4];
    private Button lampPrev, lampNext, clearButton, posterButton, posterClearButton, hideButton, undoButton;
    private float tiltY, tiltX;

    public static void open(BlockPos anchor, Direction travelDir) {
        Minecraft.getInstance().setScreen(new LampPlacerScreen(anchor, travelDir));
    }

    private LampPlacerScreen(BlockPos anchor, Direction travelDir) {
        super(Component.literal("路灯批量摆放"));
        this.anchor = anchor;
        this.travelDir = travelDir.getAxis() == Direction.Axis.Y ? Direction.NORTH : travelDir;
        Saved s = lastSaved == null ? new Saved() : lastSaved.copy();
        lampId = s.lampId == null ? CityLampSpec.PLACER_LAMP_IDS[0] : s.lampId;
        if (java.util.Arrays.asList(CityLampSpec.PLACER_LAMP_IDS).indexOf(lampId) < 0) lampId = CityLampSpec.PLACER_LAMP_IDS[0];
        spacing = Math.max(1, Math.min(64, s.spacing));
        count = Math.max(1, Math.min(LampPlacerNet.MAX_BATCH, s.count));
        clearBox = s.clearBox;
        hideAd = s.hideAd;
        poster = s.poster == null ? "" : s.poster;
        headDir = s.headDir == null ? travelDir.getCounterClockWise() : s.headDir;
    }

    private boolean isAdLamp() { return CityLampSpec.isAd(lampId); }

    /** 当前预览/摆放使用的方块 FACING：由“灯头指向”与模型自身灯头侧共同决定。 */
    private Direction actualFacing() { return CityLampSpec.facingForHead(lampId, headDir); }

    private int lampIndex() { return Math.max(0, java.util.Arrays.asList(CityLampSpec.PLACER_LAMP_IDS).indexOf(lampId)); }

    private static String lampName(String id) {
        return Component.translatable("block.lupai." + id).getString();
    }

    private static String dirName(Direction d) {
        return switch (d) {
            case NORTH -> "北";
            case SOUTH -> "南";
            case WEST -> "西";
            default -> "东";
        };
    }

    @Override
    protected void init() {
        cardW = Math.min(900, Math.max(580, this.width - 28));
        cardH = Math.min(520, Math.max(420, this.height - 20));
        cardX = (this.width - cardW) / 2;
        cardY = (this.height - cardH) / 2;
        pvX = cardX + 18;
        pvY = cardY + 16;
        pvW = Math.min(360, Math.max(230, Math.round(cardW * 0.44f)));
        pvH = cardH - 32;
        rx = pvX + pvW + 20;
        rw = cardX + cardW - 18 - rx;
        int row = cardY + 40;
        lampRowY = row;
        lampPrev = addRenderableWidget(Button.builder(Component.literal("‹"), b -> cycleLamp(-1))
                .bounds(rx + rw - 60, row, 28, 20).build());
        lampNext = addRenderableWidget(Button.builder(Component.literal("›"), b -> cycleLamp(1))
                .bounds(rx + rw - 28, row, 28, 20).build());
        row += 30;
        dirRowY = row;
        int gap = 6;
        int dw = (rw - gap * 3) / 4;
        for (int i = 0; i < 4; i++) {
            final Direction d = HEAD_DIRS[i];
            directionButtons[i] = addRenderableWidget(Button.builder(Component.literal(dirName(d)), b -> {
                headDir = d;
                status = "";
                refresh();
            }).bounds(rx + i * (dw + gap), row + 18, dw, 20).build());
        }
        row += 46;
        spacingRowY = row;
        spacingBox = new EditBox(this.font, rx + rw - 64, row + 1, 64, 18, Component.literal("摆放间隔"));
        spacingBox.setMaxLength(2);
        spacingBox.setFilter(s -> s.matches("\\d{0,2}"));
        spacingBox.setValue(String.valueOf(spacing));
        addRenderableWidget(spacingBox);
        row += 26;
        countRowY = row;
        countBox = new EditBox(this.font, rx + rw - 52, row + 1, 52, 18, Component.literal("摆放路灯个数"));
        countBox.setMaxLength(2);
        countBox.setFilter(s -> s.matches("\\d{0,2}"));
        countBox.setValue(String.valueOf(count));
        addRenderableWidget(countBox);
        row += 28;
        clearButton = addRenderableWidget(Button.builder(Component.literal("拆掉包围盒内方块"), b -> {
            clearBox = !clearBox;
            refresh();
        }).bounds(rx, row, rw, 20).build());
        row += 26;
        posterRowY = row;
        int hideW = 112, clearW = 70;
        int posterW = Math.max(60, rw - hideW - clearW - gap * 2);
        posterButton = addRenderableWidget(Button.builder(Component.literal("选择广告图片…"), b -> openPosterPicker())
                .bounds(rx, row + 18, posterW, 20).build());
        posterClearButton = addRenderableWidget(Button.builder(Component.literal("恢复默认"), b -> {
            poster = "";
            refresh();
        }).bounds(rx + rw - hideW - gap - clearW, row + 18, clearW, 20).build());
        hideButton = addRenderableWidget(Button.builder(Component.literal("不显示广告牌"), b -> {
            hideAd = !hideAd;
            refresh();
        }).bounds(rx + rw - hideW, row + 18, hideW, 20).build());
        row += 46;
        undoRowY = row;
        undoButton = addRenderableWidget(Button.builder(Component.literal("撤销上次批量摆放（恢复覆盖）"), b -> undoLast())
                .bounds(rx, row, rw, 22).build());
        int by = cardY + cardH - 40;
        int half = (rw - 8) / 2;
        addRenderableWidget(Button.builder(Component.literal("保存选项并退出"), b -> saveAndExit())
                .bounds(rx, by, half, 24).build());
        addRenderableWidget(Button.builder(Component.literal("立刻开始摆放"), b -> startPlacing())
                .bounds(rx + half + 8, by, rw - half - 8, 24).build());
        refresh();
    }

    private void cycleLamp(int delta) {
        int idx = Math.floorMod(lampIndex() + delta, CityLampSpec.PLACER_LAMP_IDS.length);
        lampId = CityLampSpec.PLACER_LAMP_IDS[idx];
        status = "";
        refresh();
    }

    private void refresh() {
        if (clearButton != null) clearButton.setMessage(Component.literal("拆掉包围盒内方块：" + (clearBox ? "开" : "关")));
        for (int i = 0; i < 4; i++) if (directionButtons[i] != null)
            directionButtons[i].setMessage(Component.literal((headDir == HEAD_DIRS[i] ? "● " : "") + dirName(HEAD_DIRS[i])));
        boolean ad = isAdLamp();
        if (posterButton != null) posterButton.visible = ad;
        if (posterClearButton != null) posterClearButton.visible = ad && !poster.isEmpty();
        if (hideButton != null) {
            hideButton.visible = ad;
            hideButton.setMessage(Component.literal("不显示广告牌：" + (hideAd ? "开" : "关")));
        }
    }

    private void openPosterPicker() {
        Minecraft.getInstance().setScreen(new PosterSelectScreen(anchor, this, name -> {
            if (name != null && !name.isEmpty()) poster = name;
        }));
    }

    private boolean readSpacing() {
        try {
            int n = Integer.parseInt(spacingBox.getValue().trim());
            if (n < 1 || n > 64) throw new NumberFormatException();
            spacing = n;
            return true;
        } catch (Exception e) {
            status = "摆放间隔请输入 1–64 的整数";
            statusError = true;
            return false;
        }
    }

    private boolean readCount() {
        try {
            int n = Integer.parseInt(countBox.getValue().trim());
            if (n < 1 || n > LampPlacerNet.MAX_BATCH) throw new NumberFormatException();
            count = n;
            return true;
        } catch (Exception e) {
            status = "摆放路灯个数请输入 1–" + LampPlacerNet.MAX_BATCH + " 的整数";
            statusError = true;
            return false;
        }
    }

    private String totalLengthText() {
        try {
            int n = Integer.parseInt(countBox.getValue().trim());
            int sp = Integer.parseInt(spacingBox.getValue().trim());
            if (n < 1 || n > LampPlacerNet.MAX_BATCH || sp < 1 || sp > 64) return "总长：--";
            return "总长：" + ((long) (n - 1) * sp + 1) + " 格";
        } catch (Exception e) {
            return "总长：--";
        }
    }

    private void remember() {
        Saved s = new Saved();
        s.lampId = lampId; s.headDir = headDir; s.spacing = spacing; s.count = count; s.clearBox = clearBox;
        s.hideAd = hideAd; s.poster = poster;
        lastSaved = s;
    }

    private void saveAndExit() {
        if (!readSpacing()) return;
        if (!readCount()) return;
        remember();
        onClose();
    }

    private void startPlacing() {
        if (!readSpacing()) return;
        if (!readCount()) return;
        remember();
        boolean ad = isAdLamp();
        LampPlacerNet.CHANNEL.sendToServer(new LampPlacerNet.PlaceRow(anchor, lampId, actualFacing(), travelDir,
                spacing, count, clearBox, ad ? poster : "", ad && hideAd));
        onClose();
    }

    private void undoLast() {
        LampPlacerNet.CHANNEL.sendToServer(new LampPlacerNet.UndoLast());
        onClose();
    }

    private void renderPreview(GuiGraphics g, int mouseX, int mouseY) {
        float targetY = 0, targetX = 0;
        if (mouseX >= pvX && mouseX < pvX + pvW && mouseY >= pvY && mouseY < pvY + pvH) {
            targetY = (mouseX - (pvX + pvW / 2f)) / (pvW / 2f) * 0.88f;
            targetX = (mouseY - (pvY + pvH / 2f)) / (pvH / 2f) * 0.38f;
        }
        tiltY += (Math.max(-0.88f, Math.min(0.88f, targetY)) - tiltY) * 0.2f;
        tiltX += (Math.max(-0.38f, Math.min(0.38f, targetX)) - tiltX) * 0.2f;
        float availW = pvW - 24f, availH = pvH - 62f;
        float cx = pvX + pvW / 2f, cy = pvY + 36f + availH / 2f;
        float h = LampPreviewRenderer.previewHeight(lampId), w = LampPreviewRenderer.previewWidth(lampId);
        float scale = Math.min(availH * 0.9f / h, availW * 0.92f / w);
        PoseStack pose = new PoseStack();
        pose.translate(cx, cy, 200);
        pose.scale(scale, -scale, scale);
        Quaternionf rot = new Quaternionf();
        // 预览相机始终站在玩家一侧：先把玩家面向方向旋到“朝北”，默认灯头朝玩家左侧就会显示在预览框左边。
        float playerViewYaw = (float) Math.toRadians(travelDir.toYRot() - 180f);
        rot.rotationY(playerViewYaw + tiltY);
        rot.mul(new Quaternionf().rotationX(tiltX));
        pose.mulPose(rot);
        pose.translate(-0.5f, -h / 2f, -0.5f);
        g.enableScissor(pvX + 2, pvY + 28, pvX + pvW - 2, pvY + pvH - 2);
        try {
            var buf = Minecraft.getInstance().renderBuffers().bufferSource();
            LampPreviewRenderer.render(pose, buf, 0xF000F0, lampId, actualFacing(), poster, hideAd);
            buf.endBatch();
        } catch (Throwable ignored) {
        } finally {
            g.disableScissor();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, this.width, this.height, 0xC80B111A);
        LupaiUi.rr(g, cardX, cardY, cardX + cardW, cardY + cardH, 14, 0xFF1D222A);
        LupaiUi.outline(g, cardX, cardY, cardX + cardW, cardY + cardH, 14, 0x334E667B);
        // 左侧预览卡片
        LupaiUi.rr(g, pvX, pvY, pvX + pvW, pvY + pvH, 12, 0xFF111923);
        LupaiUi.outline(g, pvX, pvY, pvX + pvW, pvY + pvH, 12, 0x443B5266);
        g.drawString(this.font, "灯杆预览", pvX + 12, pvY + 10, 0xFFF2F7FC);
        g.drawString(this.font, lampName(lampId), pvX + 12, pvY + pvH - 19, 0xFF8ED4FF);
        g.drawString(this.font, "移动鼠标 · 旋转预览", pvX + pvW - 12 - this.font.width("移动鼠标 · 旋转预览"), pvY + pvH - 19, 0xFF7890A3);
        renderPreview(g, mouseX, mouseY);

        int rx2 = rx + rw;
        g.drawString(this.font, "路灯批量摆放", rx, cardY + 18, 0xFFFFFFFF);
        g.drawString(this.font, "路灯选择（" + (lampIndex() + 1) + " / " + CityLampSpec.PLACER_LAMP_IDS.length + "）", rx, lampRowY + 6, 0xFFA9C3D7);
        g.drawCenteredString(this.font, lampName(lampId), rx + rw / 2, lampRowY + 6, 0xFFFFFFFF);
        g.drawString(this.font, "摆放方向（灯头指向）  ·  默认：玩家左侧", rx, dirRowY + 5, 0xFFA9C3D7);
        g.drawString(this.font, "摆放间隔（1–64 格）", rx, spacingRowY + 6, 0xFFA9C3D7);
        g.drawString(this.font, "摆放路灯个数", rx, countRowY + 6, 0xFFA9C3D7);
        String total = totalLengthText();
        g.drawString(this.font, total, rx + rw - 52 - 8 - this.font.width(total), countRowY + 6, 0xFF8ED4FF);
        if (isAdLamp()) {
            String shown = poster.isEmpty() ? "默认广告图" : "已选：" + poster;
            if (shown.length() > 24) shown = shown.substring(0, 23) + "…";
            g.drawString(this.font, "广告图片  ·  " + shown, rx, posterRowY + 5, 0xFFA9C3D7);
        } else {
            g.drawString(this.font, "广告设置：该款路灯没有广告屏", rx, posterRowY + 5, 0xFF7890A3);
        }
        int footY = cardY + cardH - 64;
        if (!status.isEmpty()) g.drawString(this.font, status, rx, footY, statusError ? 0xFFFF7777 : 0xFF8ED4FF);
        else {
            g.drawString(this.font, "确认后沿面向方向成排摆放，最多 " + LampPlacerNet.MAX_BATCH + " 盏", rx, footY, 0xFF7890A3);
            if (clearBox) g.drawString(this.font, "清理开启：其他路灯与灯珠会保留", rx, footY + 12, 0xFFFFC56B);
        }
        super.render(g, mouseX, mouseY, partial);
        if (mouseX >= rx && mouseX <= rx + rw && mouseY >= spacingRowY - 2 && mouseY < spacingRowY + 24) {
            drawSpacingTooltip(g, mouseX, mouseY);
        }
    }

    private void drawSpacingTooltip(GuiGraphics g, int mouseX, int mouseY) {
        String[] lines = {
                "摆放间隔 n 格 = 相邻两个灯位的坐标差。",
                "包含一侧端点方块：输入 n = 真实空隙 + 1。",
                "例：间隔 8 格 → 两盏灯之间空 7 格。",
                "N 盏灯含两端总长 = (N - 1) × n + 1 格。"
        };
        int w = 0;
        for (String s : lines) w = Math.max(w, this.font.width(s));
        int x = Math.min(this.width - w - 16, mouseX + 10);
        int y = Math.max(4, Math.min(this.height - lines.length * 11 - 12, mouseY + 10));
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        LupaiUi.rr(g, x - 5, y - 5, x + w + 5, y + lines.length * 11 + 5, 6, 0xF0101418);
        LupaiUi.outline(g, x - 5, y - 5, x + w + 5, y + lines.length * 11 + 5, 6, 0x8056717B);
        for (int i = 0; i < lines.length; i++) g.drawString(this.font, lines[i], x, y + i * 11, i == 1 ? 0xFFFFD080 : 0xFFE8F0F6);
        g.pose().popPose();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
