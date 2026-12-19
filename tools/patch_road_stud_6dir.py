# -*- coding: utf-8 -*-
"""road_stud 改为 RoadStudBlock（6 向）；DecorRenderer 支持 6 向摆放；blockstate 6 朝向。"""
import io, json

# ---------- ModBlocks ----------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
old = '''                if (id.startsWith("fishbone")) p = p.noCollission();   // 鱼骨线：无碰撞
                return new DecorBlock(p, id);'''
new = '''                if (id.startsWith("fishbone")) p = p.noCollission();   // 鱼骨线：无碰撞
                if ("road_stud".equals(id)) return new RoadStudBlock(p);  // 道钉：可贴顶/侧/底面，6 向
                return new DecorBlock(p, id);'''
assert old in s
s = s.replace(old, new, 1)
io.open(P, 'w', encoding='utf-8').write(s)
print('ModBlocks: road_stud → RoadStudBlock')

# ---------- DecorRenderer ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'RoadStudBlock' not in s:
    old = '''        BlockState st = be.getBlockState();
        if (!(st.getBlock() instanceof DecorBlock db)) return;'''
    new = '''        BlockState st = be.getBlockState();
        if (st.getBlock() instanceof com.hzy.lupai.block.RoadStudBlock) {
            // 发光道钉：按 FACING（贴着的面）摆正——上/下/东南西北 6 向
            ObjModel m = model("road_stud");
            if (m == null) return;
            Direction face = st.getValue(com.hzy.lupai.block.RoadStudBlock.FACING);
            pose.pushPose();
            switch (face) {
                case UP -> pose.translate(0.5, 0.0, 0.5);
                case DOWN -> { pose.translate(0.5, 1.0, 0.5); pose.mulPose(Axis.XP.rotationDegrees(180f)); }
                case NORTH -> { pose.translate(0.5, 0.5, 1.0); pose.mulPose(Axis.XP.rotationDegrees(-90f)); }
                case SOUTH -> { pose.translate(0.5, 0.5, 0.0); pose.mulPose(Axis.XP.rotationDegrees(90f)); }
                case EAST -> { pose.translate(0.0, 0.5, 0.5); pose.mulPose(Axis.ZP.rotationDegrees(-90f)); }
                case WEST -> { pose.translate(1.0, 0.5, 0.5); pose.mulPose(Axis.ZP.rotationDegrees(90f)); }
            }
            m.render(pose, buf, 1.0f, light, mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS : tex("road_stud"));
            m.renderEmissiveOverlay(pose, buf, 1.0f, mat -> "m_lens".equals(mat) ? ROAD_STUD_LENS_E : null);
            pose.popPose();
            return;
        }
        if (!(st.getBlock() instanceof DecorBlock db)) return;'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: RoadStudBlock 6 向渲染已加')
else:
    print('DecorRenderer: 已有 RoadStudBlock 分支')

# ---------- blockstate json ----------
ROOT = r'src\main\resources\assets\lupai'
bs = {'variants': {'facing=' + f: {'model': 'lupai:block/decor/road_stud'}
                   for f in ('up', 'down', 'north', 'south', 'east', 'west')}}
json.dump(bs, open(ROOT + r'\blockstates\road_stud.json', 'w'), indent=2)
print('blockstates/road_stud.json → 6 朝向')
