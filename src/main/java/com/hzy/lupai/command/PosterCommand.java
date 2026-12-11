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
     * {@code /lupai mtr} —— 自检用：打印服务端灯表规模，并主动触发 MTR 的
     * {@code mtr.data.TrainServer} 类加载，好让 debug.log 里出现
     * {@code Mixing TrainServerSignalMixin ... into mtr.data.TrainServer}，
     * 用来确认「列车拦停」那个 mixin 到底注进去了没有。
     */
    private static int mtrStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        int lights = com.hzy.lupai.mtr.MtrSignalRegistry.size();
        src.sendSuccess(() -> Component.literal("§e[lupai] MTR 自检"), false);
        src.sendSuccess(() -> Component.literal("  服务端登记的红绿灯: §b" + lights + "§r 盏"), false);

        String cls;
        try {
            Class<?> c = Class.forName("mtr.data.TrainServer", false, PosterCommand.class.getClassLoader());
            cls = "已加载 " + c.getSimpleName() + "（类加载成功）";
        } catch (Throwable t) {
            cls = "未安装或加载失败: " + t.getClass().getSimpleName();
        }
        final String clsMsg = cls;
        src.sendSuccess(() -> Component.literal("  mtr.data.TrainServer: §b" + clsMsg), false);

        boolean cfg;
        try {
            cfg = com.hzy.lupai.config.LupaiConfig.MTR_ENABLE.get();
        } catch (Throwable t) {
            cfg = false;
        }
        final boolean cfgMsg = cfg;
        src.sendSuccess(() -> Component.literal("  配置 mtr.enable: §b" + cfgMsg), false);
        return 1;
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
                    || sb.kind() != SignBlock.Kind.POSTER) continue;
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
