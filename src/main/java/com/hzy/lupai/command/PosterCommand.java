package com.hzy.lupai.command;

import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.poster.PosterLibrary;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.event.RegisterCommandsEvent;

/**
 * {@code /lupai poster ...} —— 不改手持物品也能换海报牌的图，方便服里统一布景。
 * <p>
 * 目标牌取「玩家视线指着的牌」，找不到就取 24 格内视线最正的那一块。
 */
public final class PosterCommand {

    private PosterCommand() {
    }

    public static void register(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("lupai")
                .then(Commands.literal("poster")
                        .then(Commands.literal("next").executes(c -> cycle(c, 1)))
                        .then(Commands.literal("prev").executes(c -> cycle(c, -1)))
                        .then(Commands.literal("list").executes(PosterCommand::list))
                        .then(Commands.literal("text")
                                .then(Commands.argument("slot", StringArgumentType.word())
                                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                                .executes(PosterCommand::setText))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("file", StringArgumentType.greedyString())
                                        .executes(PosterCommand::set))))
                .then(Commands.literal("mtr").executes(PosterCommand::mtrStatus))
                .then(Commands.literal("signal").executes(PosterCommand::signalStatus))
                .then(Commands.literal("junction").executes(PosterCommand::junctionStatus)));
    }

    /**
     * {@code /lupai signal} —— 站在路口敲一下，直接看车流相位桥到底通没通。
     * <p>
     * 会打印：桥里有多少个路口、最近那个路口的坐标/距离/phases/offset/phaseEnds/轴方向，
     * 以及「按南北向判定出来的颜色」。哪一环断了当场就能看出来：
     * 桥是空的 → mixin 没写进来；距离太大 → 灯杆匹配不到路口；
     * 轴方向全空 → 读不到车道朝向；色=-1 → 匹配失败。
     */
    private static int signalStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer sp = src.getPlayer();
        if (sp == null) {
            src.sendSuccess(() -> Component.literal("§c需要在游戏内执行"), false);
            return 0;
        }
        double x = sp.getX();
        double z = sp.getZ();
        long t = sp.level().getGameTime();
        String ns = com.hzy.lupai.client.traffic.TrafficPulseSignals
                .dump(x, z, true, t);
        String ew = com.hzy.lupai.client.traffic.TrafficPulseSignals
                .dump(x, z, false, t);
        src.sendSuccess(() -> Component.literal("§e[lupai] 车流相位桥自检 @ ("
                + Math.round(x) + "," + Math.round(z) + ")"), false);
        src.sendSuccess(() -> Component.literal("  南北向: " + ns), false);
        src.sendSuccess(() -> Component.literal("  东西向: " + ew), false);
        src.sendSuccess(() -> Component.literal("  §6相位来源: §r"
                + com.hzy.lupai.data.TrafficPhaseCache.describe()), false);
        return 1;
    }

    /**
     * {@code /lupai junction} —— 查「牌子放在路口不自动填充」。
     * <p>
     * 列出 150 格内每个路口：坐标、生成了几块牌面、每块牌面的朝向和内容。
     * 如果那个路口<b>一条都没有</b>，说明它在 buildPanels 就被淘汰了（出口数不足 /
     * 每条腿都是「辅路」这种噪声段且穿透不到有名路）。
     */
    private static int junctionStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer sp = src.getPlayer();
        if (sp == null) {
            src.sendSuccess(() -> Component.literal("§c需要在游戏内执行"), false);
            return 0;
        }
        String dump = com.hzy.lupai.data.SignContent
                .dumpJunctions(sp.getX(), sp.getZ(), 150.0);
        src.sendSuccess(() -> Component.literal("§e[lupai] 路口自检 @ ("
                + Math.round(sp.getX()) + "," + Math.round(sp.getZ()) + ")"), false);
        for (String line : dump.split("\n")) {
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    /**
     * {@code /lupai mtr} —— 自检用。三件事：
     * <ol>
     *   <li>打印服务端灯表规模 / 其中几盏是红的 / 当前有几列车正被拦；</li>
     *   <li>主动触发 {@code mtr.data.Train} 和 {@code mtr.data.TrainServer} 的类加载，
     *       好让 debug.log 里出现 {@code Mixing ... into mtr.data.Train}；</li>
     *   <li><b>直接验证 mixin 到底注进去没有</b>：mixin 会把注入方法以 {@code lupai$xxx}
     *       的私有方法挂到目标类上，扫一遍 {@code getDeclaredMethods()} 就知道 ——
     *       不用去翻 debug.log，也不用猜。</li>
     * </ol>
     * 这一条是 2026-12-13 加的：之前 debug.log 里只有 {@code Preparing lupai-mtr.mixins.json (1)}、
     * 没有 {@code Mixing ...}，谁都说不清是「没注入」还是「目标类根本没加载」。
     */
    private static int mtrStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        int lights = com.hzy.lupai.mtr.MtrSignalRegistry.size();
        int reds = com.hzy.lupai.mtr.MtrSignalRegistry.redCount();
        int holding = com.hzy.lupai.mtr.MtrSignalRegistry.holdingCount();
        src.sendSuccess(() -> Component.literal("§e[lupai] MTR 自检"), false);
        src.sendSuccess(() -> Component.literal("  服务端登记的红绿灯: §b" + lights
                + "§r 盏（此刻红: §c" + reds + "§r，正被拦的列车: §b" + holding + "§r）"), false);
        src.sendSuccess(() -> Component.literal("  相位来源: §b"
                + com.hzy.lupai.data.TrafficPhaseCache.describe()), false);
        src.sendSuccess(() -> Component.literal("  因§b车厢数§r跳过: §b"
                + com.hzy.lupai.mtr.MtrSignalRegistry.multiCarSkipped() + "§r 辆（多节 = 轻轨/列车，不拦）"), false);
        src.sendSuccess(() -> Component.literal("  因§b高度差§r跳过: §b"
                + com.hzy.lupai.mtr.MtrSignalRegistry.heightSkipped() + "§r 次（|轨道Y-灯Y| > "
                + com.hzy.lupai.config.LupaiConfig.mtrMaxDy() + " 格）"), false);
        src.sendSuccess(() -> Component.literal("  占位表: §b"
                + com.hzy.lupai.mtr.MtrSignalRegistry.claimCount() + "§r 条（每条最长 10s 无条件释放）"), false);
        src.sendSuccess(() -> Component.literal("  精停链路(累计): §7"
                + com.hzy.lupai.mtr.MtrSignalRegistry.stopStats()), false);

        src.sendSuccess(() -> Component.literal("  " + probe("mtr.data.Train", "TrainStopLineMixin")), false);
        src.sendSuccess(() -> Component.literal("  " + probe("mtr.data.TrainServer", "TrainServerSignalMixin")), false);

        boolean en = com.hzy.lupai.config.LupaiConfig.mtrEnable();
        boolean precise = com.hzy.lupai.config.LupaiConfig.mtrPrecise();
        double perp = com.hzy.lupai.config.LupaiConfig.mtrPerp();
        double look = com.hzy.lupai.config.LupaiConfig.mtrLookahead();
        src.sendSuccess(() -> Component.literal("  配置: enable=§b" + en + "§r precise_stop=§b" + precise
                + "§r perp=§b" + perp + "§r lookahead=§b" + look), false);
        return 1;
    }

    /**
     * 加载目标类并检查它身上有没有本模组的注入方法。
     *
     * @param className  目标类
     * @param mixinShort 只用来拼给人看的名字
     */
    private static String probe(String className, String mixinShort) {
        try {
            Class<?> c = Class.forName(className, false, PosterCommand.class.getClassLoader());
            StringBuilder found = new StringBuilder();
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                // ⚠ 用 contains 不能用 startsWith：Mixin 给注入方法加了 handler$xxx$ 前缀，
                //   实际名字是 handler$zbc000$lupai$blockAtRedLight。踩过一次。
                String mn = m.getName();
                // ⚠ 别用 startsWith("lupai$")：Mixin 会给注入方法加 handler$xxx$ 前缀，
                //   实际可能是 handler$zbc000$lupai$blockAtRedLight。三个 token 都认。
                if (mn.contains("lupai") || mn.contains("blockAtRedLight") || mn.contains("planStopAtSignal")) {
                    if (found.length() > 0) found.append(',');
                    found.append(m.getName());
                }
            }
            if (found.length() == 0) {
                return className + ": §c未看到 lupai$ 注入方法 —— " + mixinShort + " 没挂上";
            }
            return className + ": §a已注入 §7(" + found + ")";
        } catch (Throwable t) {
            return className + ": §7未安装/加载失败（" + t.getClass().getSimpleName() + "）";
        }
    }

    /** 玩家视线指到的牌子；没指到就在 24 格内找视线最正的一块 */
    private static SignBlockEntity target(ServerPlayer sp) {
        HitResult hit = sp.pick(32.0, 0.0f, false);
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            var be = sp.level().getBlockEntity(bhr.getBlockPos());
            if (be instanceof SignBlockEntity sbe) return sbe;
        }
        Level level = sp.level();
        var eye = sp.getEyePosition();
        var look = sp.getViewVector(1.0f);
        SignBlockEntity best = null;
        double bestDot = 0.6;
        for (BlockPos p : BlockPos.betweenClosed(
                sp.blockPosition().offset(-24, -16, -24), sp.blockPosition().offset(24, 16, 24))) {
            if (!(level.getBlockEntity(p) instanceof SignBlockEntity sbe)) continue;
            if (!(level.getBlockState(p).getBlock() instanceof SignBlock sb)
                    || (sb.kind() != SignBlock.Kind.POSTER && sb.kind() != SignBlock.Kind.POSTER2)) continue;
            var d = new net.minecraft.world.phys.Vec3(p.getX() + 0.5, p.getY() + 5.0, p.getZ() + 0.5)
                    .subtract(eye);
            double len = d.length();
            if (len < 0.001) continue;
            double dot = d.scale(1 / len).dot(look);
            if (dot > bestDot) {
                bestDot = dot;
                best = sbe;
            }
        }
        return best;
    }

    /** /lupai sign text <slot> <文字>：直接改视线内那块牌的一个槽位（调试 / 布景用） */
    private static int setText(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer sp = ctx.getSource().getPlayerOrException();
        String slot = StringArgumentType.getString(ctx, "slot");
        String text = StringArgumentType.getString(ctx, "text");
        SignBlockEntity sbe = target(sp);
        if (sbe == null) {
            ctx.getSource().sendFailure(Component.literal("没找到路牌：看着它或者站近一点"));
            return 0;
        }
        sbe.setManualEdit(true);
        sbe.setCustomText(slot, text);
        sbe.setCacheKey("");
        sbe.sync();
        sp.displayClientMessage(Component.literal("§b写入 §f" + slot + " §7= §f[" + text + "]"), false);
        return 1;
    }

    private static int cycle(CommandContext<CommandSourceStack> ctx, int step) throws CommandSyntaxException {
        ServerPlayer sp = ctx.getSource().getPlayerOrException();
        SignBlockEntity sbe = target(sp);
        if (sbe == null) {
            ctx.getSource().sendFailure(Component.literal("没找到海报牌：看着它或者站近一点"));
            return 0;
        }
        if (step < 0) {
            SignBlock.cyclePosterBackward(sp, sbe);
        } else {
            SignBlock.cyclePosterForward(sp, sbe);
        }
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        var all = PosterLibrary.all();
        if (all.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal(
                    "图片库是空的：把 png/jpg 放进 config/lupai/posters/"));
            return 0;
        }
        StringBuilder sb = new StringBuilder("§b图片库 " + all.size() + " 张：§r");
        for (int i = 0; i < all.size(); i++) {
            if (i > 0) sb.append("§7, §r");
            sb.append(all.get(i).fileName);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return all.size();
    }

    private static int set(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer sp = ctx.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "file");
        var entry = PosterLibrary.byName(name);
        if (entry == null) {
            ctx.getSource().sendFailure(Component.literal("没有这张图：" + name));
            return 0;
        }
        SignBlockEntity sbe = target(sp);
        if (sbe == null) {
            ctx.getSource().sendFailure(Component.literal("没找到海报牌：看着它或者站近一点"));
            return 0;
        }
        sbe.setPosterIndex(entry.index);
        sbe.setPosterName(entry.fileName);
        sbe.setCacheKey("");
        sbe.sync();
        sp.displayClientMessage(Component.literal("§b图片 → §f" + entry.displayName()), true);
        return 1;
    }
}
