package com.hzy.lupai.net;

import com.hzy.lupai.data.TrafficPhaseCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/**
 * C2S：客户端把黑山车流的实时路口相位报给服务端。
 * <p>
 * 一条包 = 一个路口的一条轴（0=绿 1=黄 2=红）+ 上报时的 {@code level.getGameTime()}。
 * 服务端收到后写 {@link TrafficPhaseCache}，供 {@code TrafficLightBlockEntity.activeColorFor}
 * 与 MTR 拦车共用 —— 这就是「列车等的绿」和「灯显示的绿」变成同一套的地方。
 * <p>
 * <b>为什么这里另写一份、而不是用共享源的 {@code api.Net} 版</b>：1.20.1 Forge 活源的
 * {@code PosterNet} / {@code ArmNet} 是直接的 {@code SimpleChannel} 实现（不走 {@code api.Net} 门面），
 * 而活源里根本没有 {@code com.hzy.lupai.api.Net} 那几个类 —— 硬抄共享源会编译不过。
 * 所以这里照 {@code ArmNet} 的写法用 {@code SimpleChannel}，对外暴露的
 * {@link #send} 签名与共享源那份**完全一致**，{@code PhaseReporter} 一行都不用改。
 * <p>
 * 包体里没有任何 {@code heishan.traffic.*} 类型：没装车流 ⇒ 客户端根本不调 {@link #send} ⇒
 * 一个包都不发；专用服务器不装车流也能正常解码。
 */
public final class PhaseReportNet {

    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("lupai", "phase"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private static int nextId;

    private PhaseReportNet() {
    }

    public static void register() {
        CHANNEL.messageBuilder(Report.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Report::encode).decoder(Report::new)
                .consumerMainThread(Report::handle).add();
    }

    /** 客户端调用：发一条上报。任何异常都不许影响客户端 tick。 */
    public static void send(double jx, double jz, boolean northSouth, int color, long gameTime) {
        try {
            CHANNEL.sendToServer(new Report(jx, jz, northSouth, color, gameTime));
        } catch (Throwable ignored) {
            // 通道还没连上 / 单人还没起服务端：静默丢弃
        }
    }

    public static final class Report {
        final double x;
        final double z;
        final boolean northSouth;
        final int color;
        final long gameTime;

        public Report(double x, double z, boolean northSouth, int color, long gameTime) {
            this.x = x;
            this.z = z;
            this.northSouth = northSouth;
            this.color = color;
            this.gameTime = gameTime;
        }

        static void encode(Report m, FriendlyByteBuf buf) {
            buf.writeDouble(m.x);
            buf.writeDouble(m.z);
            buf.writeBoolean(m.northSouth);
            buf.writeByte(m.color & 0xFF);
            buf.writeVarLong(m.gameTime);
        }

        Report(FriendlyByteBuf buf) {
            this.x = buf.readDouble();
            this.z = buf.readDouble();
            this.northSouth = buf.readBoolean();
            this.color = buf.readByte() & 0xFF;
            this.gameTime = buf.readVarLong();
        }

        static void handle(Report m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() ->
                    TrafficPhaseCache.report(m.x, m.z, m.northSouth, m.color, m.gameTime));
            ctx.get().setPacketHandled(true);
        }
    }
}
