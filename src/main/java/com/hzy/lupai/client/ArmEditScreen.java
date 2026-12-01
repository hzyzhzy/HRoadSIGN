package com.hzy.lupai.client;

import com.hzy.lupai.block.TrafficLightBlock;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.hzy.lupai.net.ArmNet;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 横杆编辑界面。
 * <p>
 * 不另画一套 3D 预览 —— 直接把玩家镜头搬到信号杆正前方偏上（FOV 50），
 * 看到的就是世界里真实那根横杆：改一格，画面里立刻长一格。
 * <p>
 * 每次增减横杆，镜头都按新长度重新取景（整根横杆刚好塞满画面），
 * 镜头移动统一走 {@link CameraRig} 的非线性缓动，进出界面也一样，不会瞬移。
 * <p>
 * 客户端先本地改一次长度好让画面立刻响应，同时发
 * {@link ArmNet.SetArmLength} 给服务端；回包会覆盖成同样的值，最终以服务端为准。
 */
public class ArmEditScreen extends Screen {

    private final BlockPos pos;
    private int length;

    /** 目标取景（进入 / 改长度时都用它） */
    private Vec3 targetEye;
    private float targetYaw;
    private float targetPitch;

    /** 每个横杆格一个按钮（点一下换这一格放什么） */
    private final java.util.List<Button> slotButtons = new java.util.ArrayList<>();
    /** 首次 init 才从方块实体读长度 */
    private boolean firstInit = true;
    /**
     * 按钮排是否倒序。
     * <p>
     * 关键：{@code slotButtons} 是按<b>屏幕位置</b>存的，而「第几格」是逻辑索引。
     * 倒序时两者差一个镜像（位置 p ↔ 索引 n-1-p），改状态时必须换算，
     * 否则点了左边、变的是右边那个按钮 —— 之前就是漏了这一步。
     */
    private boolean slotReverse = false;

    /**
     * 鼠标当前悬停在第几格（逻辑索引，-1 = 没悬停）。
     * <p>
     * ⚠ 只在<b>值发生变化</b>时才调 {@link CameraRig#retarget}。
     * 每帧都调的话 {@code retarget} 会把起点重置成「当前位置」，
     * 缓动永远走不出第一帧，镜头会卡在原地抖动。
     */
    private int hoveredSlot = -1;

    /**
     * 聚焦时的竖直 FOV —— 30° 长焦，比全景的 {@link CameraRig#PREVIEW_FOV}（80°）窄得多。
     * <p>
     * 聚焦 = 镜头拉远 + 视野收窄：那一格被长焦压到主体后面，背景贴平。
     * 这和 dolly zoom（推近+广角、主体不变背景撑开）方向相反，别用那套公式反算距离。
     */
    private static final float DOLLY_FOV = 22f;
    /**
     * 聚焦时竖直方向要覆盖的世界高度（格），由灯箱<b>真实尺寸</b>推算。
     * <p>
     * {@code TrafficLightRenderer} 里灯箱竖直范围是 {@code ARM_Y ± LAMP_HEIGHT × LAMP_SCALE / 2}，
     * 也就是整体高 {@code 0.98 × 2.3 ≈ 2.25} 格、以横杆轴心为中心。
     * 乘 1.7 是上下留余量（上方横杆、下方一点车道），灯箱约占屏幕高度的 59%。
     * <p>
     * ⚠ 之前写死 2.6 格，只比灯箱本身（2.25 格）大一点点 —— 灯箱占屏 87%，上下全被切掉。
     */
    private static double viewHeight() {
        return TrafficLightBlockEntity.LAMP_HEIGHT * TrafficLightBlockEntity.LAMP_SCALE * 1.7;
    }

    public ArmEditScreen(BlockPos pos) {
        super(Component.literal("横杆编辑"));
        this.pos = pos;
        // ⚠ 这里**不能**读方块实体：Screen 的 minecraft 字段要等 setScreen 才赋值，
        //   构造阶段 be() 永远返回 null → 长度会退回默认 3，
        //   再退出时又把 3 写回服务端（日志里长度从 7 掉回 3 就是这么来的）。
        //   真正读取放在 init() 里。
        this.length = TrafficLightBlockEntity.DEFAULT_ARM;
    }

