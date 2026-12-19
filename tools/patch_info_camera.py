# -*- coding: utf-8 -*-
"""信息屏编辑界面：复刻灯杆那套镜头动画（CameraRig enter/retarget/leave）。"""
import io

P = r'src\main\java\com\hzy\lupai\client\InfoScreenEditScreen.java'
s = io.open(P, encoding='utf-8').read()

if 'CameraRig' not in s:
    # import
    s = s.replace('import net.minecraft.network.chat.Component;',
                  'import net.minecraft.network.chat.Component;\nimport net.minecraft.world.phys.Vec3;')

    # fields
    old = '''    private EditBox pageBox;
    private boolean loaded = false;'''
    new = '''    private EditBox pageBox;
    private boolean loaded = false;

    // ---- 镜头（复刻灯杆编辑界面：CameraRig 缓动到杆正前方预览）
    private Vec3 targetEye;
    private float targetYaw;
    private float targetPitch;'''
    assert old in s, '字段锚点未匹配'
    s = s.replace(old, new, 1)

    # init: 首次进入时算镜头 + enter
    old = '''    @Override
    protected void init() {
        if (!loaded) {
            loadFromBe();
            loaded = true;
        }'''
    new = '''    @Override
    protected void init() {
        if (!loaded) {
            loadFromBe();
            loaded = true;
            computeTarget();
            if (targetEye != null) {
                CameraRig.enter(targetEye, targetYaw, targetPitch);
            }
        }'''
    assert old in s, 'init 锚点未匹配'
    s = s.replace(old, new, 1)

    # changeArm: 长度变了重算机位
    old = '''    private void changeArm(int d) {
        armLength = Math.max(HighwayInfoScreenBlockEntity.MIN_ARM,
                Math.min(HighwayInfoScreenBlockEntity.MAX_ARM, armLength + d));
    }'''
    new = '''    private void changeArm(int d) {
        int next = Math.max(HighwayInfoScreenBlockEntity.MIN_ARM,
                Math.min(HighwayInfoScreenBlockEntity.MAX_ARM, armLength + d));
        if (next == armLength) return;
        armLength = next;
        computeTarget();
        if (targetEye != null) {
            CameraRig.retarget(targetEye, targetYaw, targetPitch);
        }
    }

    /**
     * 按当前长度算出「整根横杆 + 屏幕刚好塞满画面」的机位（和灯杆编辑界面同一套算法）。
     */
    private void computeTarget() {
        net.minecraft.client.Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int facing = com.hzy.lupai.block.HighwayInfoScreenBlock.facingOf(mc.level.getBlockState(pos));
        double[] dir = com.hzy.lupai.block.TrafficLightBlockEntity.armDir(facing);
        double cx = pos.getX() + 0.5;
        double cz = pos.getZ() + 0.5;
        double armY = pos.getY() + com.hzy.lupai.client.HighwayInfoScreenRenderer.ARM_Y;

        double midT = 0.46 + armLength * 0.5;
        double mx = cx + dir[0] * midT;
        double mz = cz + dir[1] * midT;

        // 横杆法向；站玩家这一侧，转身最小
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
        double needV = 3.8;
        double dist = Math.max(needH / Math.max(0.10, tanHalfH),
                needV / Math.max(0.10, tanHalfV)) * 1.15;

        double camY = armY + 2.6;
        double px = mx + nx * dist;
        double pz = mz + nz * dist;

        double lookY = armY + 1.1;      // 看屏幕中部
        double dx = mx - px, dz = mz - pz;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(camY - lookY, horiz));

        targetEye = new Vec3(px, camY, pz);
        targetYaw = yaw;
        targetPitch = pitch;
    }'''
    assert old in s, 'changeArm 锚点未匹配'
    s = s.replace(old, new, 1)

    # onClose: leave rig
    old = '''    @Override
    public void onClose() {
        InfoScreenNet.CHANNEL.sendToServer(new InfoScreenNet.SaveAll(
                pos, armLength, anim, color, currentPage, pages));
        super.onClose();
    }'''
    new = '''    @Override
    public void onClose() {
        InfoScreenNet.CHANNEL.sendToServer(new InfoScreenNet.SaveAll(
                pos, armLength, anim, color, currentPage, pages));
        CameraRig.leave();
        super.onClose();
    }'''
    assert old in s, 'onClose 锚点未匹配'
    s = s.replace(old, new, 1)

    io.open(P, 'w', encoding='utf-8').write(s)
    print('InfoScreenEditScreen: 镜头动画已加')
else:
    print('InfoScreenEditScreen: 已有 CameraRig')
