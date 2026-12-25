package com.hzy.lupai.road;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
  * 道路测绘工具：道路编辑流程的纯物品载体。
  *
  * <p>输入由客户端监听 Forge 的交互事件并分发，物品自己不发送任何交互包。
  * 这里只负责阻止工具变成武器/镐子：不能开始或推进挖掘，不能攻击生物，
  * 右键方块时在原版方块交互之前截停（不开门、不按按钮、不打开容器），
  * 右键空气也不产生任何动作。行为全部在双端保持无状态，不改物品 NBT。</p>
 */
public class RoadToolItem extends Item {

    public RoadToolItem(Properties properties) {
        super(properties);
    }

    /** 左键点方块时不进入破坏流程。 */
    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    /** 即便绕过上面的入口，也永远没有挖掘进度（不会把任何方块挖破）。 */
    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        return 0.0F;
    }

    /** 左键实体时不挥出伤害；返回 true 表示取消这次攻击。 */
    @Override
    public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
        return true;
    }

    /**
      * Forge 在调用物品 useOn 与原版 Block.use 之前先问这里。
      * CONSUME 表示已处理但不需要挥臂，服务端因此不会继续触发门、按钮、箱子等原版副作用。
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        return InteractionResult.CONSUME;
    }

    /** 直接调用物品的右键方块入口时同样截停，不让原版方块交互接手。 */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        return InteractionResult.CONSUME;
    }

    /** 右键空气不做事、不发包、不修改物品。 */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return InteractionResultHolder.pass(player.getItemInHand(hand));
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.lupai.road_tool.curved").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.lupai.road_tool.corners").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.lupai.road_tool.pick").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.lupai.road_tool.route").withStyle(ChatFormatting.DARK_GRAY));
    }
}