    private TrafficLightBlockEntity be() {
        if (minecraft == null || minecraft.level == null) return null;
        return minecraft.level.getBlockEntity(pos) instanceof TrafficLightBlockEntity t ? t : null;
    }

    private int facing() {
        if (minecraft != null && minecraft.level != null) {
            var st = minecraft.level.getBlockState(pos);
            if (st.getBlock() instanceof TrafficLightBlock
                    && st.hasProperty(TrafficLightBlock.FACING)) {
                Direction d = st.getValue(TrafficLightBlock.FACING);
                return switch (d) {
                    case EAST -> 1;
                    case SOUTH -> 2;
                    case WEST -> 3;
                    default -> 0;
                };
            }
        }
        return 0;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;

        // 长度从方块实体读（构造阶段 minecraft 还是 null，只能在这里读）；
        // 只在第一次 init 读 —— 窗口缩放也会重跑 init，那时不能把用户刚调的长度冲掉
        if (firstInit) {
            firstInit = false;
            TrafficLightBlockEntity init0 = be();
            this.length = init0 != null ? init0.getArmLength()
                    : TrafficLightBlockEntity.DEFAULT_ARM;
        }

        addRenderableWidget(Button.builder(Component.literal("−  一格"), b -> step(-1))
                .bounds(cx - 150, this.height - 86, 84, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+  一格"), b -> step(1))
                .bounds(cx + 66, this.height - 86, 84, 20).build());
        addRenderableWidget(Button.builder(Component.literal("完成"), b -> this.onClose())
                .bounds(cx - 40, this.height - 54, 80, 20).build());

        // 进界面：镜头从玩家当前位置缓动到取景位
        computeTarget();
        TrafficLightBlockEntity tbe = be();
        if (tbe != null && tbe.hasPreviewCam()) {
            // 上次在这个杆上退出时的机位，直接回到那里
            float[] c = tbe.previewCam();
            targetEye = new Vec3(c[0], c[1], c[2]);
            targetYaw = c[3];
            targetPitch = c[4];
        }
        if (targetEye != null) {
            CameraRig.enter(targetEye, targetYaw, targetPitch);
        }
        rebuildSlotButtons();
        hoveredSlot = -1;    // 窗口缩放会重跑 init，按钮全新，悬停判定要重来
    }

    /**
     * 按格数重建那一排按钮：第 i 格放什么，点一下循环切换。
     * <p>
     * 循环顺序：空 → 全部三灯 → 左转 → 直行 → 右转 → 空。
     * 改长度之后格数变了也要重来一遍。
     */
    private void rebuildSlotButtons() {
        for (Button b : slotButtons) this.removeWidget(b);
        slotButtons.clear();

        int n = Math.max(1, length);
        int avail = Math.max(200, this.width - 48);
        int bw = Math.max(18, Math.min(52, avail / n - 2));
        int gap = 2;
        int total = n * (bw + gap) - gap;
        int x0 = (this.width - total) / 2;
        int y = this.height - 118;

        // 横杆在世界里朝哪边，取决于方块朝向和镜头站哪一侧。
        // right = forward × up = (-fz, 0, fx)；索引方向与 right 同向 → 索引增大在屏幕右 → 正序。
        double dot = screenRightDot();
        boolean reverse = dot < 0;
        this.slotReverse = reverse;
        com.hzy.lupai.Lupai.LOG.info("[lupai] 槽位排序 dot={} reverse={} yaw={} facing={}",
                String.format("%.3f", dot), reverse, String.format("%.1f", targetYaw), facing());

        for (int slot = 0; slot < n; slot++) {
            final int idx = reverse ? (n - 1 - slot) : slot;
            Button b = Button.builder(Component.literal(slotSymbol(idx)),
                            btn -> cycleSlot(idx))
                    .bounds(x0 + slot * (bw + gap), y, bw, 18).build();
            slotButtons.add(b);
            this.addRenderableWidget(b);
        }
    }

    /** 横杆「索引增大」方向在屏幕上的右向分量；<0 说明按钮要倒着排 */
    private double screenRightDot() {
        double yawRad = Math.toRadians(targetYaw);
        double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
        // 屏幕右方向 = forward × up = (-fz, 0, fx)
        double rx = -fz, rz = fx;
        double[] dir = TrafficLightBlockEntity.armDir(facing());
        return dir[0] * rx + dir[1] * rz;
    }

    /** 鼠标落在哪一格按钮上（返回逻辑索引，-1 = 没有） */
    private int hoveredSlotAt(double mouseX, double mouseY) {
        for (int p = 0; p < slotButtons.size(); p++) {
            Button b = slotButtons.get(p);
            if (mouseX >= b.getX() && mouseX < b.getX() + b.getWidth()
                    && mouseY >= b.getY() && mouseY < b.getY() + b.getHeight()) {
                return slotReverse ? (length - 1 - p) : p;
            }
        }
        return -1;
    }

    /**
     * 把镜头对直第 {@code slot} 格：相机站在横杆法向、玩家这一侧，
     * 视线穿过横杆轴心打到这一格的中心 —— 屏幕上这一格正好居中。
     * <p>
     * 不动 {@code targetEye/targetYaw/targetPitch}：那三个是「整根横杆」的整体取景，
     * 退出时要写进方块的 previewCam，被单格机位污染了下次进界面就会取景偏掉。
     */
    private void focusSlot(int slot) {
        TrafficLightBlockEntity tbe = be();
        if (tbe == null) return;
        double[] c = tbe.slotCenterXZ(slot);
        double tx = c[0];
        double tz = c[1];
        double ty = tbe.armY();

        double[] d = TrafficLightBlockEntity.armDir(facing());
        // 横杆法向；挑玩家所在那一侧，镜头不用穿到杆子背面去
        double nx = -d[1];
        double nz = d[0];
        Vec3 ref = (minecraft != null && minecraft.player != null)
                ? minecraft.player.getEyePosition(1f)
                : new Vec3(tx, ty, tz);
        if ((ref.x - tx) * nx + (ref.z - tz) * nz < 0) {
            nx = -nx;
            nz = -nz;
        }

        // ---- 拉远 + 收窄视野（长焦特写）----
        // 距离由「竖直方向要覆盖 viewHeight() 格」反算：
        //     视野高 = 2 × dolly × tan(FOV/2) = viewHeight()
        // 所以收窄 FOV 的同时距离会自动退开，不会再出现「FOV 收窄了但镜头没退、灯箱糊满屏」。
        // ⚠ 也不能套 dolly zoom 的公式：那套前提是「推近 + FOV 变大」，现在 FOV 是往小了收。
        double dolly = viewHeight()
                / (2.0 * Math.tan(Math.toRadians(DOLLY_FOV * 0.5)));

        double ex = tx + nx * dolly;
        double ez = tz + nz * dolly;
        // 灯箱以横杆轴心为中心（ARM_Y ± 高/2），所以视线直接落在 ty 上，
        // 镜位只抬一点点做出轻微的俯视，几乎正对着灯面
        double ey = ty + 0.45;
        double lookY = ty;

        double dx = tx - ex;
        double dz = tz - ez;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        // pitch 正 = 向下看
        float pitch = (float) Math.toDegrees(Math.atan2(ey - lookY, horiz));

        CameraRig.retarget(new Vec3(ex, ey, ez), yaw, pitch, DOLLY_FOV);
    }

    private void cycleSlot(int i) {
        TrafficLightBlockEntity be = be();
        if (be == null) return;
        int cur = be.getSlot(i);
        int next = switch (cur) {
            case TrafficLightBlockEntity.SLOT_EMPTY -> TrafficLightBlockEntity.SLOT_LIGHT_FULL;
            case TrafficLightBlockEntity.SLOT_LIGHT_FULL -> TrafficLightBlockEntity.SLOT_LIGHT_LEFT;
            case TrafficLightBlockEntity.SLOT_LIGHT_LEFT -> TrafficLightBlockEntity.SLOT_LIGHT_STRAIGHT;
            case TrafficLightBlockEntity.SLOT_LIGHT_STRAIGHT -> TrafficLightBlockEntity.SLOT_LIGHT_RIGHT;
            default -> TrafficLightBlockEntity.SLOT_EMPTY;
        };
        be.setSlot(i, next);
        // 只更新**被点的那一格**对应的按钮：它按屏幕位置存，倒序时位置 = n-1-i
        int slotPos = slotReverse ? (length - 1 - i) : i;
        if (slotPos >= 0 && slotPos < slotButtons.size()) {
            slotButtons.get(slotPos).setMessage(Component.literal(slotSymbol(i)));
        }
        // 同样只改本地，退出时统一提交
    }

    /** 按钮上显示什么：空 / 全 / ← / ↑ / → */
    private String slotSymbol(int i) {
        TrafficLightBlockEntity be = be();
        int kind = be != null ? be.getSlot(i) : TrafficLightBlockEntity.SLOT_EMPTY;
        return switch (kind) {
            case TrafficLightBlockEntity.SLOT_LIGHT_FULL -> "§f全";
            case TrafficLightBlockEntity.SLOT_LIGHT_LEFT -> "§e←";
            case TrafficLightBlockEntity.SLOT_LIGHT_STRAIGHT -> "§a↑";
            case TrafficLightBlockEntity.SLOT_LIGHT_RIGHT -> "§b→";
            case TrafficLightBlockEntity.SLOT_SIGN -> "§d牌";
            default -> "§8·";
        };
    }

    /** 按当前长度算出「整根横杆刚好塞满画面」的机位 */
    private void computeTarget() {
        int facing = facing();
        double[] dir = TrafficLightBlockEntity.armDir(facing);
        double cx = pos.getX() + 0.5;
        double cz = pos.getZ() + 0.5;
        double armY = pos.getY() + TrafficLightBlockEntity.ARM_Y;

        // 横杆中点（从主杆表面起算）
        double midT = TrafficLightBlockEntity.POLE_RADIUS + length * 0.5;
        double mx = cx + dir[0] * midT;
        double mz = cz + dir[1] * midT;

        // 横杆法向；站玩家这一侧，转身最小
        double nx = -dir[1], nz = dir[0];
        Vec3 eye = (minecraft != null && minecraft.player != null)
                ? minecraft.player.getEyePosition(1f)
                : new Vec3(cx, armY, cz);
        if ((eye.x - mx) * nx + (eye.z - mz) * nz < 0) {
            nx = -nx;
            nz = -nz;
        }

        // 距离：竖直 FOV 换算成水平半视角，横杆整根和下方车道都要装进画面。
        // 两个方向各算一次取大的 —— 只按水平算的话，FOV 一窄垂直方向就会把杆头切掉。
        double aspect = (double) this.width / Math.max(1, this.height);
        double tanHalfV = Math.tan(Math.toRadians(CameraRig.PREVIEW_FOV * 0.5));
        double tanHalfH = tanHalfV * aspect;
        double needH = length * 0.5 + 1.9;      // 横杆半长 + 主杆那侧 + 余量
        double needV = 3.4;                     // 灯箱高度 + 下方一段车道
        double dist = Math.max(needH / Math.max(0.10, tanHalfH),
                needV / Math.max(0.10, tanHalfV)) * 1.15;

        double camY = armY + 2.20;             // 正前方偏上，能俯视到下面的车道
        double px = mx + nx * dist;
        double pz = mz + nz * dist;

        // 看向横杆下方 1.2 格：横杆落在画面中上部，下半屏留给地面车道线，
        // 这样才对得出「哪一格正对哪条车道」
        double lookY = armY - 1.20;
        double dx = mx - px, dz = mz - pz;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(camY - lookY, horiz));

        targetEye = new Vec3(px, camY, pz);
        targetYaw = yaw;
        targetPitch = pitch;
    }

