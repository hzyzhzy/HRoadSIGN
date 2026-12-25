package com.hzy.lupai.item;

import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.DecorBlock;
import com.hzy.lupai.block.FestivalPoleBlock;
import com.hzy.lupai.block.GantryBlock;
import com.hzy.lupai.block.HighwayInfoScreenBlock;
import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.block.TrafficLightBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 道路标牌物品：右键各类灯杆/龙门架/信息屏时固定叠放到该方块正上方一格，
 * 其它情况保持普通 BlockItem 的点击面邻格放置。
 */
public class RoadSignItem extends BlockItem {
    public RoadSignItem(Block block, Properties props) { super(block, props); }

    public static boolean isSupportedHost(BlockState state) {
        Block b = state.getBlock();
        return b instanceof GantryBlock || b instanceof HighwayInfoScreenBlock || b instanceof TrafficLightBlock
                || b instanceof CityLampBlock || b instanceof FestivalPoleBlock
                || b instanceof DecorBlock d && "street_lamp".equals(d.getModelId());
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (isSupportedHost(ctx.getLevel().getBlockState(ctx.getClickedPos()))) {
            BlockHitResult up = new BlockHitResult(ctx.getClickLocation(), Direction.UP, ctx.getClickedPos(), ctx.isInside());
            return super.useOn(new UseOnContext(ctx.getLevel(), ctx.getPlayer(), ctx.getHand(), ctx.getItemInHand(), up));
        }
        return super.useOn(ctx);
    }
}
