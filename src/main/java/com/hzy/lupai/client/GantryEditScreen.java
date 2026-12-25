package com.hzy.lupai.client;

import com.hzy.lupai.block.GantryBlockEntity;
import com.hzy.lupai.net.GantryNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/**
  * 龙门架扳手编辑界面（灯杆 ArmEditScreen 的样式：每格一个槽位按钮，每格独立配置）。
  * 选中一个槽位后在底部面板里改：
  * 类型（空 / 违法抓拍牌 / 海报牌 / 海报牌+出口编号牌）
  * 尺寸（6×4 / 5×4 / 4×4 / 3.5×3.5 / 7×4，对应独立 OBJ 牌体）
  * 图片（打开与 PosterSelectScreen 完全相同的选图界面，带缩略图/路径/分页，选中回调到这一槽）
  * 出口编号（直接输入字符串，比如 1、2、G4）+ 位置（右上 / 左上），照海报路牌的 exitCode/exitCorner 设计
 */
public class GantryEditScreen extends Screen {

    private final BlockPos pos;
    private int armLength = GantryBlockEntity.DEFAULT_ARM;
    private final int[] kinds = new int[GantryBlockEntity.MAX_SLOTS];
    private final int[] sizes = new int[GantryBlockEntity.MAX_SLOTS];
    private final String[] posters = new String[GantryBlockEntity.MAX_SLOTS];
    private final String[] exits = new String[GantryBlockEntity.MAX_SLOTS];
    private final int[] corners = new int[GantryBlockEntity.MAX_SLOTS];
    private final int[] bgs = new int[GantryBlockEntity.MAX_SLOTS];
    private boolean loaded = false, camEntered = false;
    private int selected = 0;
    private boolean suppressEdit = false;

    private final java.util.List<Button> slotButtons = new java.util.ArrayList<>();
    private boolean slotReverse = false;
    private Button lenMinusBtn, lenPlusBtn, typeBtn, sizeBtn, imageBtn, cornerBtn, doneBtn, editBtn;
    /** 路牌类型的下拉菜单（与红绿灯 ArmEditScreen 的部件下拉同一套交互：按钮展开 → 点选项选中） */
    private boolean kindMenuOpen;
    private int menuX, menuY;
    private static final int KIND_MENU_W = 230, KIND_MENU_ITEM_H = 16, KIND_MENU_GAP = 2;
    private EditBox exitBox;

    private static final String[] KIND_LABEL = {"空（不挂）", "违法抓拍牌", "海报牌（可编辑图片）", "海报牌 + 出口编号牌"};

    private Vec3 targetEye; private float targetYaw, targetPitch;

    public GantryEditScreen(BlockPos pos) {
        super(Component.literal("龙门架编辑"));
        this.pos = pos;
    }

    private GantryBlockEntity be() {
        return (minecraft != null && minecraft.level != null
                && minecraft.level.getBlockEntity(pos) instanceof GantryBlockEntity g) ? g : null;
    }

    private void load() {
        GantryBlockEntity be = be();
        if (be != null) {
            armLength = be.getArmLength();
            for (int i = 0; i < GantryBlockEntity.MAX_SLOTS; i++) {
                kinds[i] = be.getKind(i); sizes[i] = be.getSize(i);
                posters[i] = be.getPosterName(i); exits[i] = be.getExitCode(i);
                corners[i] = be.getExitCorner(i);
        bgs[i] = be.getBg(i);
            }
        }
    }

    private static int facingOf(net.minecraft.world.level.block.state.BlockState st) {
        return switch (st.getValue(com.hzy.lupai.block.GantryBlock.FACING)) {
            case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0;
        };
    }

