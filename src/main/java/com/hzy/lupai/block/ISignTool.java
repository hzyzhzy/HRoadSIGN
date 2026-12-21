package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
  * 路牌交互工具接口。
  * <p>
  * 手持实现了本接口的物品右击路牌时，{@link SignBlock#use} 会把控制权交给该工具，
  * 由工具决定做什么（切换主题、改路名、重新绑定路口……）。
  * <p>
  * 这样以后加新工具（换主题 / 改内容 / 绑定调试）只需要新建一个 Item 实现本接口，
  * 不用改方块逻辑。
 */
public interface ISignTool {

    /**
      * 右击路牌方块时调用。
      *
      * @param stack  手持物品
      * @param player 玩家
      * @param level  当前世界（客户端与服务端都会被调用，需自行判断 isClientSide）
      * @param pos    路牌位置
      * @param be     路牌方块实体（可能为 null，防御性判空）
      * @return true 表示已处理（吞掉这次交互）
     */
    boolean onUseOnSign(ItemStack stack, Player player, Level level, BlockPos pos, SignBlockEntity be);

    /**
      * 潜行 + 右击时的行为（一般是「打开配置」或「还原默认」）。
      * 默认不做任何事，返回 false 让上层继续处理。
     */
    default boolean onShiftUseOnSign(ItemStack stack, Player player, Level level,
                                     BlockPos pos, SignBlockEntity be) {
        return false;
    }
}
