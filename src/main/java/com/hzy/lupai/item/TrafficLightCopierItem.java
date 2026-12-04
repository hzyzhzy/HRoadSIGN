package com.hzy.lupai.item;

import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.block.TrafficLightBlock;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 灯杆复制工具。
 * <p>
 * <b>右键灯杆</b> → 取走它的全部配置（横杆长度、每格挂件、朝向、方向图、<b>手填的路名</b>）。<br>
 * <b>右键其他方块</b> → 在点击面的相邻位置摆一根一模一样的灯杆。
 * <p>
 * <b>关键取舍</b>：<b>手动数据照搬，自动数据不搬</b>。
 * 玩家自己填的路名（{@code roadManual=true}）会复制过去；
 * 自动按位置算出来的路名<b>不复制</b>，新灯杆到新位置重新取 ——
 * 否则把 A 路口的路名搬到 B 路口，牌子上的字就是错的。
 * <p>
 * 取到数据后物品图标会变（{@code ItemProperties} 的 {@code loaded} 谓词 + model overrides），
 * 一眼能看出「这个工具里有没有货」。
 */
public class TrafficLightCopierItem extends Item {

    /** 物品 NBT 里存复制数据的 key */
    public static final String TAG_COPIED = "Copied";

    public TrafficLightCopierItem(Properties props) {
        super(props);
    }

    /** 工具里有没有取到灯杆 */
    public static boolean hasCopied(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(TAG_COPIED);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        ItemStack stack = ctx.getItemInHand();
        Player player = ctx.getPlayer();

        // 诊断：确认 useOn 到底有没有被调用、点到的方块实体是什么
        com.hzy.lupai.Lupai.LOG.info("[lupai] 复制工具 useOn pos={} 客户端={} be={}",
                pos, level.isClientSide, level.getBlockEntity(pos));

        // ---- 1) 点在灯杆上 → 复制
        // ⚠ 用方块状态判断「是不是灯杆」，不要用 BlockEntity：
        //   客户端那边的 BE 不一定同步到位，用 BE 判断会出现「点了没反应」。
        BlockState clicked = level.getBlockState(pos);
        if (clicked.getBlock() == ModBlocks.TRAFFIC_LIGHT.get()) {
            if (level.isClientSide) {
                // 客户端必须往<b>自己这份 stack</b> 里也写一个「已取到」标记。
                // 服务端改物品 NBT 不会自动回到客户端，之前只有服务端有货，
                // 客户端点地面时判定成「还没复制」，于是永远提示「先去点一下灯杆」。
                stack.getOrCreateTag().putBoolean(TAG_COPIED, true);
                return InteractionResult.SUCCESS;
            }
            if (!(level.getBlockEntity(pos) instanceof TrafficLightBlockEntity tbe)) {
                return InteractionResult.PASS;
            }
            CompoundTag copied = snapshot(tbe);
            stack.getOrCreateTag().put(TAG_COPIED, copied);
            int slots = 0;
            for (int i = 0; i < tbe.getArmLength(); i++) {
                if (tbe.getSlot(i) != TrafficLightBlockEntity.SLOT_EMPTY) slots++;
            }
            if (player != null) {
                player.displayClientMessage(Component.literal(
                                "§b已复制灯杆 §7横杆 " + tbe.getArmLength() + " 格、挂件 " + slots + " 个"
                                        + (tbe.isRoadManual() ? "、路名（手动）" : "、路名将自动重取"))
                        .withStyle(ChatFormatting.WHITE), true);
            }
            // 服务端改完立刻同步给客户端：图标变「已装填」，后面点地面也不会再被拦
            if (player instanceof ServerPlayer sp) {
                sp.inventoryMenu.broadcastChanges();
                sp.containerMenu.broadcastChanges();
            }
            return InteractionResult.SUCCESS;
        }

        // ---- 2) 点在其他方块 → 在相邻位置放置
        if (level.isClientSide) {
            // 客户端只负责决定「要不要把这次点击交给服务端」，实际放置由服务端执行
            return hasCopied(stack) ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        CompoundTag tag = stack.getTag();
        CompoundTag copied = tag == null ? null : tag.getCompound(TAG_COPIED);
        if (copied == null || copied.isEmpty()) {
            if (player != null) {
                player.displayClientMessage(
                        Component.literal("§e先用这个工具右键一个灯杆，取到数据再来放置"), true);
            }
            return InteractionResult.PASS;
        }

        BlockPos target = pos.relative(ctx.getClickedFace());
        if (!level.getBlockState(target).canBeReplaced()) return InteractionResult.PASS;

        place(level, target, copied, player);
        return InteractionResult.SUCCESS;
    }

    /** 把一块灯杆的可复制部分打包（自动路名不打包） */
    private static CompoundTag snapshot(TrafficLightBlockEntity tbe) {
        CompoundTag d = new CompoundTag();
        d.putInt("ArmLength", tbe.getArmLength());
        int n = tbe.getArmLength();
        int[] slots = new int[n];
        for (int i = 0; i < n; i++) slots[i] = tbe.getSlot(i);
        d.putIntArray("Slots", slots);
        d.putInt("Facing", tbe.getFacing());
        d.putString("DirImage", tbe.getDirImage());
        d.putBoolean("RoadManual", tbe.isRoadManual());
        // ⚠ 只有手动填过的路名才搬过去；自动路名留空，新灯杆自己按位置重新算
        if (tbe.isRoadManual()) {
            d.putString("RoadCn", tbe.getRoadCn());
            d.putString("RoadEn", tbe.getRoadEn());
        }
        return d;
    }

    /** 在目标位置摆一根灯杆并灌入数据 */
    private static void place(Level level, BlockPos target, CompoundTag d, Player player) {
        Direction dir = switch (d.getInt("Facing") & 3) {
            case 1 -> Direction.EAST;
            case 2 -> Direction.SOUTH;
            case 3 -> Direction.WEST;
            default -> Direction.NORTH;
        };
        BlockState state = ModBlocks.TRAFFIC_LIGHT.get().defaultBlockState()
                .setValue(TrafficLightBlock.FACING, dir);
        level.setBlockAndUpdate(target, state);
        if (level.getBlockEntity(target) instanceof TrafficLightBlockEntity tbe) {
            tbe.setArmLength(d.contains("ArmLength") ? d.getInt("ArmLength") : tbe.getArmLength());
            int[] slots = d.getIntArray("Slots");
            for (int i = 0; i < slots.length; i++) tbe.setSlot(i, slots[i]);
            tbe.setDirImage(d.getString("DirImage"));
            tbe.setRoadManual(d.getBoolean("RoadManual"));
            if (d.getBoolean("RoadManual")) {
                tbe.setRoadCn(d.getString("RoadCn"));
                tbe.setRoadEn(d.getString("RoadEn"));
            } else {
                // 自动路名：清空，等下一次渲染/编辑按新位置算
                tbe.setRoadCn("");
                tbe.setRoadEn("");
            }
            tbe.sync();
        }
        if (player != null) {
            player.displayClientMessage(
                    Component.literal("§b灯杆已摆放 §7（自动路名会按新位置重新获取）"), true);
        }
    }
}
