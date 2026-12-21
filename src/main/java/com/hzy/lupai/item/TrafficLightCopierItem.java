package com.hzy.lupai.item;

import com.hzy.lupai.block.ModBlocks;
import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.net.PosterNet;
import com.hzy.lupai.block.GantryBlock;
import com.hzy.lupai.block.GantryBlockEntity;
import com.hzy.lupai.block.TrafficLightBlock;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
  * 灯杆复制工具。
  * <p>
  * 右键灯杆 → 取走它的全部配置（横杆长度、每格挂件、朝向、方向图、手填的路名）。
  * 右键其他方块 → 在点击面的相邻位置摆一根一模一样的灯杆。
  * <p>
  * 关键取舍：手动数据照搬，自动数据不搬。
  * 玩家自己填的路名（roadManual=true）会复制过去；
  * 自动按位置算出来的路名不复制，新灯杆到新位置重新取 ——
  * 否则把 A 路口的路名搬到 B 路口，牌子上的字就是错的。
  * <p>
  * 取到数据后物品图标会变（ItemProperties 的 loaded 谓词 + model overrides），
  * 一眼能看出「这个工具里有没有货」。
 */
public class TrafficLightCopierItem extends Item {

    /** 物品 NBT 里存复制数据的 key */
    public static final String TAG_COPIED = "Copied";
    /** 旧存档缺省按交通灯杆处理。 */
    public static final String TAG_KIND = "CopiedKind";
    public static final String KIND_LIGHT = "light";
    public static final String KIND_GANTRY = "gantry";
    private static final String KIND_LAMP = "ad_lamp";

    public TrafficLightCopierItem(Properties props) {
        super(props);
    }

    /** 工具里有没有取到灯杆（只认服务端写进来的复合标签） */
    public static boolean hasCopied(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(TAG_COPIED, Tag.TAG_COMPOUND);
    }

