# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\net\PosterNet.java'
s = io.open(p, encoding='utf-8').read()

# 1) 注册新包
old_reg = '''        CHANNEL.messageBuilder(Push.class, nextId++, NetworkDirection.PLAY_TO_CLIENT)'''
new_reg = '''        CHANNEL.messageBuilder(SetPoster.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetPoster::encode).decoder(SetPoster::new)
                .consumerMainThread(SetPoster::handle).add();
        CHANNEL.messageBuilder(Push.class, nextId++, NetworkDirection.PLAY_TO_CLIENT)'''
assert old_reg in s
s = s.replace(old_reg, new_reg, 1)

# 2) 追加消息类（放在 Upload 类之前）
anchor = '''    /** 客户端 → 服务端：一块图片数据 */'''
add = '''    /** 客户端 → 服务端：把某块海报牌换成指定图片（选图界面点完发这个） */
    public static final class SetPoster {
        final net.minecraft.core.BlockPos pos;
        final String name;

        public SetPoster(net.minecraft.core.BlockPos pos, String name) {
            this.pos = pos;
            this.name = name == null ? "" : name;
        }

        static void encode(SetPoster m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.name, MAX_NAME);
        }

        SetPoster(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.name = buf.readUtf(MAX_NAME);
        }

        static void handle(SetPoster m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                String name = sanitize(m.name);
                if (name.isEmpty()) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
                sbe.setPosterName(name);
                sbe.setPosterIndex(PosterLibrary.indexOfName(name));
                sbe.setManualEdit(false);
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
print('PosterNet SetPoster ok:', 'class SetPoster' in s)