    /** 整根龙门架刚好装进画面、站在正前方（与渲染同向：臂方向取反） */
    private void computeTarget() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int fid = facingOf(mc.level.getBlockState(pos));
        double[] d = com.hzy.lupai.block.TrafficLightBlockEntity.armDir(fid);
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5;
        double armY = pos.getY() + 8.5;
        double mx = cx + d[0] * (0.45 + armLength * 0.5), mz = cz + d[1] * (0.45 + armLength * 0.5);
        double nx = -d[1], nz = d[0];
        Vec3 eye0 = mc.player != null ? mc.player.getEyePosition(1f) : new Vec3(mx, armY, mz);
        if ((eye0.x - mx) * nx + (eye0.z - mz) * nz < 0) { nx = -nx; nz = -nz; }
        double aspect = (double) this.width / Math.max(1, this.height);
        double tanV = Math.tan(Math.toRadians(CameraRig.PREVIEW_FOV * 0.5));
        double tanH = tanV * aspect;
        // 镜头压低后要带上下面的路面：视野上下多框一点
        double needH = armLength * 0.5 + 1.9, needV = 5.5;
        double dist = Math.max(needH / Math.max(0.10, tanH), needV / Math.max(0.10, tanV)) * 1.15;
        // 镜头高度降低：原来 armY+2.0 太高，只能看到牌子，看不到路面
        double camY = armY - 0.5, lookY = armY - 0.9, px = mx + nx * dist, pz = mz + nz * dist;
        double dx = mx - px, dz = mz - pz, horiz = Math.sqrt(dx * dx + dz * dz);
        targetEye = new Vec3(px, camY, pz);
        targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        targetPitch = (float) Math.toDegrees(Math.atan2(camY - lookY, horiz));
        double yawRad = Math.toRadians(targetYaw);
        double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
        slotReverse = (d[0] * (-fz) + d[1] * fx) < 0;
    }

    @Override
    protected void init() {
        if (!loaded) { load(); loaded = true; }
        int slots = Math.max(1, Math.min(GantryBlockEntity.MAX_SLOTS, armLength));
        if (selected < 0 || selected >= slots) selected = 0;
        computeTarget();
        if (targetEye != null) {
            if (camEntered) CameraRig.retarget(targetEye, targetYaw, targetPitch);
            else { CameraRig.enter(targetEye, targetYaw, targetPitch); camEntered = true; }
        }
        int cx = this.width / 2;
        lenMinusBtn = Button.builder(Component.literal("−  一格"), b -> step(-1))
                .bounds(cx - 110, 30, 84, 20).build();
        lenPlusBtn = Button.builder(Component.literal("+  一格"), b -> step(1))
                .bounds(cx + 26, 30, 84, 20).build();
        addRenderableWidget(lenMinusBtn);
        addRenderableWidget(lenPlusBtn);

        int y1 = this.height - 106, y2 = this.height - 80;

        sizeBtn = Button.builder(Component.literal("尺寸"), b -> {
            if (selected >= 0) {
                sizes[selected] = (sizes[selected] + 1) % GantryBlockEntity.SIZES.length;
                push();
                refreshEditor();
            }
        }).bounds(cx - 60, y1, 100, 20).build();
        imageBtn = Button.builder(Component.literal("图片"), b -> openPicker())
                .bounds(cx + 45, y1, 170, 20).build();
        addRenderableWidget(sizeBtn);
        addRenderableWidget(imageBtn);
        editBtn = Button.builder(Component.literal("编辑牌面"), b -> openSignEditor())
                .bounds(cx + 220, y1, 140, 20).build();
        addRenderableWidget(editBtn);

        exitBox = new EditBox(this.font, cx - 45, y2, 84, 18, Component.literal("出口编号"));
        exitBox.setMaxLength(8);
        exitBox.setResponder(s -> {
            if (!suppressEdit && selected >= 0 && kinds[selected] == GantryBlockEntity.KIND_POSTER_EXIT) {
                exits[selected] = s;
                push();
            }
        });
        addRenderableWidget(exitBox);
        cornerBtn = Button.builder(Component.literal("位置：右上"), b -> {
            if (selected >= 0) {
                corners[selected] = corners[selected] == 1 ? 0 : 1;
                push();
                refreshEditor();
            }
        }).bounds(cx + 45, y2, 90, 20).build();
        addRenderableWidget(cornerBtn);

        doneBtn = Button.builder(Component.literal("完成"), b -> this.onClose())
                .bounds(cx - 40, this.height - 26, 80, 20).build();
        addRenderableWidget(doneBtn);

        rebuildSlotButtons();
        refreshEditor();
    }

    private void rebuildSlotButtons() {
        for (Button b : slotButtons) this.removeWidget(b);
        slotButtons.clear();
        int n = Math.max(1, Math.min(GantryBlockEntity.MAX_SLOTS, armLength));
        int avail = Math.max(200, this.width - 48);
        int bw = Math.max(18, Math.min(52, avail / n - 2));
        int gap = 2, total = n * (bw + gap) - gap, x0 = (this.width - total) / 2, y = this.height - 54;
        for (int p = 0; p < n; p++) {
            final int idx = slotReverse ? (n - 1 - p) : p;
            final int bx = x0 + p * (bw + gap), by = y;
            Button b = Button.builder(Component.literal(slotIcon(idx)), btn -> {
                        selectSlot(idx);
                        openKindMenuAt(bx, by, 18);
                    })
                    .bounds(x0 + p * (bw + gap), y, bw, 18).build();
            slotButtons.add(b);
            this.addRenderableWidget(b);
        }
    }

    private String slotIcon(int i) {
        String icon = switch (kinds[i]) {
            case GantryBlockEntity.KIND_CAPTURE -> "▣";
            case GantryBlockEntity.KIND_POSTER -> "图";
            case GantryBlockEntity.KIND_POSTER_EXIT -> "出";
            default -> "·";
        };
        return (i == selected ? "§e▶" : "§f") + (i + 1) + icon;
    }

    private void selectSlot(int idx) {
        selected = idx;
        rebuildSlotButtons();
        refreshEditor();
    }

    /** 按当前槽位的类型刷新底部编辑面板的控件文字与显隐 */
    private void refreshEditor() {
        if (sizeBtn == null) return;
        int k = selected >= 0 ? kinds[selected] : 0;
        boolean isPoster = k == GantryBlockEntity.KIND_POSTER || k == GantryBlockEntity.KIND_POSTER_EXIT;
        editBtn.visible = isPoster;
        sizeBtn.visible = isPoster;
        if (isPoster) {
            sizeBtn.setMessage(Component.literal("尺寸：" + GantryBlockEntity.SIZE_NAMES[Math.min(sizes[selected], GantryBlockEntity.SIZES.length - 1)]));
        }
        imageBtn.visible = isPoster;
        if (isPoster) {
            String nm = posters[selected] == null ? "" : posters[selected];
            String show = nm.isEmpty() ? "未选（点击选择图片）" : (nm.length() > 14 ? nm.substring(0, 12) + "…" : nm);
            imageBtn.setMessage(Component.literal("图片：" + show));
        }
        boolean exitOn = k == GantryBlockEntity.KIND_POSTER_EXIT;
        exitBox.visible = exitOn;
        exitBox.active = exitOn;
        if (!exitOn) exitBox.setFocused(false);
        cornerBtn.visible = exitOn;
        if (exitOn) {
            cornerBtn.setMessage(Component.literal("位置：" + (corners[selected] == 1 ? "左上" : "右上")));
            String cur = exits[selected] == null ? "" : exits[selected];
            if (!cur.equals(exitBox.getValue())) {
                suppressEdit = true;
                exitBox.setValue(cur);
                suppressEdit = false;
            }
        }
    }

    /** 每槽独立选择图片：直接复用 PosterSelectScreen 的选择界面与缩略图/目录/分页逻辑 */
    private void openPicker() {
        if (selected < 0) return;
        final int slot = selected;
        this.minecraft.setScreen(new PosterSelectScreen(pos, this, name -> {
            posters[slot] = name == null ? "" : name;
            bgs[slot] = GantrySignEditorScreen.lastSavedBg();
            if (selected == slot) refreshEditor();
            push();
        }));
    }

    /** 「类 PPT」牌面编辑器：所见即所得地排文字/图标/背景色，生成图片走正常海报同步链路 */
    private void openSignEditor() {
        if (selected < 0) return;
        final int slot = selected;
        int sz = Math.max(0, Math.min(sizes[slot], GantryBlockEntity.SIZES.length - 1));
        float[] dim = GantryBlockEntity.SIZES[sz];
        float aspect = dim[0] / Math.max(0.01f, dim[1]);
        this.minecraft.setScreen(new GantrySignEditorScreen(pos, aspect, posters[slot], name -> {
            posters[slot] = name == null ? "" : name;
            if (selected == slot) refreshEditor();
            push();
        }, false, slot));
    }

    /** 在某个槽位按钮上方弹出类型下拉（与灯杆界面一致：点槽位直接选部件/类型） */
    private void openKindMenuAt(int anchorX, int anchorY, int anchorH) {
        int n = KIND_LABEL.length;
        menuX = Math.max(4, Math.min(anchorX, this.width - KIND_MENU_W - 4));
        menuY = anchorY - KIND_MENU_GAP - n * KIND_MENU_ITEM_H - 10;
        if (menuY < 4) menuY = anchorY + anchorH + KIND_MENU_GAP;
        kindMenuOpen = true;
        setMenuUnderlyingVisible(false);
    }

    /** 只临时隐藏会被菜单矩形压住的控件（尺寸/图片/编辑牌面/出口编号/位置）；槽位按钮、加减长度、完成始终可见 */
    private void setMenuUnderlyingVisible(boolean v) {
        if (sizeBtn != null) sizeBtn.visible = v;
        if (imageBtn != null) imageBtn.visible = v;
        if (editBtn != null) editBtn.visible = v;
        if (exitBox != null) exitBox.setVisible(v);
        if (cornerBtn != null) cornerBtn.visible = v;
    }

    private void closeKindMenu() {
        kindMenuOpen = false;
        setMenuUnderlyingVisible(true);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (kindMenuOpen) {
            int n = KIND_LABEL.length;
            if (mx >= menuX && mx < menuX + KIND_MENU_W && my >= menuY && my < menuY + n * KIND_MENU_ITEM_H) {
                int idx = (int) ((my - menuY) / KIND_MENU_ITEM_H);
                if (idx >= 0 && idx < n && selected >= 0) {
                    kinds[selected] = idx;
                    closeKindMenu();
                    push();
                    refreshEditor();
                    rebuildSlotButtons();
                }
                return true;
            }
            closeKindMenu();
        }
        return super.mouseClicked(mx, my, button);
    }

    private void step(int delta) {
        int next = Math.max(1, Math.min(GantryBlockEntity.MAX_SLOTS, armLength + delta));
        if (next == armLength) return;
        armLength = next;
        int slots = Math.max(1, Math.min(GantryBlockEntity.MAX_SLOTS, armLength));
        if (selected >= slots) selected = slots - 1;
        push();
        computeTarget();
        if (targetEye != null) CameraRig.retarget(targetEye, targetYaw, targetPitch);
        rebuildSlotButtons();
        refreshEditor();
    }

    private void push() {
        GantryBlockEntity be = be();
        if (be == null) return;
        be.setArmLength(armLength);
        for (int i = 0; i < GantryBlockEntity.MAX_SLOTS; i++) {
            be.setKind(i, kinds[i]); be.setSize(i, sizes[i]);
            be.setPosterName(i, posters[i]); be.setExitCode(i, exits[i]);
            be.setExitCorner(i, corners[i]);
            be.setBg(i, bgs[i]);
        }
        GantryNet.CHANNEL.sendToServer(new GantryNet.SaveAll(pos, be.saveWithoutMetadata()));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        int cx = this.width / 2;
        g.drawCenteredString(this.font, "§f龙门架  横杆长度 §b" + armLength + " §7格", cx, 12, 0xFFFFFF);
        g.drawCenteredString(this.font,
                "§e第 " + (selected + 1) + " 格 §7— 每槽独立：类型 / 图片 / 出口编号（右上或左上）；标牌按实际宽度从右往左挂",
                cx, 58, 0xAAAAAA);
        if (kinds[selected] == GantryBlockEntity.KIND_POSTER_EXIT) {
            g.drawString(this.font, "§7出口编号", cx - 105, this.height - 76, 0xAAAAAA);
        }
        if (kindMenuOpen) {
            int n = KIND_LABEL.length;
            g.fill(menuX - 2, menuY - 2, menuX + KIND_MENU_W + 2, menuY + n * KIND_MENU_ITEM_H + 2, 0xFF10131A);
            for (int i = 0; i < n; i++) {
                int yy = menuY + i * KIND_MENU_ITEM_H;
                boolean hov = mouseX >= menuX && mouseX < menuX + KIND_MENU_W && mouseY >= yy && mouseY < yy + KIND_MENU_ITEM_H;
                int cur = selected >= 0 ? kinds[selected] : -1;
                if (hov) g.fill(menuX, yy, menuX + KIND_MENU_W, yy + KIND_MENU_ITEM_H, 0x40FFFFFF);
                else if (i == cur) g.fill(menuX, yy, menuX + KIND_MENU_W, yy + KIND_MENU_ITEM_H, 0x28FFD24A);
                g.drawString(this.font, (i == cur ? "§e▸ " : "§f") + KIND_LABEL[i], menuX + 4, yy + 4, 0xFFFFFF);
            }
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        push();
        CameraRig.leave();
        super.onClose();
    }
}
