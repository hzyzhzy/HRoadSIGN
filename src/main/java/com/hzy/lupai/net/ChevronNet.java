package com.hzy.lupai.net;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.DecorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/** 线形诱导标：扳手界面调节旋转角度（客户端 → 服务端）。 */
public final class ChevronNet {

    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new net.minecraft.resources.ResourceLocation(Lupai.MOD_ID, "chevron"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private ChevronNet() {
    }

    public static void register() {
        CHANNEL.messageBuilder(SetAngle.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetAngle::encode).decoder(SetAngle::new)
                .consumerMainThread(SetAngle::handle).add();
    }

    /** 客户端 → 服务端：设置某个诱导标的旋转角度（度，绕杆脚竖直轴） */
    public static final class SetAngle {
        final BlockPos pos;
        final float angle;

        public SetAngle(BlockPos pos, float angle) {
            this.pos = pos;
            this.angle = angle;
        }

        static void encode(SetAngle m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeFloat(m.angle);
        }

        SetAngle(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.angle = buf.readFloat();
        }

        static void handle(SetAngle m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos) instanceof DecorBlockEntity be)) return;
                be.setAngle(m.angle);
                be.sync();
            });
            c.setPacketHandled(true);
        }
    }
}
