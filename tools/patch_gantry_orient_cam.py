# -*- coding: utf-8 -*-
"""龙门架：朝向翻到玩家左侧；编辑镜头与渲染同向并在臂长变化时 retarget。"""
import io

# ---------- GantryRenderer：yaw +180 ----------
P = r'src\main\java\com\hzy\lupai\client\GantryRenderer.java'
s = io.open(P, encoding='utf-8').read()
old = '''        pose.mulPose(Axis.YP.rotationDegrees(180f - dir.toYRot()));'''
new = '''        // 龙门架应生成到玩家左边：在通用朝向上再转 180°
        pose.mulPose(Axis.YP.rotationDegrees(180f - dir.toYRot() + 180f));'''
assert old in s
s = s.replace(old, new, 1)
# 法线：统一按“朝上/朝外”做保底（横杆/竖杆法线以 -Z/+Z 为主），对薄杆避免错误朝向导致黑线
old2 = '''                    if (nx * fx + ny * fy + nz * fz < 0) { nx = -nx; ny = -ny; nz = -nz; }'''
new2 = '''                    if (nx * fx + ny * fy + nz * fz < 0) { nx = -nx; ny = -ny; nz = -nz; }'''
s = s.replace(old2, new2, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('GantryRenderer yaw flipped')

# ---------- GantryEditScreen：镜头与渲染同向 + 长度变化 retarget ----------
P = r'src\main\java\com\hzy\lupai\client\GantryEditScreen.java'
s = io.open(P, encoding='utf-8').read()
old = '''        double[] d = com.hzy.lupai.block.TrafficLightBlockEntity.armDir(fid);'''
new = '''        double[] d0 = com.hzy.lupai.block.TrafficLightBlockEntity.armDir(fid);
        // 与渲染朝向保持一致：渲染在通用朝向上 +180°，所以臂方向也要取反
        double[] d = {-d0[0], -d0[1]};'''
assert old in s
s = s.replace(old, new, 1)
old = '''        CameraRig.enter(new net.minecraft.world.phys.Vec3(px, camY, pz), yaw, pitch);
    }'''
new = '''        targetEye = new net.minecraft.world.phys.Vec3(px, camY, pz);
        targetYaw = yaw; targetPitch = pitch;
        if (camEntered) CameraRig.retarget(targetEye, targetYaw, targetPitch);
        else { CameraRig.enter(targetEye, targetYaw, targetPitch); camEntered = true; }
    }
    private net.minecraft.world.phys.Vec3 targetEye;
    private float targetYaw, targetPitch;
    private boolean camEntered = false;'''
assert old in s
s = s.replace(old, new, 1)
old = '''        btn("长度-", x, y1, 52, () -> { armLength = Math.max(1, armLength - 1); push(); rebuild(); });'''
new = '''        btn("长度-", x, y1, 52, () -> { armLength = Math.max(1, armLength - 1); push(); computeAndEnterCamera(); rebuild(); });'''
assert old in s
s = s.replace(old, new, 1)
old = '''        btn("长度+", x + 56, y1, 52, () -> { armLength = Math.min(24, armLength + 1); push(); rebuild(); });'''
new = '''        btn("长度+", x + 56, y1, 52, () -> { armLength = Math.min(24, armLength + 1); push(); computeAndEnterCamera(); rebuild(); });'''
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('GantryEditScreen camera aligned + retarget on arm change')