    /**
      * 悬浮说明。
      * <p>
      * 这个工具的操作方式和扳手完全不一样（扳手要潜行才重置，这个潜行是清空），
      * 而两者在创造栏里挨着放、图标都是金属工具，光看名字分不出谁是谁 ——
      * 不给说明的话玩家第一次必然拿错、或者拿对了也不知道该点左右哪儿。
      * <p>
      * 最后一行是当前状态（已装填 / 空），比只看图标更明确：
      * 图标在深色材质上差别不明显，文字一眼就能看清有没有货。
     */
    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tips, TooltipFlag flag) {
        tips.add(Component.translatable("tooltip.lupai.traffic_light_copier.copy")
                .withStyle(ChatFormatting.GRAY));
        tips.add(Component.translatable("tooltip.lupai.traffic_light_copier.place")
                .withStyle(ChatFormatting.DARK_GRAY));
        tips.add(Component.translatable("tooltip.lupai.traffic_light_copier.ad").withStyle(ChatFormatting.GRAY));
        tips.add(Component.translatable("tooltip.lupai.traffic_light_copier.clear")
                .withStyle(ChatFormatting.DARK_GRAY));
        if (hasLamp(stack)) {
            CompoundTag data = stack.getTag().getCompound(TAG_COPIED);
            tips.add(Component.translatable("block.lupai." + data.getString("LampId"))
                    .append(data.getBoolean("AdHidden") ? " · 已隐藏广告牌" : " · 显示广告牌").withStyle(ChatFormatting.AQUA));
        } else if (hasCopied(stack)) {
            tips.add(Component.translatable("tooltip.lupai.traffic_light_copier.loaded")
                    .withStyle(ChatFormatting.AQUA));
        } else {
            tips.add(Component.translatable("tooltip.lupai.traffic_light_copier.empty")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static boolean hasLamp(ItemStack stack) {
        return hasCopied(stack) && KIND_LAMP.equals(stack.getTag().getString(TAG_KIND));
    }

    private static boolean canUseLamp(ServerPlayer sp, BlockPos pos) {
        Level level = sp.serverLevel();
        return !sp.isSpectator() && sp.mayBuild() && level.isInWorldBounds(pos) && level.isLoaded(pos)
                && level.getWorldBorder().isWithinBounds(pos) && sp.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) <= 24 * 24
                && level.mayInteract(sp, pos) && sp.mayInteract(level, pos);
    }

    private static void clear(Player player, ItemStack stack) {
        boolean loaded = hasCopied(stack);
        stack.removeTagKey(TAG_COPIED);
        stack.removeTagKey(TAG_KIND);
        player.inventoryMenu.broadcastChanges();
        player.containerMenu.broadcastChanges();
        player.displayClientMessage(Component.literal(loaded ? "§e已清除复制数据" : "§7工具里没有数据"), true);
    }

    private static InteractionResult lampAction(Level level, Player player, ItemStack stack, BlockPos clicked) {
        BlockPos pos = SignWrenchItem.findAdLamp(level, player, clicked);
        if (pos == null) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.FAIL;
        if (sp.isShiftKeyDown()) {
            clear(sp, stack);
        } else if (!canUseLamp(sp, pos) || !(level.getBlockEntity(pos) instanceof CityLampBlockEntity lamp)
                || !CityLampSpec.isAd(lamp.lampId())) {
            sp.displayClientMessage(Component.literal("§e这里不能操作广告路灯"), true);
        } else if (hasLamp(stack)) {
            applyLamp(sp, stack, pos, null);
        } else {
            CompoundTag data = new CompoundTag();
            data.putString("LampId", lamp.lampId());
            data.putString("PosterName", lamp.getPosterName());
            data.putBoolean("AdHidden", lamp.isAdHidden());
            stack.getOrCreateTag().put(TAG_COPIED, data);
            stack.getOrCreateTag().putString(TAG_KIND, KIND_LAMP);
            sp.inventoryMenu.broadcastChanges();
            sp.containerMenu.broadcastChanges();
            sp.displayClientMessage(Component.literal("§b已复制路灯 · 右击地面放同款，右击广告灯贴配置，潜行右击清空"), true);
        }
        return InteractionResult.CONSUME;
    }

    // 有朝向才放新灯；已有灯只接收广告配置，不能用物品里的任意 NBT 覆盖方块实体。
    private static void applyLamp(ServerPlayer sp, ItemStack stack, BlockPos pos, Direction facing) {
        CompoundTag data = stack.getTag().getCompound(TAG_COPIED);
        String id = data.getString("LampId"), photo = data.getString("PosterName");
        if (!CityLampSpec.isAd(id) || !data.contains("PosterName", Tag.TAG_STRING) || !data.contains("AdHidden", Tag.TAG_BYTE)
                || !PosterNet.validCopiedPoster(photo)) {
            sp.displayClientMessage(Component.literal("§e复制数据无效或原图已缺失，请重新取样"), true);
            return;
        }
        Level level = sp.serverLevel();
        if (facing != null) {
            int index = java.util.Arrays.asList(ModBlocks.CITY_LAMP_IDS).indexOf(id);
            if (index < 0) return;
            BlockState state = ModBlocks.CITY_LAMP_BLOCKS.get(index).get().defaultBlockState().setValue(CityLampBlock.FACING, facing);
            if (!level.getBlockState(pos).canBeReplaced() || !state.canSurvive(level, pos)
                    || !level.isUnobstructed(state, pos, net.minecraft.world.phys.shapes.CollisionContext.empty())
                    || !level.setBlockAndUpdate(pos, state)) {
                sp.displayClientMessage(Component.literal("§e灯座位置被占用"), true);
                return;
            }
            state.getBlock().setPlacedBy(level, pos, state, sp, stack);
        }
        if (level.getBlockEntity(pos) instanceof CityLampBlockEntity lamp && CityLampSpec.isAd(lamp.lampId())) {
            PosterNet.applyCopiedPoster(sp, lamp, photo, data.getBoolean("AdHidden"));
            sp.displayClientMessage(Component.literal(facing == null ? "§b广告配置已粘贴 · 灯款和朝向不变" : "§b已放置同款广告路灯"), true);
        }
    }

    @Override public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
        return lampAction(ctx.getLevel(), ctx.getPlayer(), stack, ctx.getClickedPos());
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        return new InteractionResultHolder<>(lampAction(level, player, stack, null), stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        ItemStack stack = ctx.getItemInHand();
        Player player = ctx.getPlayer();

        // 诊断：确认物品的 useOn 到底有没有被执行。
        // 以前这里一条日志都没在游戏日志里出现过，说明方法压根没被调用 ——
        // 病根不在本方法内部，而在 TrafficLightBlock.use() 抢先返回 CONSUME 把右键吃掉了
        // （见那个方法开头的「让路」注释）。这条日志放在 isClientSide 判断之前，
        // 这样客户端/服务端、有没有真的生效，都能在日志里一眼看出。
        com.hzy.lupai.Lupai.LOG.info("[copier] useOn 入口 side={} pos={} face={} player={} 物品={}",
                level.isClientSide ? "client" : "server", pos.toShortString(), ctx.getClickedFace(),
                player == null ? "null" : player.getName().getString(),
                stack.getItem().getDescriptionId());

        // 客户端一律返回 PASS，绝不能返回 SUCCESS。
        // Minecraft 的 MultiPlayerGameMode.useItemOn 只在 consumesAction()==false 时才把
        // 这次点击发给服务端 —— SUCCESS 属于 consumesAction()，于是「客户端处理完就到此为止」：
        // 服务端从不执行 useOn（不放置、也不写真正的 NBT），客户端那份 NBT 也回不来。
        // 以前客户端还往自己 stack 里写了个 boolean 标记，看起来「有货」，实际服务端是空的。
        // 现在客户端只做「继续原版流程」这一件事，真正的判定和写入全在服务端，
        // 服务端写完后用 broadcastChanges() 同步回来，图标才会变成「已装填」。
        if (level.isClientSide) {
            return InteractionResult.PASS;
        }

        // 0) 潜行 + 右键 → 清空工具里复制的内容
        // 放在最前面：潜行点在灯杆上也应该是「清除」，而不是又复制一遍。
        if (player != null && player.isShiftKeyDown()) {
            clear(player, stack);
            return InteractionResult.SUCCESS;
        }

        // 1) 点在灯杆上 → 复制
        // 用方块状态判断「是不是灯杆」，不要用 BlockEntity：
        // 客户端那边的 BE 不一定同步到位，用 BE 判断会出现「点了没反应」。
        BlockState clicked = level.getBlockState(pos);
        if (clicked.getBlock() instanceof CityLampBlock) {
            if (player != null) player.displayClientMessage(Component.literal("§7只有带可编辑广告牌的路灯可以复制"), true);
            return InteractionResult.CONSUME;
        }
        boolean isLight = clicked.getBlock() == ModBlocks.TRAFFIC_LIGHT.get();
        boolean isGantry = clicked.getBlock() == ModBlocks.GANTRY.get();
        com.hzy.lupai.Lupai.LOG.info("[copier] useOn pos={} 服务端 shift={} 点中灯杆={} BE={} stackHasCopied={}",
                pos, player != null && player.isShiftKeyDown(), isLight,
                level.getBlockEntity(pos) == null ? "null" : level.getBlockEntity(pos).getClass().getSimpleName(),
                hasCopied(stack));
        // 1b) 点在龙门架上 → 复制龙门架全部槽位配置（臂长/每槽类型/尺寸/图片/出口编号/位置）
        if (isGantry) {
            if (!(level.getBlockEntity(pos) instanceof GantryBlockEntity gbe)) {
                return InteractionResult.PASS;
            }
            CompoundTag copied = gbe.saveWithoutMetadata();
            CompoundTag root = stack.getOrCreateTag();
            root.put(TAG_COPIED, copied);
            root.putString(TAG_KIND, KIND_GANTRY);
            int gslots = 0;
            int gn = Math.min(GantryBlockEntity.MAX_SLOTS, gbe.getArmLength());
            for (int i = 0; i < gn; i++) if (gbe.getKind(i) != GantryBlockEntity.KIND_EMPTY) gslots++;
            if (player != null) {
                player.displayClientMessage(Component.literal(
                                "§b已复制龙门架 §7横杆 " + gbe.getArmLength() + " 格、挂件 " + gslots + " 个")
                        .withStyle(ChatFormatting.WHITE), true);
            }
            if (player instanceof ServerPlayer sp) {
                sp.inventoryMenu.broadcastChanges();
                sp.containerMenu.broadcastChanges();
            }
            return InteractionResult.SUCCESS;
        }
        if (isLight) {
            if (!(level.getBlockEntity(pos) instanceof TrafficLightBlockEntity tbe)) {
                return InteractionResult.PASS;
            }
            CompoundTag copied = snapshot(tbe);
            CompoundTag root = stack.getOrCreateTag();
            root.put(TAG_COPIED, copied);
            root.putString(TAG_KIND, KIND_LIGHT);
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
            // 服务端改完立刻把物品同步回客户端：图标变「已装填」，再点地面就不会被拦
            if (player instanceof ServerPlayer sp) {
                sp.inventoryMenu.broadcastChanges();
                sp.containerMenu.broadcastChanges();
            }
            return InteractionResult.SUCCESS;
        }

        // 2) 点在其他方块 → 在相邻位置放置
        CompoundTag tag = stack.getTag();
        CompoundTag copied = tag != null && tag.contains(TAG_COPIED, Tag.TAG_COMPOUND)
                ? tag.getCompound(TAG_COPIED) : null;
        if (copied == null || copied.isEmpty()) {
            if (player != null) {
                player.displayClientMessage(
                        Component.literal("§e请先右击灯杆、广告路灯或龙门架复制配置"), true);
            }
            return InteractionResult.PASS;
        }

        BlockPos target = pos.relative(ctx.getClickedFace());
        boolean replaceable = level.getBlockState(target).canBeReplaced();
        com.hzy.lupai.Lupai.LOG.info("[copier] 尝试放置 target={} 可替换={}", target, replaceable);
        if (!replaceable) return InteractionResult.PASS;

        // 朝向跟着「这次怎么摆」走，和正常放置完全一致
        // （TrafficLightBlock.getStateForPlacement: FACING = 玩家水平朝向的反方向），
        // 不再沿用复制源那根杆的朝向 —— 从别的路口复制过来时朝向本来就该按当前位置定。
        Direction dir = ctx.getHorizontalDirection().getOpposite();
        if (hasLamp(stack)) {
            if (player instanceof ServerPlayer sp && canUseLamp(sp, target) && sp.mayUseItemAt(target, ctx.getClickedFace(), stack))
                applyLamp(sp, stack, target, dir);
            return InteractionResult.SUCCESS;
        }
        if (KIND_GANTRY.equals(tag.getString(TAG_KIND))) {
            placeGantry(level, target, copied, dir, player);
            return InteractionResult.SUCCESS;
        }
        place(level, target, copied, dir, player);
        return InteractionResult.SUCCESS;
    }

    /** 在目标位置摆一座龙门架并灌入复制来的槽位配置（朝向按当前位置，不沿用复制源） */
    private static void placeGantry(Level level, BlockPos target, CompoundTag d, Direction dir, Player player) {
        BlockState state = ModBlocks.GANTRY.get().defaultBlockState()
                .setValue(GantryBlock.FACING, dir);
        level.setBlockAndUpdate(target, state);
        if (level.getBlockEntity(target) instanceof GantryBlockEntity gbe) {
            gbe.load(d.copy());
            gbe.sync();
        }
        if (player != null) {
            player.displayClientMessage(
                    Component.literal("§b龙门架已摆放 §7（朝向按当前位置，槽位配置照搬）"), true);
        }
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
        // 横式灯箱（horizontal）以前漏了：复制横灯过去会变回竖灯
        d.putBoolean("Horizontal", tbe.isHorizontal());
        d.putString("DirImage", tbe.getDirImage());
        d.putBoolean("RoadManual", tbe.isRoadManual());
        // 只有手动填过的路名才搬过去；自动路名留空，新灯杆自己按位置重新算
        if (tbe.isRoadManual()) {
            d.putString("RoadCn", tbe.getRoadCn());
            d.putString("RoadEn", tbe.getRoadEn());
        }
        return d;
    }

    /** 在目标位置摆一根灯杆并灌入数据 */
    private static void place(Level level, BlockPos target, CompoundTag d, Direction dir, Player player) {
        BlockState state = ModBlocks.TRAFFIC_LIGHT.get().defaultBlockState()
                .setValue(TrafficLightBlock.FACING, dir);
        level.setBlockAndUpdate(target, state);
        if (level.getBlockEntity(target) instanceof TrafficLightBlockEntity tbe) {
            tbe.setArmLength(d.contains("ArmLength") ? d.getInt("ArmLength") : tbe.getArmLength());
            int[] slots = d.getIntArray("Slots");
            for (int i = 0; i < slots.length; i++) tbe.setSlot(i, slots[i]);
            tbe.setDirImage(d.getString("DirImage"));
            tbe.setHorizontal(d.getBoolean("Horizontal"));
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