    private void step(int delta) {
        int next = Mth.clamp(length + delta, TrafficLightBlockEntity.MIN_ARM,
                TrafficLightBlockEntity.MAX_ARM);
        if (next == length) return;
        length = next;

        // 只改本地：退出界面时一次性提交给服务端（逐个操作发包会在丢包时写下半截状态）
        TrafficLightBlockEntity be = be();
        if (be != null) be.setArmLength(length);

        computeTarget();
        if (targetEye != null) {
            CameraRig.retarget(targetEye, targetYaw, targetPitch);
        }
        rebuildSlotButtons();
        // 按钮重建了，鼠标正压着的那一格编号可能变了 → 强制下一帧重新判定并重新取景
        hoveredSlot = -1;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 悬浮某一格 → 镜头对直那一格；移开 → 回到「整根横杆」的整体取景。
        // 只在悬停目标发生变化时动相机（理由见 hoveredSlot 字段上的注释）。
        int hs = hoveredSlotAt(mouseX, mouseY);
        if (hs != hoveredSlot) {
            hoveredSlot = hs;
            if (hs >= 0) {
                focusSlot(hs);
            } else {
                computeTarget();
                if (targetEye != null) {
                    CameraRig.retarget(targetEye, targetYaw, targetPitch);
                }
            }
        }

        // 只压一层很淡的暗角：世界必须看得清，不然没法对着下面车道调灯位
        g.fillGradient(0, 0, this.width, this.height, 0x30000000, 0x60000000);

        super.render(g, mouseX, mouseY, partialTick);

        int cx = this.width / 2;
        g.drawCenteredString(this.font, "§f横杆长度  §b" + length + " §7格", cx, 30, 0xFFFFFF);
        g.drawCenteredString(this.font,
                "§7每 1 格可以挂一个红绿灯或交通标志 —— 初始是一条光横杆",
                cx, 48, 0xAAAAAA);
        g.drawCenteredString(this.font,
                hoveredSlot >= 0
                        ? "§e正在对直第 " + (hoveredSlot + 1) + " 格 §7—— 点一下切换挂件，移开鼠标回到全景"
                        : "§8点下面的格子按钮切换挂件：§8· 空 → 全灯 → 左转 → 直行 → 右转"
                                + "　§8（悬浮某一格会把镜头对直它）",
                cx, this.height - 132, 0x808080);
        g.drawCenteredString(this.font,
                "§8FOV " + (int) CameraRig.PREVIEW_FOV
                        + " · 镜头随长度实时重新取景 · Esc 退出",
                cx, this.height - 146, 0x808080);
    }

