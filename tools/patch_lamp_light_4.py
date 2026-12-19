# -*- coding: utf-8 -*-
"""路灯光源：2 个灯头位置 → 4 个并散开（沿灯臂方向在地面层铺开）。"""
import io

P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()

old = '''    /** 路灯两侧灯头中心的模型局部坐标（来自 ludeng1.obj 的 glow 材质包围盒） */
    private static final float[][] LAMP_HEADS = {{-3.42f, 13.2f, -0.03f}, {3.42f, 13.2f, -0.03f}};'''
new = '''    /**
     * 路灯光源方块的放置点（模型局部坐标，y=0 即灯所在那一层的地面）。
     * 4 个四处散开：沿灯臂方向 x = -3.4 / -1.15 / +1.15 / +3.4，把地面照亮得更均匀。
     */
    private static final float[][] LAMP_HEADS = {
            {-3.4f, 0f, 0.5f}, {-1.15f, 0f, 0.5f}, {1.15f, 0f, 0.5f}, {3.4f, 0f, 0.5f}};'''
assert old in s, 'LAMP_HEADS 锚点未匹配'
s = s.replace(old, new, 1)

old = '''        BlockPos[] out = new BlockPos[2];
        for (int i = 0; i < 2; i++) {
            float lx = LAMP_HEADS[i][0], ly = LAMP_HEADS[i][1], lz = LAMP_HEADS[i][2];'''
new = '''        BlockPos[] out = new BlockPos[LAMP_HEADS.length];
        for (int i = 0; i < LAMP_HEADS.length; i++) {
            float lx = LAMP_HEADS[i][0], ly = LAMP_HEADS[i][1], lz = LAMP_HEADS[i][2] - 0.5f;'''
assert old in s, 'lampLightPositions 锚点未匹配'
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('路灯光源改为 4 个散开')
