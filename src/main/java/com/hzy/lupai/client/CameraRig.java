package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;

/**
 * 编辑横杆时接管镜头：把相机飞到信号杆正前方偏上，FOV 固定 50。
 * <p>
 * <b>为什么不用传送玩家</b>：改玩家坐标会被服务端判定成作弊并拉回，
 * 而且第一人称的眼位每帧都重算。这里只改「本帧的相机」——
 * 在 {@code ComputeCameraAngles} 里直接覆写 {@link Camera} 的位置与朝向，
 * 世界照常渲染，玩家实体一步没动。
 * <p>
 * 所有位移/转角都走 {@link #easeInOutCubic}，进出编辑界面、每次增减横杆都是缓动，不会瞬移。
 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CameraRig {

    /**
     * 不聚焦时的竖直 FOV —— 80° 广角。
     * <p>
     * 广角能在一根长横杆离得很近时把它整根塞进画面，站得近也不切头。
     * 聚焦某一格时反而收到 {@code ArmEditScreen.DOLLY_FOV}（30°）做长焦特写：
     * 视野变窄 + 镜头推近，那一格被明显放大，背景被压平。方向是反的，别套 dolly zoom 的公式。
     */
    public static final float PREVIEW_FOV = 80f;

    /** 进入 / 退出编辑的缓动时长 */
    private static final long ENTER_MS = 750L;
    private static final long LEAVE_MS = 500L;
    /** 增减横杆后重新取景的缓动时长（短一些，操作要跟手） */
    private static final long RETARGET_MS = 420L;

    private static boolean active = false;
    private static boolean leaving = false;

    private static long t0 = 0L;
    private static long durMs = ENTER_MS;

    private static Vec3 fromPos, toPos, curPos;
    private static float fromYaw, toYaw, curYaw;
    private static float fromPitch, toPitch, curPitch;
    private static float fromFov = 70f, toFov = PREVIEW_FOV, curFov = PREVIEW_FOV;
    /**
     * 进预览前的 FOV 设置值，退出时还原。
     * <p>
     * 只靠 {@code ComputeFov} 事件压不住 —— 装了 Oculus/Iris 之后投影矩阵是光影自己算的，
     * 那个事件根本不参与（实测画面还是原来的广角）。这里直接把 {@code options.fov} 改掉，
     * 事件那道保留当双保险。
     */
    private static int origFov = -1;

    /** Camera.position（SRG f_90552_）：每帧被 setup 覆盖成玩家眼位，这里再改回预览位置 */
    private static final java.lang.reflect.Field CAM_POS;

    static {
        java.lang.reflect.Field f = null;
        try {
            f = net.minecraftforge.fml.util.ObfuscationReflectionHelper
                    .findField(Camera.class, "f_90552_");
            f.setAccessible(true);
        } catch (Throwable t) {
            Lupai.LOG.error("[lupai] 拿不到 Camera.position 字段，横杆编辑将无法移动镜头", t);
        }
        CAM_POS = f;
    }

    private CameraRig() {
    }

    // ------------------------------------------------------------------ 对外

    /** 进入预览：从玩家当前视角缓动到给定位置与朝向 */
    public static void enter(Vec3 eye, float yaw, float pitch) {
        enter(eye, yaw, pitch, PREVIEW_FOV);
    }

    /**
     * 进入预览，并指定目标 FOV。
     * <p>
     * 多这个参数是为了<b>希区柯克变焦</b>（dolly zoom）：镜头推近的同时把 FOV 拉大，
     * 主体在画面里大小基本不变，而背景因为透视剧烈变化整个「撑开」。
     */
    public static void enter(Vec3 eye, float yaw, float pitch, float fov) {
        Minecraft mc = Minecraft.getInstance();
        Camera cam = mc.gameRenderer.getMainCamera();
        if (origFov < 0) origFov = mc.options.fov().get();
        // ⚠ 起点不能无脑用 cam.getPosition()：上一次退出编辑的缓动要 500ms，
        //   如果玩家在这段时间里又打开了另一根杆的编辑界面，相机此刻还停在旧杆那里 ——
        //   新预览从旧杆位置滑过来，看起来就是「一进去对着另一根杆，动下鼠标才回来」。
        //   只要还在退出缓动里，起点就改用玩家真实眼位。
        Vec3 from;
        if (leaving || !active) {
            Entity e = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
            from = e != null ? e.getEyePosition(1f) : cam.getPosition();
        } else {
            from = cam.getPosition();
        }
        fromPos = from;
        fromYaw = cam.getYRot();
        fromPitch = cam.getXRot();
        fromFov = mc.options.fov().get();
        curPos = fromPos;
        curYaw = fromYaw;
        curPitch = fromPitch;
        curFov = fromFov;
        toPos = eye;
        toYaw = yaw;
        toPitch = pitch;
        toFov = fov;
        t0 = now();
        durMs = ENTER_MS;
        active = true;
        leaving = false;
    }

    /** 已经在预览里、只是换了取景（增减横杆） */
    public static void retarget(Vec3 eye, float yaw, float pitch) {
        retarget(eye, yaw, pitch, PREVIEW_FOV);
    }

    /** 换取景并指定目标 FOV（希区柯克变焦） */
    public static void retarget(Vec3 eye, float yaw, float pitch, float fov) {
        if (!active) {
            enter(eye, yaw, pitch, fov);
            return;
        }
        fromPos = curPos != null ? curPos : eye;
        fromYaw = curYaw;
        fromPitch = curPitch;
        fromFov = curFov;
        toPos = eye;
        toYaw = yaw;
        toPitch = pitch;
        toFov = fov;
        t0 = now();
        durMs = RETARGET_MS;
        leaving = false;
    }

    /** 退出预览：缓动回玩家真实眼位与视角，FOV 也缓动回设置值 */
    public static void leave() {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        Entity e = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
        if (e == null) {
            active = false;
            curPos = null;
            return;
        }
        fromPos = curPos != null ? curPos : e.getEyePosition(1f);
        fromYaw = curYaw;
        fromPitch = curPitch;
        fromFov = curFov;
        toPos = e.getEyePosition(1f);
        toYaw = e.getYRot();
        toPitch = e.getXRot();
        toFov = origFov > 0 ? origFov : mc.options.fov().get();
        t0 = now();
        durMs = LEAVE_MS;
        leaving = true;
    }

    public static boolean isActive() {
        return active;
    }

    /** 兜底驱动：就算视口事件没派发到（界面遮罩/光影），退出缓动也会在 500ms 后完成、active 归位。 */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && active) tick();
    }

    // ------------------------------------------------------------------ 事件

    @SubscribeEvent
    public static void onAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!active) return;
        tick();
        if (curPos != null && CAM_POS != null) {
            try {
                CAM_POS.set(event.getCamera(), curPos);
            } catch (Throwable t) {
                Lupai.LOG.error("[lupai] 写 Camera.position 失败", t);
            }
        }
        event.setYaw(curYaw);
        event.setPitch(curPitch);
        // 这条是真正压住 FOV 的路：光影不走 ComputeFov，但都读 options.fov
        applyFovOption();
    }

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        if (!active) return;
        tick();
        applyFovOption();
        event.setFOV(curFov);
    }

    /** 把 FOV 设置值压到当前缓动值；只在变化时写，避免每帧触发回调 */
    private static void applyFovOption() {
        Minecraft mc = Minecraft.getInstance();
        int want = Math.round(curFov);
        if (mc.options.fov().get() != want) {
            mc.options.fov().set(want);
        }
    }

    // ------------------------------------------------------------------ 缓动

    private static void tick() {
        if (!active) return;
        float raw = durMs <= 0L ? 1f : Math.min(1f, (now() - t0) / (float) durMs);
        float k = easeInOutCubic(raw);

        Vec3 a = fromPos != null ? fromPos : toPos;
        Vec3 b = toPos != null ? toPos : a;
        if (a != null && b != null) curPos = a.lerp(b, k);
        curYaw = lerpAngle(fromYaw, toYaw, k);
        curPitch = fromPitch + (toPitch - fromPitch) * k;
        curFov = fromFov + (toFov - fromFov) * k;

        if (raw >= 1f && leaving) {
            // 已经回到玩家视角，彻底交还相机
            active = false;
            leaving = false;
            curPos = null;
            // 把 FOV 设置值还原（预览期间被压成 50，不还原会留在玩家设置里）
            if (origFov > 0) {
                Minecraft.getInstance().options.fov().set(origFov);
                origFov = -1;
            }
        }
    }

    /** 非线性缓动：两头慢中间快 */
    private static float easeInOutCubic(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return t < 0.5f
                ? 4f * t * t * t
                : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
    }

    /** 角度插值走最短方向，避免从 170° 转到 -170° 时绕一大圈 */
    private static float lerpAngle(float a, float b, float k) {
        float d = (b - a) % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return a + d * k;
    }

    private static long now() {
        return System.currentTimeMillis();
    }
}
