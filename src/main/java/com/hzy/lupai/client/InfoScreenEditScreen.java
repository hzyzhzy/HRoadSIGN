package com.hzy.lupai.client;

import com.hzy.lupai.block.HighwayInfoScreenBlockEntity;
import com.hzy.lupai.net.InfoScreenNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 高速公路信息屏编辑界面。
 * <p>
 * - 不压暗背景（摄像机在杆正前方实时预览，要能看清背景）
 * - 控件全部放屏幕底部两条窄行，不挡画面
 * - 所有修改**实时**生效：本地方块实体立即改 + 发服务端同步，不靠退出保存
 * - 镜头动画复刻灯杆编辑界面（CameraRig enter/retarget/leave）
 */
public class InfoScreenEditScreen extends Screen {

    private final BlockPos pos;
    private int armLength = HighwayInfoScreenBlockEntity.DEFAULT_ARM;
    private int anim = HighwayInfoScreenBlockEntity.ANIM_FADE;
    private int color = HighwayInfoScreenBlockEntity.COLOR_RED;
    private int currentPage = 0;
    private List<String> pages = new ArrayList<>();
    private EditBox pageBox;
    private boolean loaded = false;

    // ---- 镜头
    private Vec3 targetEye;
    private float targetYaw;
    private float targetPitch;

    public InfoScreenEditScreen(BlockPos pos) {
        super(Component.literal("高速公路信息屏"));
        this.pos = pos;
    }

