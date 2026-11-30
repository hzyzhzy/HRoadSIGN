# -*- coding: utf-8 -*-
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) SetSignText 包
p = ROOT + r'\net\PosterNet.java'
s = io.open(p, encoding='utf-8').read()
if 'class SetSignText' not in s:
    s = s.replace('''        CHANNEL.messageBuilder(SetPoster.class, nextId++, NetworkDirection.PLAY_TO_SERVER)''',
                  '''        CHANNEL.messageBuilder(SetSignText.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetSignText::encode).decoder(SetSignText::new)
                .consumerMainThread(SetSignText::handle).add();
        CHANNEL.messageBuilder(SetPoster.class, nextId++, NetworkDirection.PLAY_TO_SERVER)''', 1)

    anchor = '''    /** 客户端 → 服务端：把某块海报牌换成指定图片（选图界面点完发这个） */'''
    add = '''    /**
     * 客户端 → 服务端：改某个文字槽位的内容（路牌文字编辑界面用）。
     * <p>
     * {@code slot} 为空 = 关闭手动编辑并清空全部自定义文字；
     * {@code manual=true} = 同时打开手动开关。
     */
    public static final class SetSignText {
        final net.minecraft.core.BlockPos pos;
        final String slot;
        final String text;
        final boolean manual;

        public SetSignText(net.minecraft.core.BlockPos pos, String slot, String text, boolean manual) {
            this.pos = pos;
            this.slot = slot == null ? "" : slot;
            this.text = text == null ? "" : text;
            this.manual = manual;
        }

        static void encode(SetSignText m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.slot, 64);
            buf.writeUtf(m.text, 256);
            buf.writeBoolean(m.manual);
        }

        SetSignText(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.slot = buf.readUtf(64);
            this.text = buf.readUtf(256);
            this.manual = buf.readBoolean();
        }

        static void handle(SetSignText m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
                sbe.setManualEdit(m.manual);
                if (m.slot.isEmpty()) {
                    sbe.clearCustomText();
                } else {
                    sbe.setCustomText(m.slot, m.text);
                }
                sbe.setCacheKey("");
                sbe.sync();
            });
            c.setPacketHandled(true);
        }
    }

''' + anchor
    assert anchor in s
    s = s.replace(anchor, add, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SetSignText:', 'class SetSignText' in s)

# ---------------------------------------------------------------- 2) ClientScreens 隔离类
cs = ROOT + r'\client\ClientScreens.java'
io.open(cs, 'w', encoding='utf-8', newline='\n').write('''package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** 打开客户端界面（从公共代码里调，避免服务端加载客户端类） */
public final class ClientScreens {

    private ClientScreens() {
    }

    public static void openPoster(BlockPos pos) {
        Minecraft.getInstance().setScreen(new PosterSelectScreen(pos));
    }

    public static void openSignEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new SignEditScreen(pos));
    }
}
''')
print('ClientScreens written')

# ---------------------------------------------------------------- 3) SignBlock.use：潜行开界面
p = ROOT + r'\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()

old = '''        // 0) 海报牌：手持工具右击 → 换下一张图（潜行 → 上一张）
        //    图片选择逻辑照 image_map_builder：按文件名排序、全量不截断
        if (kind == Kind.POSTER && sbe != null
                && (held.getItem() instanceof ISignTool || isMtrTool(held))) {
            if (!level.isClientSide) {
                cyclePoster(player, sbe, player.isShiftKeyDown() ? -1 : 1);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }'''
new = '''        // 0) 海报牌：手持工具右击 → 下一张图；潜行右击 → 打开选图界面
        //    图片选择逻辑照 image_map_builder：按文件名排序、全量不截断
        if (kind == Kind.POSTER && sbe != null
                && (held.getItem() instanceof ISignTool || isMtrTool(held))) {
            if (level.isClientSide) {
                if (player.isShiftKeyDown()) {
                    net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                            net.minecraftforge.api.distmarker.Dist.CLIENT,
                            () -> () -> com.hzy.lupai.client.ClientScreens.openPoster(pos));
                }
            } else if (!player.isShiftKeyDown()) {
                cyclePoster(player, sbe, 1);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // 0.5) 普通路牌：潜行 + 工具 → 打开文字编辑界面（自动/手动、点字改字）
        if (kind != Kind.POSTER && sbe != null
                && (held.getItem() instanceof ISignTool || isMtrTool(held))
                && player.isShiftKeyDown()) {
            if (level.isClientSide) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.hzy.lupai.client.ClientScreens.openSignEdit(pos));
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }'''
assert old in s
s = s.replace(old, new, 1)

# 原来 ISignTool 的潜行分支（resetTheme）就不用了 —— 保留但不会走到潜行
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SignBlock.use ok')

# ---------------------------------------------------------------- 4) Provider：自定义文字覆盖
p = ROOT + r'\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

old2 = '''        // LAYOUT 版本号进 key：改了版面/槽位必须换代，否则会命中旧缓存图，看到的永远是老布局
        String key = "big|L21|" + theme + "|" + panel.current + "|" + panel.cross'''
new2 = '''        // 手动编辑过就用自定义文字覆盖（没有对应槽位的再补一个）
        texts = applyCustomText(be, texts);

        // LAYOUT 版本号进 key：改了版面/槽位必须换代，否则会命中旧缓存图，看到的永远是老布局
        String key = "big|L22|" + theme + "|" + panel.current + "|" + panel.cross'''
assert old2 in s
s = s.replace(old2, new2, 1)

old3 = '''                + "|" + describe(panel.left) + "|" + describe(panel.right);'''
new3 = '''                + "|" + describe(panel.left) + "|" + describe(panel.right)
                + "|m" + be.isManualEdit() + "|" + be.getCustomText().hashCode();'''
assert old3 in s
s = s.replace(old3, new3, 1)

anchor2 = '''    /**
     * 自定义图片牌面：优先按文件名找（跨服一致），找不到再按序号，最后退回第一张。'''
add2 = '''    /** 手动编辑的文字覆盖自动内容（按槽位对齐；自动那边没有的槽位补在后面） */
    private static List<LargeSignPainter.Text> applyCustomText(
            SignBlockEntity be, List<LargeSignPainter.Text> in) {
        if (!be.isManualEdit()) return in;
        var ct = be.getCustomText();
        if (ct.isEmpty()) return in;

        List<LargeSignPainter.Text> out = new ArrayList<>(in.size());
        java.util.Set<String> used = new java.util.HashSet<>();
        for (LargeSignPainter.Text t : in) {
            used.add(t.slot);
            String over = ct.get(t.slot);
            out.add(over != null && !over.isEmpty()
                    ? new LargeSignPainter.Text(t.slot, over, t.en)
                    : t);
        }
        for (java.util.Map.Entry<String, String> e : ct.entrySet()) {
            if (used.contains(e.getKey()) || e.getValue() == null || e.getValue().isEmpty()) continue;
            out.add(new LargeSignPainter.Text(e.getKey(), e.getValue(), null));
        }
        return out;
    }

''' + anchor2
assert anchor2 in s
s = s.replace(anchor2, add2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('Provider custom text ok')
