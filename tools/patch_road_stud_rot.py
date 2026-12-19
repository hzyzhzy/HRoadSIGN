# -*- coding: utf-8 -*-
"""道钉：加 ROT 属性（绕所贴面的法线旋转，0..3 每档 90°），放置时按玩家朝向 → 灯面朝玩家。"""
import io, json

# ---------- RoadStudBlock ----------
P = r'src\main\java\com\hzy\lupai\block\RoadStudBlock.java'
s = io.open(P, encoding='utf-8').read()
if 'ROT' not in s:
    s = s.replace('''    public static final DirectionProperty FACING = BlockStateProperties.FACING;''',
                  '''    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    /** 绕所贴面的法线旋转（每档 90°），放置时按玩家朝向选，让灯面朝玩家 */
    public static final net.minecraft.world.level.block.state.properties.IntegerProperty ROT =
            net.minecraft.world.level.block.state.properties.IntegerProperty.create("rot", 0, 3);''')
    s = s.replace('''        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP));''',
                  '''        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(ROT, 0));''')
    s = s.replace('''        b.add(FACING);''', '''        b.add(FACING);
        b.add(ROT);''')
    s = s.replace('''        return defaultBlockState().setValue(FACING, ctx.getClickedFace());''',
                  '''        Direction face = ctx.getClickedFace();
        float yaw = ctx.getPlayer() != null ? ctx.getPlayer().getYRot() : 0f;
        int r = Math.floorMod(Math.round(yaw / 90f), 4);   // 玩家 yaw：0=南 90=西 180=北 270=东
        return defaultBlockState().setValue(FACING, face).setValue(ROT, r);''')
    io.open(P, 'w', encoding='utf-8').write(s)
    print('RoadStudBlock: ROT 已加')
else:
    print('RoadStudBlock: 已有 ROT')

# ---------- DecorRenderer：应用 ROT ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'RoadStudBlock.ROT' not in s:
    old = '''                case WEST -> { pose.translate(1.0, 0.5, 0.5); pose.mulPose(Axis.ZP.rotationDegrees(90f)); }
            }'''
    new = '''                case WEST -> { pose.translate(1.0, 0.5, 0.5); pose.mulPose(Axis.ZP.rotationDegrees(90f)); }
            }
            // 绕所贴面的法线（模型局部 Y 轴）旋转：按放置时的玩家朝向
            pose.mulPose(Axis.YP.rotationDegrees(st.getValue(com.hzy.lupai.block.RoadStudBlock.ROT) * 90f));'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: 道钉 ROT 旋转已加')

# ---------- blockstate json: 6 × 4 ----------
ROOT = r'src\main\resources\assets\lupai'
bs = {'variants': {}}
for f in ('up', 'down', 'north', 'south', 'east', 'west'):
    for r in range(4):
        bs['variants']['facing=%s,rot=%d' % (f, r)] = {'model': 'lupai:block/decor/road_stud'}
json.dump(bs, open(ROOT + r'\blockstates\road_stud.json', 'w'), indent=2)
print('blockstates/road_stud.json → 24 变体')
