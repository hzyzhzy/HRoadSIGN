# -*- coding: utf-8 -*-
"""线形诱导标：扳手交互（DecorBlock.use）、客户端界面入口、渲染角度。"""
import io

# ---------- DecorBlock.use ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
if 'openChevronEdit' not in s:
    idx = s.rstrip().rfind('}')
    use = '''
    // ------------------------------------------------------------------ 线形诱导标：扳手调节旋转角度

    @Override
    public net.minecraft.world.InteractionResult use(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                                                    net.minecraft.world.entity.player.Player player,
                                                    net.minecraft.world.InteractionHand hand,
                                                    net.minecraft.world.phys.BlockHitResult hit) {
        if (!modelId.startsWith("chevron")) return super.use(state, level, pos, player, hand, hit);
        net.minecraft.world.item.ItemStack held = player.getItemInHand(hand);
        boolean holdsTool = held.getItem() instanceof ISignTool || SignBlock.isMtrTool(held);
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof DecorBlockEntity dbe)) return net.minecraft.world.InteractionResult.PASS;
        if (!holdsTool) {
            if (!level.isClientSide) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "§b线形诱导标 §7角度 " + Math.round(dbe.getAngle()) + "° §8（手持扳手右击调节角度）"), true);
            }
            return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.isClientSide) {
            if (!player.isShiftKeyDown()) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.hzy.lupai.client.ClientScreens.openChevronEdit(pos));
            }
        } else if (player.isShiftKeyDown()) {
            dbe.setAngle(0f);
            dbe.sync();
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("线形诱导标角度已重置为 0°")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW), true);
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }
}
'''
    s = s[:idx].rstrip() + '\n' + use
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorBlock: use() 已加')

# ---------- ClientScreens ----------
P = r'src\main\java\com\hzy\lupai\client\ClientScreens.java'
s = io.open(P, encoding='utf-8').read()
if 'openChevronEdit' not in s:
    idx = s.rstrip().rfind('}')
    add = '''
    /** 线形诱导标的旋转角度调节（手持扳手右击） */
    public static void openChevronEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new ChevronAngleEditScreen(pos));
    }
}
'''
    s = s[:idx].rstrip() + '\n' + add
    io.open(P, 'w', encoding='utf-8').write(s)
    print('ClientScreens: openChevronEdit 已加')

# ---------- DecorRenderer: 应用角度 ----------
P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'getAngle' not in s:
    old = '''        float sc = SCALE.getOrDefault(id, 1f);
        if (sc != 1f) pose.scale(sc, sc, sc);'''
    new = '''        float sc = SCALE.getOrDefault(id, 1f);
        if (sc != 1f) pose.scale(sc, sc, sc);
        if (db.isChevron()) {
            // 绕杆脚固定点的竖直轴旋转：模型导入时已把杆脚底部中心拉到局部原点 (0,0,0)，
            // 这里 translate(0.5,0,0.5) 之后原点就在方块中心 (0.5,0,0.5) = 杆脚固定点
            pose.mulPose(Axis.YP.rotationDegrees(be.getAngle()));
        }'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: 角度旋转已加')

# ---------- DecorBlock: isChevron ----------
P = r'src\main\java\com\hzy\lupai\block\DecorBlock.java'
s = io.open(P, encoding='utf-8').read()
if 'isChevron' not in s:
    old = '''    public boolean isMarking() {
        return modelId.startsWith("fishbone");
    }'''
    new = '''    public boolean isMarking() {
        return modelId.startsWith("fishbone");
    }

    public boolean isChevron() {
        return modelId.startsWith("chevron");
    }'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorBlock: isChevron 已加')

# ---------- Lupai.java 注册网络 ----------
P = r'src\main\java\com\hzy\lupai\Lupai.java'
s = io.open(P, encoding='utf-8').read()
if 'ChevronNet.register' not in s:
    old = '        com.hzy.lupai.net.InfoScreenNet.register();'
    new = old + '\n        com.hzy.lupai.net.ChevronNet.register();'
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('Lupai: ChevronNet 已注册')
