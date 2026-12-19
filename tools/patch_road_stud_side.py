# -*- coding: utf-8 -*-
"""道钉：侧面（水平面法线）时只允许灯面朝前后（水平），不出现朝上/朝下的档位。"""
import io

P = r'src\main\java\com\hzy\lupai\block\RoadStudBlock.java'
s = io.open(P, encoding='utf-8').read()
old = '''        Direction face = ctx.getClickedFace();
        float yaw = ctx.getPlayer() != null ? ctx.getPlayer().getYRot() : 0f;
        int r = Math.floorMod(Math.round(yaw / 90f), 4);   // 玩家 yaw：0=南 90=西 180=北 270=东
        return defaultBlockState().setValue(FACING, face).setValue(ROT, r);'''
new = '''        Direction face = ctx.getClickedFace();
        int r;
        if (face.getAxis().isVertical()) {
            // 顶面 / 底面：灯面朝玩家（水平方向任意，按玩家 yaw 选）
            float yaw = ctx.getPlayer() != null ? ctx.getPlayer().getYRot() : 0f;
            r = Math.floorMod(Math.round(yaw / 90f), 4);
        } else {
            // 侧面：只允许灯面朝前后（水平），不允许朝上/下：
            //   朝北/朝南的墙：只有 rot=1(灯面朝东) / rot=3(灯面朝西) 是水平的
            //   朝东/朝西的墙：只有 rot=0(灯面朝南) / rot=2(灯面朝北) 是水平的
            double bx = ctx.getClickedPos().getX() + 0.5, bz = ctx.getClickedPos().getZ() + 0.5;
            net.minecraft.world.entity.player.Player pl = ctx.getPlayer();
            double px = pl != null ? pl.getX() : bx, pz = pl != null ? pl.getZ() : bz;
            if (face == Direction.NORTH || face == Direction.SOUTH) {
                r = (px >= bx) ? 1 : 3;      // 玩家在东侧 → 灯面朝东；西侧 → 朝西
            } else {
                r = (pz >= bz) ? 0 : 2;      // 玩家在南侧 → 灯面朝南；北侧 → 朝北
            }
        }
        return defaultBlockState().setValue(FACING, face).setValue(ROT, r);'''
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('RoadStudBlock: 侧面只允许水平灯面档位')