    /** 不暂停世界：暂停会停 tick，镜头缓动一顿一顿的 */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        // 退出时把这一轮的全部改动一次性交给服务端：
        //   横杆长度 + 每一格挂什么 + 这次的镜头位姿（下次打开同一个杆直接回到这里）
        TrafficLightBlockEntity tbe = be();
        if (tbe != null) {
            tbe.setArmLength(length);
            int[] slots = new int[length];
            for (int i = 0; i < length; i++) slots[i] = tbe.getSlot(i);
            if (targetEye != null) {
                tbe.setPreviewCam(targetEye.x, targetEye.y, targetEye.z, targetYaw, targetPitch);
            }
            try {
                com.hzy.lupai.Lupai.LOG.info("[lupai] 提交信号杆 pos={} 长度={} 挂件={}",
                        pos, length, java.util.Arrays.toString(slots));
                ArmNet.CHANNEL.sendToServer(new ArmNet.SaveAll(pos, length, slots,
                        targetEye != null ? targetEye.x : 0.0,
                        targetEye != null ? targetEye.y : 0.0,
                        targetEye != null ? targetEye.z : 0.0,
                        targetYaw, targetPitch));
            } catch (Throwable t) {
                com.hzy.lupai.Lupai.LOG.warn("[lupai] 保存信号杆失败", t);
            }
        }
        // 退出也走缓动：镜头自己飞回玩家眼睛
        CameraRig.leave();
        super.onClose();
    }
}
