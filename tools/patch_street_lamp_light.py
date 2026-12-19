# -*- coding: utf-8 -*-
"""路灯：灯头位置自动放/清 lamp_light 光源方块；ModBlocks 注册 lamp_light。"""
import io, json

# ---------- DecorBlock ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
if 'LAMP_LIGHT' not in s:
    old = '''    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {'''
    new = '''    // ------------------------------------------------------------------ 路灯：灯头位置的光源

    /** 路灯两侧灯头中心的模型局部坐标（来自 ludeng1.obj 的 glow 材质包围盒） */
    private static final float[][] LAMP_HEADS = {{-3.42f, 13.2f, -0.03f}, {3.42f, 13.2f, -0.03f}};

    /** 由路灯位置 + 朝向算出两个灯头所在的方块坐标 */
    public static BlockPos[] lampLightPositions(BlockPos pos, Direction facing) {
        BlockPos[] out = new BlockPos[2];
        for (int i = 0; i < 2; i++) {
            float lx = LAMP_HEADS[i][0], ly = LAMP_HEADS[i][1], lz = LAMP_HEADS[i][2];
            float wx, wz;
            switch (facing) {
                case NORTH -> { wx = lx; wz = lz; }
                case EAST -> { wx = -lz; wz = lx; }
                case SOUTH -> { wx = -lx; wz = -lz; }
                default -> { wx = lz; wz = -lx; }   // WEST
            }
            out[i] = new BlockPos(pos.getX() + (int) Math.floor(0.5f + wx),
                    pos.getY() + (int) Math.floor(ly),
                    pos.getZ() + (int) Math.floor(0.5f + wz));
        }
        return out;
    }

    private void placeLampLights(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
        for (BlockPos lp : lampLightPositions(pos, state.getValue(FACING))) {
            if (level.getBlockState(lp).isAir()) {
                level.setBlock(lp, ModBlocks.LAMP_LIGHT.get().defaultBlockState(), 3);
            }
        }
    }

    private void removeLampLights(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
        for (BlockPos lp : lampLightPositions(pos, state.getValue(FACING))) {
            if (level.getBlockState(lp).is(ModBlocks.LAMP_LIGHT.get())) {
                level.setBlock(lp, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    @Override
    public void setPlacedBy(net.minecraft.world.level.Level level, BlockPos pos, BlockState state,
                            @Nullable net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && "street_lamp".equals(modelId)) placeLampLights(level, pos, state);
    }

    @Override
    public void onRemove(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                         BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide && "street_lamp".equals(modelId)) {
            removeLampLights(level, pos, state);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorBlock: 路灯光源放置/清除逻辑已加')

# ---------- ModBlocks: 注册 LAMP_LIGHT ----------
P = r'src\main\java\com\hzy\lupai\block\ModBlocks.java'
s = io.open(P, encoding='utf-8').read()
if 'LAMP_LIGHT' not in s:
    anchor = '    /** 道路护栏/隔离设施 —— 和路牌分开的独立创造模式物品栏 */'
    add = '''    /** 路灯用的不可见光源方块（lightLevel 15），由 street_lamp 自动在灯头位置放置/清除；不给物品、不进物品栏 */
    public static final RegistryObject<Block> LAMP_LIGHT = BLOCKS.register("lamp_light",
            () -> new LampLightBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.NONE)
                    .strength(-1.0f, 3600000.0f)
                    .noOcclusion().noCollission().dynamicShape()
                    .lightLevel(st -> 15)));

'''
    assert anchor in s
    s = s.replace(anchor, add + anchor, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ModBlocks: 已注册 LAMP_LIGHT')

# ---------- lamp_light 的 blockstate/model（不渲染，只是为了不缺文件） ----------
ROOT = r'src\main\resources\assets\lupai'
json.dump({'variants': {'': {'model': 'lupai:block/lamp_light'}}},
          open(ROOT + r'\blockstates\lamp_light.json', 'w'), indent=2)
json.dump({'textures': {'particle': 'lupai:decor/ludeng1'}},
          open(ROOT + r'\models\block\lamp_light.json', 'w'), indent=2)
print('lamp_light 资源占位完成')
