# -*- coding: utf-8 -*-
"""加一个调试/布景命令：/lupai sign text <slot> <文字>
   走的是和编辑界面完全一样的一条路（setManualEdit + setCustomText + sync），
   用来把「数据 → 牌面」这一段和「界面输入」那一段拆开验证。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\command\PosterCommand.java'
s = io.open(p, encoding='utf-8').read()

if 'literal("text")' not in s:
    old = '                        .then(Commands.literal("set")'
    new = '''                        .then(Commands.literal("text")
                                .then(Commands.argument("slot", StringArgumentType.word())
                                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                                .executes(PosterCommand::setText))))
                        .then(Commands.literal("set")'''
    assert old in s, 'cmd anchor'
    s = s.replace(old, new, 1)

    anchor = '    private static int cycle('
    add = '''    /** /lupai sign text <slot> <文字>：直接改视线内那块牌的一个槽位（调试 / 布景用） */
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

''' + anchor
    assert anchor in s
    s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('调试命令 ok:', 'setText' in s)
