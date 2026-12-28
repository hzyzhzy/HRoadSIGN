package com.hzy.lupai.net;

import com.hzy.lupai.block.CopperTextBlockEntity;
import com.hzy.lupai.block.CopperTextConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.simple.SimpleChannel;

public final class CopperTextNet {
    private CopperTextNet() {}
    private static final String PROTOCOL = "3";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("lupai", "copper_text"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
    private static int nextId;

    public static void register() {
        CHANNEL.messageBuilder(Set.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Set::encode).decoder(Set::new).consumerMainThread(Set::handle).add();
    }

    public record Set(BlockPos pos, String text, String font, int color, float thickness, float size, boolean glow,
                      float reflection, float highlightWidth, float brightness, boolean vertical) {
        void encode(FriendlyByteBuf buf) {
            buf.writeBlockPos(pos);
            buf.writeUtf(text, 96);
            buf.writeUtf(font, 96);
            buf.writeInt(color);
            buf.writeFloat(thickness);
            buf.writeFloat(size);
            buf.writeBoolean(glow);
            buf.writeFloat(reflection);
            buf.writeFloat(highlightWidth);
            buf.writeFloat(brightness);
            buf.writeBoolean(vertical);
        }
        Set(FriendlyByteBuf buf) {
            this(buf.readBlockPos(), buf.readUtf(96), buf.readUtf(96), buf.readInt(), buf.readFloat(), buf.readFloat(), buf.readBoolean(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readBoolean());
        }
        static void handle(Set m, java.util.function.Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ServerPlayer sp = ctx.getSender();
            ctx.enqueueWork(() -> {
                if (sp != null && sp.level().getBlockEntity(m.pos) instanceof CopperTextBlockEntity be)
                    be.apply(new CopperTextConfig(m.text, m.font, m.color, m.thickness, m.size, m.glow,
                            m.reflection, m.highlightWidth, m.brightness, m.vertical));
            });
            ctx.setPacketHandled(true);
        }
    }

    public static void send(Set msg) { CHANNEL.sendToServer(msg); }
}
