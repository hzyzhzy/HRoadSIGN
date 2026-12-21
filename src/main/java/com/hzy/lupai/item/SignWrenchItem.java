package com.hzy.lupai.item;

import com.hzy.lupai.block.ISignTool;
import com.hzy.lupai.block.CityLampBlock;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.cache.SignCache;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;

import java.util.List;

/**
  * 路牌扳手：右击路牌切换主题；潜行右击重置并清除缓存。
  * <p>
  * 主题切换逻辑抽成了静态方法，这样 MTR 的工具（轨道刷等）也能复用同一套行为。
 */
public class SignWrenchItem extends Item implements ISignTool {

    /** 内置主题（顺序即切换顺序），第一个是默认 */
    public static final String[] THEMES = {"classic", "dark", "light"};

    public SignWrenchItem(Properties props) {
        super(props);
    }

    // 静态行为（可被任意工具复用）

    /** 切换到下一个主题；返回 true 表示已处理 */
    public static boolean cycleTheme(Player player, Level level, BlockPos pos, SignBlockEntity be) {
        if (be == null) return false;
        String cur = be.getTheme();
        int idx = 0;
        for (int i = 0; i < THEMES.length; i++) {
            if (THEMES[i].equals(cur)) {
                idx = i;
                break;
            }
        }
        String next = THEMES[(idx + 1) % THEMES.length];
        if (!level.isClientSide) {
            be.setTheme(next);
            be.setCacheKey("");     // 主题变了 → 牌面重画
            be.sync();
            if (player != null) {
                player.displayClientMessage(
                        Component.literal("路牌主题 → " + next).withStyle(ChatFormatting.AQUA), true);
            }
        }
        return true;
    }

    /** 重置为默认主题并删除该牌的缓存文件 */
    public static boolean resetTheme(Player player, Level level, BlockPos pos, SignBlockEntity be) {
        if (be == null) return false;
        if (!level.isClientSide) {
            String old = be.getCacheKey();
            be.setTheme("classic");
            be.setCacheKey("");
            be.sync();
            if (old != null && !old.isEmpty()) {
                try {
                    SignCache.pathFor(old).toFile().delete();
                } catch (Exception ignored) {
                }
            }
            if (player != null) {
                player.displayClientMessage(
                        Component.literal("路牌已重置为默认主题，缓存已清除")
                                .withStyle(ChatFormatting.YELLOW), true);
            }
        }
        return true;
    }

    // ISignTool

    @Override
    public boolean onUseOnSign(ItemStack stack, Player player, Level level, BlockPos pos,
                               SignBlockEntity be) {
        return cycleTheme(player, level, pos, be);
    }

    @Override
    public boolean onShiftUseOnSign(ItemStack stack, Player player, Level level, BlockPos pos,
                                    SignBlockEntity be) {
        return resetTheme(player, level, pos, be);
    }

    static BlockPos findAdLamp(Level level, Player player, BlockPos clicked) {
        if (player == null || player.isSpectator()) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 end = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(24)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)).getLocation();
        BlockPos target = null;
        double nearest = Double.MAX_VALUE;
        if (clicked != null && level.getBlockEntity(clicked) instanceof CityLampBlockEntity lamp
                && CityLampSpec.isAd(lamp.lampId())) target = clicked;
        // 挂屏没有对应的世界方块，只遍历视线附近已经加载的区块，不因扳手加载地形。
        AABB range = new AABB(eye, end).inflate(3);
        for (int cx = (int)Math.floor(range.minX / 16); cx <= (int)Math.floor(range.maxX / 16); cx++) {
            for (int cz = (int)Math.floor(range.minZ / 16); cz <= (int)Math.floor(range.maxZ / 16); cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (var be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof CityLampBlockEntity lamp) || lamp.isRemoved() || !CityLampSpec.isAd(lamp.lampId())) continue;
                    BlockPos pos = lamp.getBlockPos();
                    if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 24 * 24) continue;
                    var panel = CityLampSpec.panel(lamp.lampId());
                    var facing = lamp.getBlockState().getValue(CityLampBlock.FACING);
                    int dx = facing.getStepZ(), dz = -facing.getStepX();
                    Vec3 base = Vec3.atBottomCenterOf(pos);
                    Vec3 center = base.add(dx * panel.x(), panel.y(), dz * panel.x());
                    double width = panel.width() + .21, depth = .34;
                    AABB face = AABB.ofSize(center, dx != 0 ? width : depth, panel.height() + .25, dz != 0 ? width : depth);
                    var hit = lamp.isAdHidden() ? java.util.Optional.<Vec3>empty() : face.clip(eye, end);
                    var pole = AABB.ofSize(base.add(0, 6, 0), .38, 12, .38).clip(eye, end);
                    double distance = Math.min(hit.map(eye::distanceToSqr).orElse(Double.MAX_VALUE),
                            pole.map(eye::distanceToSqr).orElse(Double.MAX_VALUE));
                    if (distance < nearest) {
                        nearest = distance;
                        target = pos;
                    }
                }
            }
        }
        return target == null ? null : target.immutable();
    }

    private static boolean editLamp(Level level, Player player, BlockPos clicked) {
        BlockPos pos = findAdLamp(level, player, clicked);
        if (pos == null) return false;
        if (level.isClientSide) net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                () -> () -> com.hzy.lupai.client.PosterSelectScreen.openLamp(pos));
        return true;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Level level = context.getLevel();
        return editLamp(level, context.getPlayer(), context.getClickedPos())
                ? InteractionResult.sidedSuccess(level.isClientSide) : InteractionResult.PASS;
    }

    /**
      * 对着空气右键：牌面比方块本身高得多，点牌面时射线打在空气上，
      * 这里补一条「找视线里最近的海报牌换图」，这样对着牌面右键也能用。
     */
    @Override
    public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level, Player player,
                                                                     net.minecraft.world.InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (editLamp(level, player, null)) return net.minecraft.world.InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        if (!level.isClientSide) {
            SignBlockEntity sbe = SignBlock.findNearbyPoster(level, player, 24);
            if (sbe != null) {
                SignBlock.cyclePoster(player, sbe, player.isShiftKeyDown() ? -1 : 1);
                return net.minecraft.world.InteractionResultHolder.success(stack);
            }
        }
        return net.minecraft.world.InteractionResultHolder.pass(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tips, TooltipFlag flag) {
        tips.add(Component.literal("右击路牌：切换主题").withStyle(ChatFormatting.GRAY));
        tips.add(Component.literal("右击广告路灯或挂屏：更换图片或编辑广告").withStyle(ChatFormatting.GRAY));
        tips.add(Component.literal("潜行右击：重置并清除缓存").withStyle(ChatFormatting.DARK_GRAY));
        tips.add(Component.literal("海报牌：右击下一张图 / 潜行右击上一张")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