    private void loadFromBe() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null
                && mc.level.getBlockEntity(pos) instanceof HighwayInfoScreenBlockEntity sbe) {
            armLength = sbe.getArmLength();
            anim = sbe.getAnim();
            color = sbe.getColor();
            currentPage = sbe.getCurrentPage();
            pages = new ArrayList<>(sbe.getPages());
        }
        if (pages.isEmpty()) pages.add("");
        clampPage();
    }

    private void clampPage() {
        if (pages.isEmpty()) pages.add("");
        if (currentPage < 0) currentPage = 0;
        if (currentPage >= pages.size()) currentPage = pages.size() - 1;
    }

    private String curText() {
        clampPage();
        String s = pages.get(currentPage);
        return s == null ? "" : s;
    }

    private void setCurText(String s) {
        clampPage();
        pages.set(currentPage, s == null ? "" : s);
        push();
    }

    @Override
    protected void init() {
        if (!loaded) {
            loadFromBe();
            loaded = true;
            computeTarget();
            if (targetEye != null) CameraRig.enter(targetEye, targetYaw, targetPitch);
        }

        int W = this.width, H = this.height;

        // ---- 底部两行：上面一行是页文字输入框，下面一行是全部按钮
        int boxW = Math.min(360, W - 24);
        this.pageBox = new EditBox(this.font, (W - boxW) / 2, H - 48, boxW, 18, Component.literal("页文字"));
        this.pageBox.setMaxLength(64);
        this.pageBox.setValue(curText());
        this.pageBox.setResponder(this::setCurText);
        this.addRenderableWidget(this.pageBox);

        String[] labels = {"上一页", "下一页", "加页", "删页", "长度-", "长度+", animLabel(), colorLabel(), "完成"};
        int[] widths = {54, 54, 44, 44, 58, 58, 110, 64, 52};
        int gap = 4;
        int total = 0;
        for (int w : widths) total += w + gap;
        int bx = Math.max(4, (W - (total - gap)) / 2);
        int by = H - 26;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            int w = widths[i];
            Button b = Button.builder(Component.literal(labels[i]), btn -> onClick(idx))
                    .bounds(bx, by, w, 20).build();
            this.addRenderableWidget(b);
            bx += w + gap;
        }
    }

    private void onClick(int idx) {
        switch (idx) {
            case 0 -> changePage(-1);
            case 1 -> changePage(1);
            case 2 -> addPage();
            case 3 -> delPage();
            case 4 -> changeArm(-1);
            case 5 -> changeArm(1);
            case 6 -> { anim = (anim + 1) % HighwayInfoScreenBlockEntity.ANIM_NAMES.length; push(); }
            case 7 -> { color = (color + 1) % HighwayInfoScreenBlockEntity.COLOR_NAMES.length; push(); }
            default -> onClose();
        }
        // 按钮文字（动画/颜色/页）跟着刷新：直接重排控件
        if (idx != 8) {
            this.rebuildButtons();
        }
    }

    /** 只重建底部按钮（改文字 / 页数变化后） */
    private void rebuildButtons() {
        // 简单做法：重新 init 会重放所有控件，但不能重放镜头
        this.clearWidgets();
        int W = this.width, H = this.height;
        int boxW = Math.min(360, W - 24);
        this.pageBox = new EditBox(this.font, (W - boxW) / 2, H - 48, boxW, 18, Component.literal("页文字"));
        this.pageBox.setMaxLength(64);
        this.pageBox.setValue(curText());
        this.pageBox.setResponder(this::setCurText);
        this.addRenderableWidget(this.pageBox);

        String[] labels = {"上一页", "下一页", "加页", "删页", "长度-", "长度+", animLabel(), colorLabel(), "完成"};
        int[] widths = {54, 54, 44, 44, 58, 58, 110, 64, 52};
        int gap = 4;
        int total = 0;
        for (int w : widths) total += w + gap;
        int bx = Math.max(4, (W - (total - gap)) / 2);
        int by = H - 26;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            int w = widths[i];
            this.addRenderableWidget(Button.builder(Component.literal(labels[i]), btn -> onClick(idx))
                    .bounds(bx, by, w, 20).build());
            bx += w + gap;
        }
    }

    private String animLabel() {
        return "动画:" + HighwayInfoScreenBlockEntity.ANIM_NAMES[Math.min(anim, HighwayInfoScreenBlockEntity.ANIM_NAMES.length - 1)];
    }

    private String colorLabel() {
        return "颜色:" + HighwayInfoScreenBlockEntity.COLOR_NAMES[color];
    }

    private void changePage(int d) {
        currentPage += d;
        if (currentPage < 0) currentPage = pages.size() - 1;
        if (currentPage >= pages.size()) currentPage = 0;
        if (this.pageBox != null) this.pageBox.setValue(curText());
        push();
    }

    private void addPage() {
        if (pages.size() >= 8) return;
        pages.add("");
        currentPage = pages.size() - 1;
        if (this.pageBox != null) this.pageBox.setValue(curText());
        push();
    }

    private void delPage() {
        if (pages.size() <= 1) {
            pages.set(0, "");
            if (this.pageBox != null) this.pageBox.setValue("");
            push();
            return;
        }
        pages.remove(currentPage);
        if (currentPage >= pages.size()) currentPage = pages.size() - 1;
        if (this.pageBox != null) this.pageBox.setValue(curText());
        push();
    }

    private void changeArm(int d) {
        int next = Math.max(HighwayInfoScreenBlockEntity.MIN_ARM,
                Math.min(HighwayInfoScreenBlockEntity.MAX_ARM, armLength + d));
        if (next == armLength) return;
        armLength = next;
        push();
        computeTarget();
        if (targetEye != null) CameraRig.retarget(targetEye, targetYaw, targetPitch);
    }

    /** 实时提交：本地 BE 立刻改（当前客户端马上能看到），再发服务端（存档/别人一致） */
    private void push() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getBlockEntity(pos) instanceof HighwayInfoScreenBlockEntity sbe) {
            sbe.setArmLength(armLength);
            sbe.setAnim(anim);
            sbe.setColor(color);
            sbe.setPages(pages);
            sbe.setCurrentPage(currentPage);
        }
        InfoScreenNet.CHANNEL.sendToServer(new InfoScreenNet.SaveAll(
                pos, armLength, anim, color, currentPage, pages));
    }

    /**
     * 按当前长度算出「整根横杆 + 屏幕刚好塞满画面」的机位（与灯杆编辑界面同一套算法）。
     */
    private void computeTarget() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int facing = com.hzy.lupai.block.HighwayInfoScreenBlock.facingOf(mc.level.getBlockState(pos));
        double[] dir = com.hzy.lupai.block.TrafficLightBlockEntity.armDir(facing);
        double cx = pos.getX() + 0.5;
        double cz = pos.getZ() + 0.5;
        double armY = pos.getY() + HighwayInfoScreenRenderer.ARM_Y;

        double midT = 0.46 + armLength * 0.5;
        double mx = cx + dir[0] * midT;
        double mz = cz + dir[1] * midT;

        double nx = -dir[1], nz = dir[0];
        Vec3 eye = (mc.player != null) ? mc.player.getEyePosition(1f) : new Vec3(cx, armY, cz);
        if ((eye.x - mx) * nx + (eye.z - mz) * nz < 0) {
            nx = -nx;
            nz = -nz;
        }

        double aspect = (double) this.width / Math.max(1, this.height);
        double tanHalfV = Math.tan(Math.toRadians(CameraRig.PREVIEW_FOV * 0.5));
        double tanHalfH = tanHalfV * aspect;
        double needH = armLength * 0.5 + 2.2;
        // 镜头压低后视野往下带路面：上下要多框一点（屏幕仍在画面上方，路面在下方）
        double needV = 5.5;
        double dist = Math.max(needH / Math.max(0.10, tanHalfH),
                needV / Math.max(0.10, tanHalfV)) * 1.15;

        // 镜头高度降低：原来 armY+2.6 只能看到屏幕，看不到横杆下面的路面
        double camY = armY - 0.5;
        double px = mx + nx * dist;
        double pz = mz + nz * dist;

        double lookY = armY - 0.9;
        double dx = mx - px, dz = mz - pz;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(camY - lookY, horiz));

        targetEye = new Vec3(px, camY, pz);
        targetYaw = yaw;
        targetPitch = pitch;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // ⚠ 不调用 renderBackground：不压暗背景（预览就是看后面状态的）
        super.render(g, mouseX, mouseY, partial);

        // 左上角状态行（小、不挡中间）
        g.drawString(this.font, "§f高速公路信息屏", 6, 6, 0xFFFFFF);
        g.drawString(this.font, "§7长度 §b" + armLength + " §7页 §b" + (currentPage + 1) + "§7/§b" + pages.size()
                + " §7动画 §e" + HighwayInfoScreenBlockEntity.ANIM_NAMES[Math.min(anim, HighwayInfoScreenBlockEntity.ANIM_NAMES.length - 1)]
                + " §7颜色 §e" + HighwayInfoScreenBlockEntity.COLOR_NAMES[color], 6, 18, 0xAAAAAA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        push();
        CameraRig.leave();
        super.onClose();
    }
}
