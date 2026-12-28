package com.hzy.lupai.item;

import com.hzy.lupai.block.CityLampSpec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/** 路灯批量摆放工具：右键目标位置打开设置界面，服务端按配置成排摆放。 */
public class LampPlacerItem extends Item {
    public LampPlacerItem(Properties props) { super(props); }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null || player.isSpectator()) return InteractionResult.PASS;
        if (level.isClientSide) {
            var slot=com.hzy.lupai.road.RoadGeometry.target(level,ctx.getClickedPos());
            BlockPos anchor = slot != null || com.hzy.lupai.road.RoadSurfaces.originalState(level,ctx.getClickedPos()) != null
                    ? ctx.getClickedPos() : ctx.getClickedPos().relative(ctx.getClickedFace());
            Direction travel = player.getDirection();
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> com.hzy.lupai.client.LampPlacerScreen.open(anchor, travel));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        return onItemUseFirst(ctx.getItemInHand(), ctx);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return InteractionResultHolder.pass(player.getItemInHand(hand));
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tips, TooltipFlag flag) {
        tips.add(Component.literal("右击要摆放的位置：打开路灯批量摆放设置").withStyle(ChatFormatting.GRAY));
        tips.add(Component.literal("支持选择款式、灯头方向、间距、清理包围盒与广告图").withStyle(ChatFormatting.DARK_GRAY));
        tips.add(Component.literal("右击弯路沿当前路段布灯；普通地面沿面向方向摆放").withStyle(ChatFormatting.DARK_GRAY));
    }
}
